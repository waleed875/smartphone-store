package com.smartphonestore.sales;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import com.smartphonestore.inventory.InventoryRules;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.*;
import java.util.*;
import static com.smartphonestore.sales.CustomerDtos.*;
import static com.smartphonestore.sales.SalesSupport.*;

@Service
@Transactional(readOnly=true)
public class CustomerService {
    private final JdbcTemplate db; private final AuditService audit; private final Validator validator;
    public CustomerService(JdbcTemplate db,AuditService audit,Validator validator){this.db=db;this.audit=audit;this.validator=validator;}
    private Customer map(ResultSet s,int n)throws SQLException{return new Customer(s.getObject("id",UUID.class),s.getString("code"),s.getString("name"),s.getString("phone"),s.getString("whatsapp"),s.getString("address"),s.getString("notes"),s.getBoolean("active"),s.getLong("version"));}
    public Customer get(UUID id){return db.query("SELECT * FROM customers WHERE id=?",this::map,id).stream().findFirst().orElseThrow(SalesSupport::missing);}
    public Page<Customer> list(String q,Boolean active,int page,int size){if(q==null||q.length()>160||page<0||size<1||size>100)throw invalid("INVALID_PAGE");String term=InventoryRules.normalizeDigits(q.strip());String where=" WHERE position(lower(?) in lower(name||' '||code||' '||phone||' '||whatsapp))>0";if(active!=null)where+=active?" AND active":" AND NOT active";long total=db.queryForObject("SELECT count(*) FROM customers"+where,Long.class,term);var rows=db.query("SELECT * FROM customers"+where+" ORDER BY lower(name),id LIMIT ? OFFSET ?",this::map,term,size,page*size);return new Page<>(rows,total,page,size);}
    private CustomerInput clean(CustomerInput i){validate(validator,i);var r=new CustomerInput(i.name().strip(),phone(i.phone()),phone(i.whatsapp()),text(i.address()),text(i.notes()));validate(validator,r);return r;}
    @Transactional public Customer create(UUID key,CustomerInput input,AuthenticatedUser actor){var r=clean(input);String hash=fingerprint(r.name(),r.phone(),r.whatsapp(),r.address(),r.notes());lockKey(db,"customer",key);var old=db.queryForList("SELECT id,request_hash,created_by FROM customers WHERE idempotency_key=?",key);if(!old.isEmpty()){var row=old.getFirst();if(!hash.equals(row.get("request_hash"))||!actor.id().equals(row.get("created_by")))throw conflict("IDEMPOTENCY_CONFLICT");return get((UUID)row.get("id"));}UUID id=UUID.randomUUID();long seq=db.queryForObject("SELECT nextval('customer_number_seq')",Long.class);String code="CUS-"+String.format(Locale.ROOT,"%06d",seq);db.update("INSERT INTO customers(id,code,name,phone,whatsapp,address,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?)",id,code,r.name(),r.phone(),r.whatsapp(),r.address(),r.notes(),key,hash,actor.id());audit.log(actor.id(),"CUSTOMER_CREATE","CUSTOMER",id.toString(),null,r.toString(),null);return get(id);}
    @Transactional public Customer update(UUID id,CustomerUpdate request,AuthenticatedUser actor){validate(validator,request);var r=clean(request.data());Customer old=db.query("SELECT * FROM customers WHERE id=? FOR UPDATE",this::map,id).stream().findFirst().orElseThrow(SalesSupport::missing);if(old.version()!=request.version())throw conflict("STALE_VERSION");db.update("UPDATE customers SET name=?,phone=?,whatsapp=?,address=?,notes=?,active=?,version=version+1,updated_at=now() WHERE id=?",r.name(),r.phone(),r.whatsapp(),r.address(),r.notes(),request.active(),id);audit.log(actor.id(),"CUSTOMER_UPDATE","CUSTOMER",id.toString(),old.toString(),request.toString(),null);return get(id);}
}
