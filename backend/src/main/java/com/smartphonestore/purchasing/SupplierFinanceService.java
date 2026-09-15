package com.smartphonestore.purchasing;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import static com.smartphonestore.purchasing.SupplierFinanceDtos.*;
import static com.smartphonestore.purchasing.PurchasingSupport.*;

@Service
@Transactional(readOnly=true)
public class SupplierFinanceService {
    private final JdbcTemplate db; private final AuditService audit; private final Validator validator;
    public SupplierFinanceService(JdbcTemplate db,AuditService audit,Validator validator){this.db=db;this.audit=audit;this.validator=validator;}

    public List<PaymentMethod> methods(){
        return db.query("SELECT id,code,name,account_code FROM payment_methods WHERE active ORDER BY code",
            (s,n)->new PaymentMethod(s.getObject(1,UUID.class),s.getString(2),s.getString(3),s.getString(4)));
    }
    public List<SupplierBalance> balances(UUID supplier){
        requireSupplier(supplier);
        return db.query("""
            SELECT currency,coalesce(sum(credit-debit),0) balance
            FROM supplier_ledger_entries WHERE supplier_id=? GROUP BY currency ORDER BY currency
            """,(s,n)->new SupplierBalance(s.getString(1),s.getBigDecimal(2).toPlainString()),supplier);
    }
    private void requireSupplier(UUID id){
        if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM suppliers WHERE id=?)",Boolean.class,id))) throw missing();
    }
    private BigDecimal balance(UUID supplier,String currency){
        BigDecimal value=db.queryForObject("SELECT coalesce(sum(credit-debit),0) FROM supplier_ledger_entries WHERE supplier_id=? AND currency=?",BigDecimal.class,supplier,currency);
        return value==null?BigDecimal.ZERO:value;
    }
    private StatementEntry statement(ResultSet s,int row)throws SQLException{
        return new StatementEntry(s.getObject("id",UUID.class),s.getString("source_type"),s.getObject("source_id",UUID.class),
            s.getBigDecimal("debit").toPlainString(),s.getBigDecimal("credit").toPlainString(),s.getString("currency"),
            s.getTimestamp("created_at").toInstant(),s.getBigDecimal("running_balance").toPlainString());
    }
    public Page<StatementEntry> statement(UUID supplier,String currency,int page,int size){
        if(currency==null||!currency.matches("[A-Z]{3}")||page<0||page>100000||size<1||size>100) throw invalid("INVALID_STATEMENT_QUERY");
        requireSupplier(supplier);
        long count=db.queryForObject("SELECT count(*) FROM supplier_ledger_entries WHERE supplier_id=? AND currency=?",Long.class,supplier,currency);
        var rows=db.query("""
            SELECT * FROM (
              SELECT id,source_type,source_id,debit,credit,currency,created_at,
                     sum(credit-debit) OVER (ORDER BY created_at,id) AS running_balance
              FROM supplier_ledger_entries WHERE supplier_id=? AND currency=?
            ) x ORDER BY created_at,id LIMIT ? OFFSET ?
            """,this::statement,supplier,currency,size,page*size);
        return new Page<>(rows,count,page,size);
    }
    private PaymentResult result(UUID id){
        return db.queryForObject("""
            SELECT p.id,p.payment_number,p.supplier_id,p.currency,p.amount,m.name,p.paid_at
            FROM supplier_payments p JOIN payment_methods m ON m.id=p.payment_method_id WHERE p.id=?
            """,(s,n)->new PaymentResult(s.getObject(1,UUID.class),s.getString(2),s.getObject(3,UUID.class),s.getString(4),
                s.getBigDecimal(5).toPlainString(),s.getString(6),s.getTimestamp(7).toInstant()),id);
    }
    @Transactional
    public PaymentResult pay(UUID supplier,UUID key,PaymentRequest input,AuthenticatedUser actor){
        validate(validator,input); requireSupplier(supplier);
        try{Currency.getInstance(input.currency());}catch(IllegalArgumentException ex){throw invalid("INVALID_CURRENCY");}
        BigDecimal amount=PurchaseMath.money(input.amount(),false); String reference=text(input.reference()),notes=text(input.notes());
        String hash=fingerprint(supplier.toString(),input.paymentMethodId().toString(),input.currency(),amount.toPlainString(),reference,notes);
        lockKey(db,"supplier-payment",key);
        var old=db.queryForList("SELECT id,supplier_id,request_hash,created_by FROM supplier_payments WHERE idempotency_key=?",key);
        if(!old.isEmpty()){
            var row=old.getFirst();
            if(!supplier.equals(row.get("supplier_id"))||!hash.equals(row.get("request_hash"))||!actor.id().equals(row.get("created_by"))) throw conflict("IDEMPOTENCY_CONFLICT");
            return result((UUID)row.get("id"));
        }
        lockKey(db,"supplier-balance-"+input.currency(),supplier);
        var method=db.queryForList("SELECT code,account_code,active FROM payment_methods WHERE id=? FOR SHARE",input.paymentMethodId());
        if(method.isEmpty()) throw missing(); if(!Boolean.TRUE.equals(method.getFirst().get("active"))) throw conflict("INACTIVE_PAYMENT_METHOD");
        BigDecimal outstanding=balance(supplier,input.currency());
        if(outstanding.signum()<=0||amount.compareTo(outstanding)>0) throw conflict("PAYMENT_EXCEEDS_BALANCE");
        UUID id=UUID.randomUUID(); long seq=db.queryForObject("SELECT nextval('supplier_payment_number_seq')",Long.class);
        String number="SP-"+String.format(Locale.ROOT,"%06d",seq);
        db.update("INSERT INTO supplier_payments(id,payment_number,supplier_id,payment_method_id,currency,amount,reference,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            id,number,supplier,input.paymentMethodId(),input.currency(),amount,reference,notes,key,hash,actor.id());
        db.update("INSERT INTO supplier_ledger_entries(id,supplier_id,source_type,source_id,debit,credit,currency,created_by) VALUES (?,?,'SUPPLIER_PAYMENT',?,?,0,?,?)",
            UUID.randomUUID(),supplier,id,amount,input.currency(),actor.id());
        UUID journal=UUID.randomUUID(); String account=(String)method.getFirst().get("account_code");
        db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'SUPPLIER_PAYMENT',?,?)",journal,id,actor.id());
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'2000',?,0)",UUID.randomUUID(),journal,amount);
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,?,0,?)",UUID.randomUUID(),journal,account,amount);
        audit.log(actor.id(),"SUPPLIER_PAYMENT","SUPPLIER_PAYMENT",id.toString(),null,"supplier="+supplier+";amount="+amount+";currency="+input.currency(),null);
        return result(id);
    }
}
