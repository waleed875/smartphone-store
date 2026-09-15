package com.smartphonestore.purchasing;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.util.*;
import static com.smartphonestore.purchasing.PurchaseReturnDtos.*;
import static com.smartphonestore.purchasing.PurchasingSupport.*;

@Service
@Transactional(readOnly=true)
public class PurchaseReturnService {
    private final JdbcTemplate db; private final AuditService audit; private final Validator validator;
    public PurchaseReturnService(JdbcTemplate db,AuditService audit,Validator validator){this.db=db;this.audit=audit;this.validator=validator;}
    private record Receipt(UUID id,UUID supplier,UUID warehouse,String currency){}
    private record Line(UUID id,UUID variant,String tracking,int quantity,BigDecimal netTotal){}
    private record SerialCost(UUID id,BigDecimal cost){}
    private record Prepared(Line line,int quantity,BigDecimal amount,List<SerialCost> serials){}

    private ReturnResult result(UUID id){return db.queryForObject("SELECT id,return_number,receipt_id,total,currency FROM purchase_returns WHERE id=?",
        (s,n)->new ReturnResult(s.getObject(1,UUID.class),s.getString(2),s.getObject(3,UUID.class),s.getBigDecimal(4).toPlainString(),s.getString(5),"POSTED"),id);}
    private Receipt receipt(UUID id){return db.query("SELECT id,supplier_id,warehouse_id,currency FROM purchase_receipts WHERE id=?",
        (s,n)->new Receipt(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getObject(3,UUID.class),s.getString(4)),id).stream().findFirst().orElseThrow(PurchasingSupport::missing);}
    private Line line(UUID receipt,UUID line){return db.query("""
        SELECT l.id,l.variant_id,p.tracking,l.quantity,l.net_total
        FROM purchase_receipt_lines l JOIN product_variants v ON v.id=l.variant_id JOIN products p ON p.id=v.product_id
        WHERE l.id=? AND l.receipt_id=? FOR UPDATE OF l
        """,(s,n)->new Line(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getString(3),s.getInt(4),s.getBigDecimal(5)),line,receipt)
        .stream().findFirst().orElseThrow(PurchasingSupport::missing);}
    private BigDecimal[] already(UUID line){return db.queryForObject("SELECT coalesce(sum(quantity),0),coalesce(sum(amount),0) FROM purchase_return_lines WHERE receipt_line_id=?",
        (s,n)->new BigDecimal[]{BigDecimal.valueOf(s.getLong(1)),s.getBigDecimal(2)},line);}
    private void lockBalance(Line line,Receipt receipt,int qty,BigDecimal amount){
        var rows=db.queryForList("SELECT quantity,total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=? FOR UPDATE",line.variant(),receipt.warehouse());
        if(rows.isEmpty()) throw conflict("INSUFFICIENT_STOCK");
        int available=((Number)rows.getFirst().get("quantity")).intValue(); BigDecimal value=(BigDecimal)rows.getFirst().get("total_cost");
        if(available<qty||value.compareTo(amount)<0) throw conflict("INSUFFICIENT_STOCK");
    }
    private Prepared prepare(Receipt receipt,ReturnLineInput input,Set<UUID> seenSerials){
        Line line=line(receipt.id(),input.receiptLineId()); BigDecimal[] prior=already(line.id());
        int returned=prior[0].intValueExact(),remaining=line.quantity()-returned;
        if(input.quantity()>remaining) throw conflict("RETURN_EXCEEDS_RECEIPT");
        List<SerialCost> serials=new ArrayList<>(); BigDecimal amount;
        if(line.tracking().equals("SERIALIZED")){
            if(input.serialItemIds().size()!=input.quantity()) throw invalid("SERIAL_COUNT_MISMATCH");
            for(UUID serial:input.serialItemIds()){
                if(!seenSerials.add(serial)) throw conflict("DUPLICATE_RETURN_SERIAL");
                var rows=db.queryForList("SELECT actual_cost,status,warehouse_id,purchase_receipt_line_id FROM inventory_serial_items WHERE id=? FOR UPDATE",serial);
                if(rows.isEmpty()) throw missing(); var row=rows.getFirst();
                if(!line.id().equals(row.get("purchase_receipt_line_id"))) throw conflict("SERIAL_NOT_FROM_RECEIPT");
                if(!receipt.warehouse().equals(row.get("warehouse_id"))||!"AVAILABLE".equals(row.get("status"))) throw conflict("SERIAL_NOT_RETURNABLE");
                serials.add(new SerialCost(serial,(BigDecimal)row.get("actual_cost")));
            }
            amount=serials.stream().map(SerialCost::cost).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(4,RoundingMode.HALF_UP);
        }else{
            if(!input.serialItemIds().isEmpty()) throw invalid("UNEXPECTED_SERIALS");
            boolean finalPart=input.quantity()==remaining;
            amount=finalPart?line.netTotal().subtract(prior[1]):line.netTotal().multiply(BigDecimal.valueOf(input.quantity())).divide(BigDecimal.valueOf(line.quantity()),4,RoundingMode.HALF_UP);
        }
        if(amount.signum()<=0) throw conflict("RETURN_VALUE_TOO_SMALL");
        lockBalance(line,receipt,input.quantity(),amount);
        return new Prepared(line,input.quantity(),amount,serials);
    }
    private void reduceBalance(Prepared p,Receipt receipt,UUID returnLine,AuthenticatedUser actor){
        var row=db.queryForMap("SELECT quantity,total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=? FOR UPDATE",p.line().variant(),receipt.warehouse());
        int oldQty=((Number)row.get("quantity")).intValue(),newQty=oldQty-p.quantity(); BigDecimal newTotal=((BigDecimal)row.get("total_cost")).subtract(p.amount());
        if(newQty<0||newTotal.signum()<0) throw conflict("INSUFFICIENT_STOCK");
        BigDecimal avg=newQty==0?BigDecimal.ZERO:newTotal.divide(BigDecimal.valueOf(newQty),8,RoundingMode.HALF_UP);
        db.update("UPDATE stock_balances SET quantity=?,total_cost=?,average_cost=?,version=version+1 WHERE variant_id=? AND warehouse_id=?",newQty,newTotal,avg,p.line().variant(),receipt.warehouse());
        if(p.line().tracking().equals("SERIALIZED")){
            for(SerialCost s:p.serials()){
                db.update("UPDATE inventory_serial_items SET status='RETURNED_TO_SUPPLIER',version=version+1 WHERE id=?",s.id());
                db.update("INSERT INTO purchase_return_serial_items(return_line_id,serial_item_id) VALUES (?,?)",returnLine,s.id());
                db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,serial_item_id,purchase_receipt_line_id,purchase_return_line_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,?,?,'PURCHASE_RETURN',-1,?,?)",
                    UUID.randomUUID(),p.line().variant(),receipt.warehouse(),s.id(),p.line().id(),returnLine,s.cost(),actor.id());
            }
        }else{
            BigDecimal unit=p.amount().divide(BigDecimal.valueOf(p.quantity()),8,RoundingMode.HALF_UP);
            db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,purchase_receipt_line_id,purchase_return_line_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,?,'PURCHASE_RETURN',?,?,?)",
                UUID.randomUUID(),p.line().variant(),receipt.warehouse(),p.line().id(),returnLine,-p.quantity(),unit,actor.id());
        }
    }
    @Transactional
    public ReturnResult create(UUID receiptId,UUID key,ReturnRequest request,AuthenticatedUser actor){
        validate(validator,request); String notes=text(request.notes());
        List<String> hashFields=new ArrayList<>(List.of(receiptId.toString(),notes));
        for(var l:request.lines()){hashFields.add(l.receiptLineId().toString());hashFields.add(Integer.toString(l.quantity()));l.serialItemIds().forEach(x->hashFields.add(x.toString()));}
        String hash=fingerprint(hashFields.toArray(String[]::new)); lockKey(db,"purchase-return",key);
        var old=db.queryForList("SELECT id,receipt_id,request_hash,created_by FROM purchase_returns WHERE idempotency_key=?",key);
        if(!old.isEmpty()){var r=old.getFirst();if(!receiptId.equals(r.get("receipt_id"))||!hash.equals(r.get("request_hash"))||!actor.id().equals(r.get("created_by")))throw conflict("IDEMPOTENCY_CONFLICT");return result((UUID)r.get("id"));}
        lockKey(db,"purchase-return-receipt",receiptId); Receipt receipt=receipt(receiptId);
        Set<UUID> seenLines=new HashSet<>(),seenSerials=new HashSet<>(); List<Prepared> prepared=new ArrayList<>();
        for(var input:request.lines()){if(!seenLines.add(input.receiptLineId()))throw invalid("DUPLICATE_RETURN_LINE");prepared.add(prepare(receipt,input,seenSerials));}
        BigDecimal total=prepared.stream().map(Prepared::amount).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(4,RoundingMode.HALF_UP);
        if(total.signum()<=0) throw invalid("INVALID_RETURN_TOTAL");
        UUID id=UUID.randomUUID();long seq=db.queryForObject("SELECT nextval('purchase_return_number_seq')",Long.class);String number="RT-"+String.format(Locale.ROOT,"%06d",seq);
        db.update("INSERT INTO purchase_returns(id,return_number,receipt_id,supplier_id,warehouse_id,currency,total,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            id,number,receipt.id(),receipt.supplier(),receipt.warehouse(),receipt.currency(),total,notes,key,hash,actor.id());
        for(Prepared p:prepared){UUID lineId=UUID.randomUUID();db.update("INSERT INTO purchase_return_lines(id,return_id,receipt_line_id,variant_id,quantity,amount) VALUES (?,?,?,?,?,?)",lineId,id,p.line().id(),p.line().variant(),p.quantity(),p.amount());reduceBalance(p,receipt,lineId,actor);}
        db.update("INSERT INTO supplier_ledger_entries(id,supplier_id,source_type,source_id,debit,credit,currency,created_by) VALUES (?,?,'PURCHASE_RETURN',?,?,0,?,?)",UUID.randomUUID(),receipt.supplier(),id,total,receipt.currency(),actor.id());
        UUID journal=UUID.randomUUID();db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'PURCHASE_RETURN',?,?)",journal,id,actor.id());
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'2000',?,0)",UUID.randomUUID(),journal,total);
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1200',0,?)",UUID.randomUUID(),journal,total);
        audit.log(actor.id(),"PURCHASE_RETURN","PURCHASE_RETURN",id.toString(),null,"receipt="+receiptId+";total="+total,null);return result(id);
    }
}
