package com.smartphonestore.sales;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.sql.*;
import java.util.*;
import static com.smartphonestore.sales.SalesAftercareDtos.*;
import static com.smartphonestore.sales.SalesSupport.*;

@Service
@Transactional(readOnly=true)
public class SalesAftercareService {
    private final JdbcTemplate db; private final AuditService audit; private final Validator validator;
    public SalesAftercareService(JdbcTemplate db,AuditService audit,Validator validator){this.db=db;this.audit=audit;this.validator=validator;}

    public Page<SaleSummary> sales(String q,int page,int size){
        if(q==null||q.length()>160||page<0||page>100000||size<1||size>100)throw invalid("INVALID_PAGE");
        String term=q.strip(); String where=" WHERE position(lower(?) in lower(s.document_number||' '||coalesce(c.name,'')))>0";
        long count=db.queryForObject("SELECT count(*) FROM sales s LEFT JOIN customers c ON c.id=s.customer_id"+where,Long.class,term);
        var rows=db.query("SELECT s.id,s.document_number,c.name,s.currency,s.status,s.total,s.paid,s.balance,s.completed_at FROM sales s LEFT JOIN customers c ON c.id=s.customer_id"+where+" ORDER BY s.completed_at DESC,s.id LIMIT ? OFFSET ?",
            (r,n)->new SaleSummary(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getBigDecimal(6).toPlainString(),r.getBigDecimal(7).toPlainString(),r.getBigDecimal(8).toPlainString(),r.getTimestamp(9).toInstant()),term,size,page*size);
        return new Page<>(rows,count,page,size);
    }

    public SaleDetail detail(UUID id){
        var h=db.queryForList("SELECT s.id,s.document_number,s.warehouse_id,w.name warehouse_name,s.customer_id,c.name customer_name,s.currency,s.status,s.subtotal,s.discount,s.total,s.paid,s.balance,s.notes,s.completed_at FROM sales s JOIN warehouses w ON w.id=s.warehouse_id LEFT JOIN customers c ON c.id=s.customer_id WHERE s.id=?",id);
        if(h.isEmpty())throw missing(); var x=h.getFirst();
        var lines=db.query("SELECT i.id,i.variant_id,i.description,i.sku,i.tracking,i.quantity,i.unit_price,i.net_total,i.cost_total,coalesce((SELECT sum(quantity) FROM sale_return_lines rl WHERE rl.sale_item_id=i.id),0) returned_quantity FROM sale_items i WHERE i.sale_id=? ORDER BY i.line_number",
            (r,n)->new SaleLine(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getString(3),r.getString(4),r.getString(5),r.getInt(6),r.getBigDecimal(7).toPlainString(),r.getBigDecimal(8).toPlainString(),r.getBigDecimal(9).toPlainString(),r.getInt(10),serials(r.getObject(1,UUID.class))),id);
        var payments=db.query("SELECT m.name,p.amount,p.reference FROM sale_payments p JOIN payment_methods m ON m.id=p.payment_method_id WHERE p.sale_id=? ORDER BY p.id",(r,n)->new SalePaymentView(r.getString(1),r.getBigDecimal(2).toPlainString(),r.getString(3)),id);
        var returns=db.query("SELECT id,return_number,total,cost_total,notes,returned_at FROM sale_returns WHERE sale_id=? ORDER BY returned_at,id",(r,n)->new SaleReturnView(r.getObject(1,UUID.class),r.getString(2),r.getBigDecimal(3).toPlainString(),r.getBigDecimal(4).toPlainString(),r.getString(5),r.getTimestamp(6).toInstant()),id);
        return new SaleDetail((UUID)x.get("id"),(String)x.get("document_number"),(UUID)x.get("warehouse_id"),(String)x.get("warehouse_name"),(UUID)x.get("customer_id"),(String)x.get("customer_name"),(String)x.get("currency"),(String)x.get("status"),((BigDecimal)x.get("subtotal")).toPlainString(),((BigDecimal)x.get("discount")).toPlainString(),((BigDecimal)x.get("total")).toPlainString(),((BigDecimal)x.get("paid")).toPlainString(),((BigDecimal)x.get("balance")).toPlainString(),(String)x.get("notes"),((Timestamp)x.get("completed_at")).toInstant(),lines,payments,returns);
    }

    private List<SerialRef> serials(UUID saleItem){
        return db.query("SELECT s.id,i1.value,i2.value,sn.value,s.status,EXISTS(SELECT 1 FROM sale_return_serial_items rr JOIN sale_return_lines rl ON rl.id=rr.return_line_id WHERE rr.serial_item_id=s.id AND rl.sale_item_id=ss.sale_item_id) returned FROM sale_serial_items ss JOIN inventory_serial_items s ON s.id=ss.serial_item_id LEFT JOIN serial_identifiers i1 ON i1.serial_item_id=s.id AND i1.kind='IMEI' AND i1.slot=1 LEFT JOIN serial_identifiers i2 ON i2.serial_item_id=s.id AND i2.kind='IMEI' AND i2.slot=2 LEFT JOIN serial_identifiers sn ON sn.serial_item_id=s.id AND sn.kind='SERIAL' WHERE ss.sale_item_id=? ORDER BY s.id",
            (r,n)->new SerialRef(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getBoolean(6)),saleItem);
    }

    public List<CustomerBalance> balances(UUID customer){ requireCustomer(customer); return db.query("SELECT currency,coalesce(sum(debit-credit),0) FROM customer_ledger_entries WHERE customer_id=? GROUP BY currency ORDER BY currency",(r,n)->new CustomerBalance(r.getString(1),r.getBigDecimal(2).toPlainString()),customer); }
    public Page<CustomerStatementEntry> statement(UUID customer,String currency,int page,int size){
        if(currency==null||!currency.matches("[A-Z]{3}")||page<0||page>100000||size<1||size>100)throw invalid("INVALID_STATEMENT_QUERY"); requireCustomer(customer);
        long count=db.queryForObject("SELECT count(*) FROM customer_ledger_entries WHERE customer_id=? AND currency=?",Long.class,customer,currency);
        var rows=db.query("SELECT * FROM (SELECT id,source_type,source_id,debit,credit,currency,created_at,sum(debit-credit) OVER (ORDER BY created_at,id) running_balance FROM customer_ledger_entries WHERE customer_id=? AND currency=?) x ORDER BY created_at,id LIMIT ? OFFSET ?",
            (r,n)->new CustomerStatementEntry(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class),r.getBigDecimal(4).toPlainString(),r.getBigDecimal(5).toPlainString(),r.getString(6),r.getTimestamp(7).toInstant(),r.getBigDecimal(8).toPlainString()),customer,currency,size,page*size);
        return new Page<>(rows,count,page,size);
    }

    @Transactional
    public CustomerPaymentResult collect(UUID customer,UUID key,CustomerPaymentRequest in,AuthenticatedUser actor){
        validate(validator,in);requireCustomer(customer); BigDecimal amount=money(in.amount(),false); String reference=text(in.reference()),notes=text(in.notes()); String hash=fingerprint(customer.toString(),in.paymentMethodId().toString(),in.currency(),amount.toPlainString(),reference,notes);lockKey(db,"customer-payment",key);
        var old=db.queryForList("SELECT id,customer_id,request_hash,created_by FROM customer_payments WHERE idempotency_key=?",key);if(!old.isEmpty()){var o=old.getFirst();if(!customer.equals(o.get("customer_id"))||!hash.equals(o.get("request_hash"))||!actor.id().equals(o.get("created_by")))throw conflict("IDEMPOTENCY_CONFLICT");return paymentResult((UUID)o.get("id"));}
        lockKey(db,"customer-balance-"+in.currency(),customer);BigDecimal balance=currentBalance(customer,in.currency());if(balance.signum()<=0||amount.compareTo(balance)>0)throw conflict("PAYMENT_EXCEEDS_BALANCE");
        var method=db.queryForList("SELECT name,account_code,active FROM payment_methods WHERE id=? FOR SHARE",in.paymentMethodId());if(method.isEmpty())throw missing();if(!Boolean.TRUE.equals(method.getFirst().get("active")))throw conflict("INACTIVE_PAYMENT_METHOD");
        UUID id=UUID.randomUUID();long seq=db.queryForObject("SELECT nextval('customer_payment_number_seq')",Long.class);String number="CP-"+String.format(Locale.ROOT,"%06d",seq);
        db.update("INSERT INTO customer_payments(id,payment_number,customer_id,payment_method_id,currency,amount,reference,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?)",id,number,customer,in.paymentMethodId(),in.currency(),amount,reference,notes,key,hash,actor.id());
        db.update("INSERT INTO customer_ledger_entries(id,customer_id,source_type,source_id,debit,credit,currency,created_by) VALUES (?,?,'CUSTOMER_PAYMENT',?,0,?,?,?)",UUID.randomUUID(),customer,id,amount,in.currency(),actor.id());
        UUID journal=UUID.randomUUID();String account=(String)method.getFirst().get("account_code");db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'CUSTOMER_PAYMENT',?,?)",journal,id,actor.id());db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,?, ?,0)",UUID.randomUUID(),journal,account,amount);db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1100',0,?)",UUID.randomUUID(),journal,amount);
        audit.log(actor.id(),"CUSTOMER_PAYMENT","CUSTOMER_PAYMENT",id.toString(),null,"customer="+customer+";amount="+amount+";currency="+in.currency(),null);return paymentResult(id);
    }

    private CustomerPaymentResult paymentResult(UUID id){return db.queryForObject("SELECT p.id,p.payment_number,p.customer_id,p.currency,p.amount,m.name,p.paid_at FROM customer_payments p JOIN payment_methods m ON m.id=p.payment_method_id WHERE p.id=?",(r,n)->new CustomerPaymentResult(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class),r.getString(4),r.getBigDecimal(5).toPlainString(),r.getString(6),r.getTimestamp(7).toInstant()),id);}
    private void requireCustomer(UUID id){if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM customers WHERE id=?)",Boolean.class,id)))throw missing();}
    private BigDecimal currentBalance(UUID customer,String currency){BigDecimal b=db.queryForObject("SELECT coalesce(sum(debit-credit),0) FROM customer_ledger_entries WHERE customer_id=? AND currency=?",BigDecimal.class,customer,currency);return b==null?BigDecimal.ZERO:b;}

    @Transactional
    public SaleReturnResult returnSale(UUID saleId,UUID key,SaleReturnRequest in,AuthenticatedUser actor){
        validate(validator,in);lockKey(db,"sale-return",key);String hash=fingerprint(saleId.toString(),String.valueOf(in.refundToReceivable()),String.valueOf(in.refundMethodId()),text(in.notes()),in.lines().toString());
        var old=db.queryForList("SELECT id,sale_id,request_hash,created_by FROM sale_returns WHERE idempotency_key=?",key);if(!old.isEmpty()){var o=old.getFirst();if(!saleId.equals(o.get("sale_id"))||!hash.equals(o.get("request_hash"))||!actor.id().equals(o.get("created_by")))throw conflict("IDEMPOTENCY_CONFLICT");return returnResult((UUID)o.get("id"));}
        var hs=db.queryForList("SELECT id,warehouse_id,customer_id,currency,status,balance FROM sales WHERE id=? FOR UPDATE",saleId);if(hs.isEmpty())throw missing();var h=hs.getFirst();if("RETURNED".equals(h.get("status"))||"VOIDED".equals(h.get("status")))throw conflict("SALE_NOT_RETURNABLE");UUID warehouse=(UUID)h.get("warehouse_id"),customer=(UUID)h.get("customer_id");String currency=(String)h.get("currency");BigDecimal originalCredit=(BigDecimal)h.get("balance");
        if(Boolean.TRUE.equals(in.refundToReceivable())&&customer==null)throw invalid("CUSTOMER_REQUIRED_FOR_RECEIVABLE_REFUND");if(!Boolean.TRUE.equals(in.refundToReceivable())&&in.refundMethodId()==null)throw invalid("REFUND_METHOD_REQUIRED");
        String refundAccount=null;if(!Boolean.TRUE.equals(in.refundToReceivable())){var m=db.queryForList("SELECT account_code,active FROM payment_methods WHERE id=? FOR SHARE",in.refundMethodId());if(m.isEmpty())throw missing();if(!Boolean.TRUE.equals(m.getFirst().get("active")))throw conflict("INACTIVE_PAYMENT_METHOD");refundAccount=(String)m.getFirst().get("account_code");}
        BigDecimal total=BigDecimal.ZERO,costTotal=BigDecimal.ZERO;List<ReturnPrepared> prepared=new ArrayList<>();Set<UUID> linesSeen=new HashSet<>();
        for(var li:in.lines()){
            if(!linesSeen.add(li.saleItemId()))throw invalid("DUPLICATE_RETURN_LINE");
            var rows=db.queryForList("SELECT id,variant_id,tracking,quantity,net_total,cost_total FROM sale_items WHERE id=? AND sale_id=?",li.saleItemId(),saleId);if(rows.isEmpty())throw missing();var r=rows.getFirst();
            var previous=db.queryForMap("SELECT coalesce(sum(quantity),0) quantity,coalesce(sum(amount),0) amount,coalesce(sum(cost_amount),0) cost FROM sale_return_lines WHERE sale_item_id=?",li.saleItemId());
            int sold=((Number)r.get("quantity")).intValue(),already=((Number)previous.get("quantity")).intValue();if(li.quantity()>sold-already)throw conflict("RETURN_QUANTITY_EXCEEDS_AVAILABLE");String tracking=(String)r.get("tracking");BigDecimal net=(BigDecimal)r.get("net_total"),oldReturnAmount=(BigDecimal)previous.get("amount");BigDecimal amount=returnRevenueShare(net,oldReturnAmount,sold,already,li.quantity());BigDecimal cost;List<UUID> serials=li.serialItemIds();
            if("SERIALIZED".equals(tracking)){
                if(serials.size()!=li.quantity())throw invalid("SERIAL_COUNT_MISMATCH");cost=BigDecimal.ZERO;
                for(UUID sid:serials){
                    var sr=db.queryForList("SELECT s.actual_cost,s.status FROM sale_serial_items ss JOIN inventory_serial_items s ON s.id=ss.serial_item_id WHERE ss.sale_item_id=? AND s.id=? AND NOT EXISTS(SELECT 1 FROM sale_return_serial_items rr JOIN sale_return_lines rl ON rl.id=rr.return_line_id WHERE rr.serial_item_id=s.id AND rl.sale_item_id=ss.sale_item_id) AND (SELECT sm.sale_item_id FROM stock_movements sm WHERE sm.serial_item_id=s.id AND sm.movement_type='SALE' ORDER BY sm.created_at DESC,sm.id DESC LIMIT 1)=ss.sale_item_id FOR UPDATE OF s",li.saleItemId(),sid);if(sr.isEmpty())throw conflict("SERIAL_NOT_RETURNABLE_FROM_THIS_SALE");if(!"SOLD".equals(sr.getFirst().get("status")))throw conflict("SERIAL_NOT_RETURNABLE");cost=cost.add((BigDecimal)sr.getFirst().get("actual_cost"));
                }
            } else {
                if(!serials.isEmpty())throw invalid("UNEXPECTED_SERIALS");BigDecimal originalCost=(BigDecimal)r.get("cost_total"),oldReturnCost=(BigDecimal)previous.get("cost");cost=li.quantity()==sold-already?originalCost.subtract(oldReturnCost):originalCost.multiply(BigDecimal.valueOf(li.quantity())).divide(BigDecimal.valueOf(sold),4,RoundingMode.HALF_UP);
            }
            prepared.add(new ReturnPrepared(li.saleItemId(),(UUID)r.get("variant_id"),tracking,li.quantity(),amount,cost,serials));total=total.add(amount);costTotal=costTotal.add(cost);
        }
        total=total.setScale(4,RoundingMode.HALF_UP);costTotal=costTotal.setScale(4,RoundingMode.HALF_UP);if(total.signum()<=0)throw invalid("EMPTY_RETURN");
        // Collections already take this exact customer/currency advisory lock.
        // Returns must share it: two refunds on different invoices must not
        // both consume the same remaining receivable at the same time.
        if(customer!=null)lockKey(db,"customer-balance-"+currency,customer);
        BigDecimal receivable=customer==null?BigDecimal.ZERO:currentBalance(customer,currency);
        if(originalCredit.signum()>0&&receivable.signum()>0&&!Boolean.TRUE.equals(in.refundToReceivable()))throw conflict("OUTSTANDING_RECEIVABLE_REQUIRES_CREDIT_RETURN");
        if(Boolean.TRUE.equals(in.refundToReceivable())&&total.compareTo(receivable)>0)throw conflict("RETURN_EXCEEDS_RECEIVABLE");
        UUID ret=UUID.randomUUID();long seq=db.queryForObject("SELECT nextval('sale_return_number_seq')",Long.class);String number="SR-"+String.format(Locale.ROOT,"%06d",seq);db.update("INSERT INTO sale_returns(id,return_number,sale_id,customer_id,warehouse_id,currency,refund_method_id,refund_to_receivable,total,cost_total,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",ret,number,saleId,customer,warehouse,currency,in.refundMethodId(),in.refundToReceivable(),total,costTotal,text(in.notes()),key,hash,actor.id());
        for(ReturnPrepared p:prepared){UUID rl=UUID.randomUUID();db.update("INSERT INTO sale_return_lines(id,return_id,sale_item_id,variant_id,quantity,amount,cost_amount) VALUES (?,?,?,?,?,?,?)",rl,ret,p.saleItem(),p.variant(),p.quantity(),p.amount(),p.cost());var b=db.queryForMap("SELECT quantity,total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=? FOR UPDATE",p.variant(),warehouse);int nq=((Number)b.get("quantity")).intValue()+p.quantity();BigDecimal nt=((BigDecimal)b.get("total_cost")).add(p.cost());BigDecimal avg=nq==0?BigDecimal.ZERO:nt.divide(BigDecimal.valueOf(nq),8,RoundingMode.HALF_UP);db.update("UPDATE stock_balances SET quantity=?,total_cost=?,average_cost=?,version=version+1 WHERE variant_id=? AND warehouse_id=?",nq,nt,avg,p.variant(),warehouse);
            if("SERIALIZED".equals(p.tracking()))for(UUID sid:p.serials()){db.update("INSERT INTO sale_return_serial_items(return_line_id,serial_item_id) VALUES (?,?)",rl,sid);db.update("UPDATE inventory_serial_items SET status='RETURNED_PENDING_INSPECTION',version=version+1 WHERE id=?",sid);BigDecimal uc=db.queryForObject("SELECT actual_cost FROM inventory_serial_items WHERE id=?",BigDecimal.class,sid);db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,serial_item_id,sale_return_line_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,?,'SALE_RETURN',1,?,?)",UUID.randomUUID(),p.variant(),warehouse,sid,rl,uc,actor.id());}
            else {BigDecimal uc=p.cost().divide(BigDecimal.valueOf(p.quantity()),8,RoundingMode.HALF_UP);db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,sale_return_line_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,'SALE_RETURN',?,?,?)",UUID.randomUUID(),p.variant(),warehouse,rl,p.quantity(),uc,actor.id());}}
        if(Boolean.TRUE.equals(in.refundToReceivable()))db.update("INSERT INTO customer_ledger_entries(id,customer_id,source_type,source_id,debit,credit,currency,created_by) VALUES (?,?,'SALE_RETURN',?,0,?,?,?)",UUID.randomUUID(),customer,ret,total,currency,actor.id());
        UUID j=UUID.randomUUID();db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'SALE_RETURN',?,?)",j,ret,actor.id());db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'4000',?,0)",UUID.randomUUID(),j,total);db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,?,0,?)",UUID.randomUUID(),j,Boolean.TRUE.equals(in.refundToReceivable())?"1100":refundAccount,total);if(costTotal.signum()>0){db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1200',?,0)",UUID.randomUUID(),j,costTotal);db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'5000',0,?)",UUID.randomUUID(),j,costTotal);}
        int soldTotal=db.queryForObject("SELECT coalesce(sum(quantity),0) FROM sale_items WHERE sale_id=?",Integer.class,saleId);int returned=db.queryForObject("SELECT coalesce(sum(rl.quantity),0) FROM sale_return_lines rl JOIN sale_items si ON si.id=rl.sale_item_id WHERE si.sale_id=?",Integer.class,saleId);String status=returned>=soldTotal?"RETURNED":"PARTIALLY_RETURNED";db.update("UPDATE sales SET status=? WHERE id=?",status,saleId);audit.log(actor.id(),"SALE_RETURN","SALE_RETURN",ret.toString(),null,"sale="+saleId+";total="+total+";cost="+costTotal,null);return returnResult(ret);
    }

    private record ReturnPrepared(UUID saleItem,UUID variant,String tracking,int quantity,BigDecimal amount,BigDecimal cost,List<UUID> serials){}
    private SaleReturnResult returnResult(UUID id){return db.queryForObject("SELECT r.id,r.return_number,r.sale_id,r.total,r.cost_total,s.status,r.returned_at FROM sale_returns r JOIN sales s ON s.id=r.sale_id WHERE r.id=?",(r,n)->new SaleReturnResult(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class),r.getBigDecimal(4).toPlainString(),r.getBigDecimal(5).toPlainString(),r.getString(6),r.getTimestamp(7).toInstant()),id);}
}
