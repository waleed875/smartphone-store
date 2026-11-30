package com.smartphonestore.sales;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.common.ApiException;
import org.springframework.http.HttpStatus;
import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.time.Year;
import java.util.*;
import static com.smartphonestore.sales.SaleDtos.*;
import static com.smartphonestore.sales.SalesSupport.*;

@Service
@Transactional(readOnly=true)
public class SaleService {
    private final JdbcTemplate db; private final AuditService audit; private final Validator validator;
    public SaleService(JdbcTemplate db,AuditService audit,Validator validator){this.db=db;this.audit=audit;this.validator=validator;}
    private record SerialUnit(UUID id,BigDecimal cost){}
    private record Prepared(UUID variant,String description,String sku,String tracking,int quantity,BigDecimal unitPrice,BigDecimal gross,BigDecimal discount,BigDecimal net,BigDecimal cost,int warrantyDays,List<SerialUnit> serials){}
    private record Method(UUID id,String account){}

    private SaleResult result(UUID id){return db.queryForObject("SELECT id,document_number,customer_id,currency,subtotal,discount,total,paid,balance,status FROM sales WHERE id=?",(s,n)->new SaleResult(s.getObject(1,UUID.class),s.getString(2),s.getObject(3,UUID.class),s.getString(4),s.getBigDecimal(5).toPlainString(),s.getBigDecimal(6).toPlainString(),s.getBigDecimal(7).toPlainString(),s.getBigDecimal(8).toPlainString(),s.getBigDecimal(9).toPlainString(),s.getString(10)),id);}
    private String requestHash(SaleRequest r){List<String> f=new ArrayList<>(List.of(r.warehouseId().toString(),Objects.toString(r.customerId(),""),r.currency(),r.discount().toPlainString(),text(r.notes())));for(var l:r.lines()){f.add(l.variantId().toString());f.add(Integer.toString(l.quantity()));f.add(l.unitPrice().toPlainString());l.serialItemIds().forEach(x->f.add(x.toString()));}for(var p:r.payments()){f.add(p.paymentMethodId().toString());f.add(p.amount().toPlainString());f.add(text(p.reference()));}return fingerprint(f.toArray(String[]::new));}
    private void validateBase(SaleRequest r){validate(validator,r);try{Currency.getInstance(r.currency());}catch(Exception e){throw invalid("INVALID_CURRENCY");}String baseCurrency=db.queryForObject("SELECT currency FROM store_settings WHERE id=1 FOR SHARE",String.class);if(!r.currency().equals(baseCurrency))throw new ApiException(HttpStatus.CONFLICT,"SALE_CURRENCY_MUST_MATCH_STORE","عملة البيع يجب أن تطابق عملة المتجر حتى تفعيل تحويل العملات.");if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM warehouses WHERE id=?)",Boolean.class,r.warehouseId())))throw missing();Set<UUID> variants=new HashSet<>();Set<UUID> serials=new HashSet<>();for(var l:r.lines()){if(!variants.add(l.variantId()))throw invalid("DUPLICATE_SALE_VARIANT");money(l.unitPrice(),false);for(UUID id:l.serialItemIds())if(!serials.add(id))throw conflict("DUPLICATE_SERIAL_ITEM");}money(r.discount(),true);}
    private Prepared prepare(SaleLineInput input,UUID warehouse,BigDecimal share){
        var rows=db.queryForList("""
            SELECT v.name,v.sku,v.minimum_price,v.warranty_days,v.active,p.name product_name,p.tracking
            FROM product_variants v JOIN products p ON p.id=v.product_id WHERE v.id=? FOR SHARE OF v
            """,input.variantId());
        if(rows.isEmpty())throw missing();var row=rows.getFirst();if(!Boolean.TRUE.equals(row.get("active")))throw conflict("INACTIVE_PRODUCT");String tracking=(String)row.get("tracking");BigDecimal price=money(input.unitPrice(),false),minimum=(BigDecimal)row.get("minimum_price");BigDecimal gross=money(price.multiply(BigDecimal.valueOf(input.quantity())),false),net=gross.subtract(share);if(net.compareTo(new BigDecimal("0.0001").multiply(BigDecimal.valueOf(input.quantity())))<0||
            net.compareTo(minimum.multiply(BigDecimal.valueOf(input.quantity())))<0)
            throw conflict("PRICE_BELOW_MINIMUM");
        var bal=db.queryForList("SELECT quantity,total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=? FOR UPDATE",input.variantId(),warehouse);if(bal.isEmpty())throw conflict("OUT_OF_STOCK");int oldQty=((Number)bal.getFirst().get("quantity")).intValue();BigDecimal oldTotal=(BigDecimal)bal.getFirst().get("total_cost");if(oldQty<input.quantity())throw conflict("INSUFFICIENT_STOCK");
        List<SerialUnit> serialUnits=new ArrayList<>();BigDecimal cost;
        if("SERIALIZED".equals(tracking)){if(input.serialItemIds().size()!=input.quantity())throw invalid("SERIAL_COUNT_MISMATCH");for(UUID serial:input.serialItemIds()){var sr=db.queryForList("SELECT variant_id,warehouse_id,actual_cost,status FROM inventory_serial_items WHERE id=? FOR UPDATE",serial);if(sr.isEmpty())throw missing();var x=sr.getFirst();if(!input.variantId().equals(x.get("variant_id"))||!warehouse.equals(x.get("warehouse_id")))throw conflict("SERIAL_WRONG_PRODUCT_OR_WAREHOUSE");if(!"AVAILABLE".equals(x.get("status")))throw conflict("SERIAL_NOT_AVAILABLE");serialUnits.add(new SerialUnit(serial,(BigDecimal)x.get("actual_cost")));}cost=serialUnits.stream().map(SerialUnit::cost).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(4,RoundingMode.HALF_UP);}else{if(!input.serialItemIds().isEmpty())throw invalid("UNEXPECTED_SERIALS");cost=input.quantity()==oldQty?oldTotal:oldTotal.divide(BigDecimal.valueOf(oldQty),8,RoundingMode.HALF_UP).multiply(BigDecimal.valueOf(input.quantity())).setScale(4,RoundingMode.HALF_UP);}
        if(cost.compareTo(oldTotal)>0)throw conflict("INSUFFICIENT_STOCK_VALUE");String description=row.get("product_name")+" / "+row.get("name");return new Prepared(input.variantId(),description,(String)row.get("sku"),tracking,input.quantity(),price,gross,share,net,cost,((Number)row.get("warranty_days")).intValue(),serialUnits);
    }
    private void consume(Prepared p,UUID warehouse,UUID saleItem,AuthenticatedUser actor){var b=db.queryForMap("SELECT quantity,total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=? FOR UPDATE",p.variant(),warehouse);int oldQty=((Number)b.get("quantity")).intValue(),newQty=oldQty-p.quantity();BigDecimal newTotal=((BigDecimal)b.get("total_cost")).subtract(p.cost());BigDecimal avg=newQty==0?BigDecimal.ZERO:newTotal.divide(BigDecimal.valueOf(newQty),8,RoundingMode.HALF_UP);db.update("UPDATE stock_balances SET quantity=?,total_cost=?,average_cost=?,version=version+1 WHERE variant_id=? AND warehouse_id=?",newQty,newTotal,avg,p.variant(),warehouse);if("SERIALIZED".equals(p.tracking()))for(SerialUnit s:p.serials()){db.update("UPDATE inventory_serial_items SET status='SOLD',version=version+1 WHERE id=?",s.id());db.update("INSERT INTO sale_serial_items(sale_item_id,serial_item_id) VALUES (?,?)",saleItem,s.id());db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,serial_item_id,sale_item_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,?,'SALE',-1,?,?)",UUID.randomUUID(),p.variant(),warehouse,s.id(),saleItem,s.cost(),actor.id());}else{BigDecimal unit=p.cost().divide(BigDecimal.valueOf(p.quantity()),8,RoundingMode.HALF_UP);db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,sale_item_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,'SALE',?,?,?)",UUID.randomUUID(),p.variant(),warehouse,saleItem,-p.quantity(),unit,actor.id());}}
    @Transactional public SaleResult complete(UUID key,SaleRequest request,AuthenticatedUser actor){
        validateBase(request);String hash=requestHash(request);lockKey(db,"sale",key);var previous=db.queryForList("SELECT id,request_hash,created_by FROM sales WHERE idempotency_key=?",key);if(!previous.isEmpty()){var row=previous.getFirst();if(!hash.equals(row.get("request_hash"))||!actor.id().equals(row.get("created_by")))throw conflict("IDEMPOTENCY_CONFLICT");return result((UUID)row.get("id"));}
        BigDecimal subtotal=BigDecimal.ZERO;for(var l:request.lines())subtotal=money(subtotal.add(money(l.unitPrice(),false).multiply(BigDecimal.valueOf(l.quantity()))),false);BigDecimal discount=money(request.discount(),true);if(discount.compareTo(subtotal)>=0)throw invalid("DISCOUNT_TOO_LARGE");BigDecimal total=subtotal.subtract(discount);
        BigDecimal paid=BigDecimal.ZERO;List<Method> methods=new ArrayList<>();for(var p:request.payments()){BigDecimal amount=money(p.amount(),false);paid=money(paid.add(amount),false);var m=db.queryForList("SELECT account_code,active FROM payment_methods WHERE id=? FOR SHARE",p.paymentMethodId());if(m.isEmpty())throw missing();if(!Boolean.TRUE.equals(m.getFirst().get("active")))throw conflict("INACTIVE_PAYMENT_METHOD");methods.add(new Method(p.paymentMethodId(),(String)m.getFirst().get("account_code")));}if(paid.compareTo(total)>0)throw invalid("PAYMENT_EXCEEDS_TOTAL");BigDecimal balance=total.subtract(paid);
        if(balance.signum()>0&&!Boolean.TRUE.equals(db.queryForObject("SELECT allow_credit_sales FROM store_settings WHERE id=1",Boolean.class)))throw conflict("CREDIT_SALES_DISABLED");
        if(request.customerId()!=null){var c=db.queryForList("SELECT active FROM customers WHERE id=? FOR SHARE",request.customerId());if(c.isEmpty())throw missing();if(!Boolean.TRUE.equals(c.getFirst().get("active")))throw conflict("INACTIVE_CUSTOMER");}else if(balance.signum()>0)throw invalid("CUSTOMER_REQUIRED_FOR_CREDIT");
        // Determine minimum financially viable net amount for every line first.
        // A rounded proportional discount must never zero-out a tiny line or
        // silently cross a variant's minimum price. Shared locks remain held
        // until posting finishes, so the minimum cannot change mid-sale.
        List<DiscountLine> discountLines=new ArrayList<>();
        for(var l:request.lines()){
            var minRows=db.queryForList(
                "SELECT minimum_price FROM product_variants WHERE id=? FOR SHARE",
                l.variantId());
            if(minRows.isEmpty())throw missing();
            BigDecimal min=(BigDecimal)minRows.getFirst().get("minimum_price");
            BigDecimal gross=money(l.unitPrice(),false).multiply(BigDecimal.valueOf(l.quantity()));
            BigDecimal minimumNet=min.multiply(BigDecimal.valueOf(l.quantity()))
                .max(BigDecimal.valueOf(l.quantity(),4));
            discountLines.add(new DiscountLine(gross,minimumNet));
        }
        List<BigDecimal> shares=allocateDiscount(discountLines,discount);
        List<Prepared> lines=new ArrayList<>();BigDecimal totalCost=BigDecimal.ZERO;
        for(int i=0;i<request.lines().size();i++){
            var l=request.lines().get(i);
            Prepared p=prepare(l,request.warehouseId(),shares.get(i));
            lines.add(p);
            totalCost=totalCost.add(p.cost());
        }
        UUID sale=UUID.randomUUID();long seq=db.queryForObject("SELECT nextval('sale_number_seq')",Long.class);String number="S"+String.format(Locale.ROOT,"%02d",Year.now().getValue()%100)+"-"+String.format(Locale.ROOT,"%06d",seq);db.update("INSERT INTO sales(id,document_number,warehouse_id,customer_id,currency,status,subtotal,discount,total,paid,balance,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,'COMPLETED',?,?,?,?,?,?,?,?,?)",sale,number,request.warehouseId(),request.customerId(),request.currency(),subtotal,discount,total,paid,balance,text(request.notes()),key,hash,actor.id());
        for(int i=0;i<lines.size();i++){Prepared p=lines.get(i);UUID item=UUID.randomUUID();db.update("INSERT INTO sale_items(id,sale_id,line_number,variant_id,description,sku,tracking,quantity,unit_price,gross_total,discount_share,net_total,cost_total,warranty_until) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,CASE WHEN ?>0 THEN CURRENT_DATE+? ELSE NULL END)",item,sale,i+1,p.variant(),p.description(),p.sku(),p.tracking(),p.quantity(),p.unitPrice(),p.gross(),p.discount(),p.net(),p.cost(),p.warrantyDays(),p.warrantyDays());consume(p,request.warehouseId(),item,actor);}
        for(int i=0;i<request.payments().size();i++){var p=request.payments().get(i);db.update("INSERT INTO sale_payments(id,sale_id,payment_method_id,amount,reference) VALUES (?,?,?,?,?)",UUID.randomUUID(),sale,p.paymentMethodId(),money(p.amount(),false),text(p.reference()));}
        if(balance.signum()>0)db.update("INSERT INTO customer_ledger_entries(id,customer_id,source_type,source_id,debit,credit,currency,created_by) VALUES (?,?,'SALE',?,?,0,?,?)",UUID.randomUUID(),request.customerId(),sale,balance,request.currency(),actor.id());
        UUID journal=UUID.randomUUID();db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'SALE',?,?)",journal,sale,actor.id());for(int i=0;i<request.payments().size();i++){var p=request.payments().get(i);db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,?,?,0)",UUID.randomUUID(),journal,methods.get(i).account(),money(p.amount(),false));}if(balance.signum()>0)db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1100',?,0)",UUID.randomUUID(),journal,balance);db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'4000',0,?)",UUID.randomUUID(),journal,total);if(totalCost.signum()>0){db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'5000',?,0)",UUID.randomUUID(),journal,totalCost);db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1200',0,?)",UUID.randomUUID(),journal,totalCost);}
        audit.log(actor.id(),"SALE_COMPLETE","SALE",sale.toString(),null,"number="+number+";total="+total+";paid="+paid+";balance="+balance,null);return result(sale);
    }
}
