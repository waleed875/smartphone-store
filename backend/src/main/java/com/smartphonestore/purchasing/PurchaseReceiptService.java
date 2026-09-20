package com.smartphonestore.purchasing;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.inventory.InventoryRules;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.util.*;
import static com.smartphonestore.purchasing.PurchaseReceiptDtos.*;
import static com.smartphonestore.purchasing.PurchasingSupport.*;

@Service
@Transactional(readOnly=true)
public class PurchaseReceiptService {
    private final JdbcTemplate db; private final AuditService audit; private final Validator validator;
    public PurchaseReceiptService(JdbcTemplate db,AuditService audit,Validator validator){this.db=db;this.audit=audit;this.validator=validator;}
    private record Header(UUID id,UUID supplier,UUID warehouse,String currency,String status,BigDecimal subtotal,BigDecimal discount,BigDecimal total,long version){}
    private record Line(UUID id,UUID variant,String tracking,int quantity,BigDecimal unitCost,BigDecimal gross){}
    private record Unit(String imei1,String imei2,String serial){}

    private ReceiptResult result(UUID id){return db.queryForObject("SELECT id,receipt_number,draft_id,total,currency FROM purchase_receipts WHERE id=?",
      (s,n)->new ReceiptResult(s.getObject(1,UUID.class),s.getString(2),s.getObject(3,UUID.class),s.getBigDecimal(4).toPlainString(),s.getString(5),"RECEIVED"),id);}
    private Header header(UUID id){return db.query("SELECT id,supplier_id,warehouse_id,currency,status,subtotal,discount,total,version FROM purchase_drafts WHERE id=? FOR UPDATE",
      (s,n)->new Header(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getObject(3,UUID.class),s.getString(4),s.getString(5),s.getBigDecimal(6),s.getBigDecimal(7),s.getBigDecimal(8),s.getLong(9)),id).stream().findFirst().orElseThrow(PurchasingSupport::missing);}
    private List<Line> lines(UUID draft){return db.query("SELECT id,variant_id,tracking,quantity,unit_cost,line_total FROM purchase_draft_lines WHERE draft_id=? ORDER BY line_number",
      (s,n)->new Line(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getString(3),s.getInt(4),s.getBigDecimal(5),s.getBigDecimal(6)),draft);}
    private Map<UUID,List<Unit>> serials(ReceiveRequest r,List<Line> lines){
      Map<UUID,List<Unit>> out=new HashMap<>(); Set<String> seen=new HashSet<>();
      for(var group:r.serializedLines()){
        if(out.containsKey(group.variantId())) throw invalid("DUPLICATE_SERIALIZED_LINE");
        List<Unit> units=new ArrayList<>();
        for(var raw:group.units()){
          String a=InventoryRules.imei(raw.imei1()),b=InventoryRules.imei(raw.imei2()),sn=InventoryRules.serial(raw.serialNumber());
          if(a==null&&b==null&&sn==null) throw invalid("IDENTIFIER_REQUIRED");
          for(String value:List.of(a==null?"":a,b==null?"":b)) if(!value.isEmpty()&&!seen.add("I:"+value)) throw conflict("DUPLICATE_IMEI");
          if(sn!=null&&!seen.add("S:"+sn)) throw conflict("DUPLICATE_SERIAL");
          units.add(new Unit(a,b,sn));
        } out.put(group.variantId(),units);
      }
      for(Line l:lines){List<Unit> u=out.get(l.variant()); if(l.tracking().equals("SERIALIZED")&&(u==null||u.size()!=l.quantity())) throw invalid("SERIAL_COUNT_MISMATCH"); if(l.tracking().equals("QUANTITY")&&u!=null) throw invalid("UNEXPECTED_SERIALS");}
      if(out.keySet().stream().anyMatch(v->lines.stream().noneMatch(l->l.variant().equals(v)))) throw invalid("UNKNOWN_RECEIPT_VARIANT");
      return out;
    }
    private void identifier(UUID item,String kind,int slot,String value){if(value!=null)db.update("INSERT INTO serial_identifiers(id,serial_item_id,kind,slot,value) VALUES (?,?,?,?,?)",UUID.randomUUID(),item,kind,slot,value);}
    private BigDecimal share(BigDecimal discount,BigDecimal gross,BigDecimal subtotal,boolean last,BigDecimal allocated){if(last)return discount.subtract(allocated);return discount.multiply(gross).divide(subtotal,4,RoundingMode.HALF_UP);}
    private void stock(Line l,Header h,UUID receiptLine,BigDecimal net,List<Unit> units,AuthenticatedUser actor){
      BigDecimal avg=net.divide(BigDecimal.valueOf(l.quantity()),8,RoundingMode.HALF_UP);
      db.update("INSERT INTO stock_balances(variant_id,warehouse_id,quantity,average_cost,total_cost) VALUES (?,?,?,?,?) ON CONFLICT(variant_id,warehouse_id) DO UPDATE SET total_cost=stock_balances.total_cost+EXCLUDED.total_cost,quantity=stock_balances.quantity+EXCLUDED.quantity,average_cost=(stock_balances.total_cost+EXCLUDED.total_cost)/(stock_balances.quantity+EXCLUDED.quantity),version=stock_balances.version+1",
        l.variant(),h.warehouse(),l.quantity(),avg,net);
      if(l.tracking().equals("SERIALIZED")){
        BigDecimal base=net.divide(BigDecimal.valueOf(l.quantity()),4,RoundingMode.DOWN),used=BigDecimal.ZERO;
        for(int i=0;i<units.size();i++){Unit u=units.get(i);BigDecimal cost=i==units.size()-1?net.subtract(used):base;used=used.add(cost);UUID item=UUID.randomUUID();
          db.update("INSERT INTO inventory_serial_items(id,variant_id,warehouse_id,actual_cost,status,purchase_receipt_line_id) VALUES (?,?,?,?,'AVAILABLE',?)",item,l.variant(),h.warehouse(),cost,receiptLine);
          identifier(item,"IMEI",1,u.imei1());identifier(item,"IMEI",2,u.imei2());identifier(item,"SERIAL",1,u.serial());
          db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,serial_item_id,purchase_receipt_line_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,?,'PURCHASE',1,?,?)",UUID.randomUUID(),l.variant(),h.warehouse(),item,receiptLine,cost,actor.id());
        }
      }else db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,purchase_receipt_line_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,'PURCHASE',?,?,?)",UUID.randomUUID(),l.variant(),h.warehouse(),receiptLine,l.quantity(),avg,actor.id());
    }
    @Transactional
    public ReceiptResult receive(UUID draftId,UUID key,ReceiveRequest request,AuthenticatedUser actor){
      validate(validator,request);lockKey(db,"purchase-receipt",key);String fingerprint=fingerprint(draftId.toString(),request.toString());
      var previous=db.queryForList("SELECT id,draft_id,request_hash,created_by FROM purchase_receipts WHERE idempotency_key=?",key);
      if(!previous.isEmpty()){var r=previous.getFirst();if(!draftId.equals(r.get("draft_id"))||!fingerprint.equals(r.get("request_hash"))||!actor.id().equals(r.get("created_by")))throw conflict("IDEMPOTENCY_CONFLICT");return result((UUID)r.get("id"));}
      Header h=header(draftId);if(!h.status().equals("DRAFT"))throw conflict("DRAFT_NOT_RECEIVABLE");if(h.version()!=request.version())throw conflict("STALE_VERSION");String storeCurrency=db.queryForObject("SELECT currency FROM store_settings WHERE id=1",String.class);if(!h.currency().equals(storeCurrency))throw conflict("PURCHASE_CURRENCY_MUST_MATCH_STORE");if(h.total().signum()<=0)throw invalid("ZERO_TOTAL_PURCHASE");
      List<Line> lines=lines(draftId);Map<UUID,List<Unit>> serials=serials(request,lines);UUID receipt=UUID.randomUUID();long seq=db.queryForObject("SELECT nextval('purchase_receipt_number_seq')",Long.class);String number="PR-"+String.format(Locale.ROOT,"%06d",seq);
      db.update("INSERT INTO purchase_receipts(id,receipt_number,draft_id,supplier_id,warehouse_id,currency,total,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?)",receipt,number,draftId,h.supplier(),h.warehouse(),h.currency(),h.total(),key,fingerprint,actor.id());
      BigDecimal allocated=BigDecimal.ZERO,netSum=BigDecimal.ZERO;
      for(int i=0;i<lines.size();i++){Line l=lines.get(i);BigDecimal d=share(h.discount(),l.gross(),h.subtotal(),i==lines.size()-1,allocated);allocated=allocated.add(d);BigDecimal net=l.gross().subtract(d);netSum=netSum.add(net);UUID receiptLine=UUID.randomUUID();
        db.update("INSERT INTO purchase_receipt_lines(id,receipt_id,draft_line_id,variant_id,quantity,gross_total,discount_share,net_total) VALUES (?,?,?,?,?,?,?,?)",receiptLine,receipt,l.id(),l.variant(),l.quantity(),l.gross(),d,net);stock(l,h,receiptLine,net,serials.get(l.variant()),actor);}
      if(netSum.compareTo(h.total())!=0)throw new IllegalStateException("Purchase allocation mismatch");
      db.update("INSERT INTO supplier_ledger_entries(id,supplier_id,source_type,source_id,debit,credit,currency,created_by) VALUES (?,?,'PURCHASE_RECEIPT',?,0,?,?,?)",UUID.randomUUID(),h.supplier(),receipt,h.total(),h.currency(),actor.id());
      UUID journal=UUID.randomUUID();db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'PURCHASE_RECEIPT',?,?)",journal,receipt,actor.id());
      db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1200',?,0)",UUID.randomUUID(),journal,h.total());
      db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'2000',0,?)",UUID.randomUUID(),journal,h.total());
      db.update("UPDATE purchase_drafts SET status='RECEIVED',version=version+1,updated_at=now() WHERE id=?",draftId);
      audit.log(actor.id(),"PURCHASE_RECEIVE","PURCHASE_RECEIPT",receipt.toString(),null,"draft="+draftId+";total="+h.total(),null);return result(receipt);
    }
}
