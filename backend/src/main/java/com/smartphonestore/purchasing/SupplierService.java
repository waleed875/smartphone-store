package com.smartphonestore.purchasing;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import com.smartphonestore.inventory.InventoryRules;
import jakarta.validation.Validator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;
import static com.smartphonestore.purchasing.PurchasingDtos.*;
import static com.smartphonestore.purchasing.PurchasingSupport.*;

@Service
@Transactional(readOnly=true)
public class SupplierService {
    private final JdbcTemplate db;
    private final AuditService audit;
    private final Validator validator;
    public SupplierService(JdbcTemplate db, AuditService audit, Validator validator) {
        this.db=db; this.audit=audit; this.validator=validator;
    }
    private Supplier map(ResultSet s,int row) throws SQLException {
        return new Supplier(s.getObject("id",UUID.class),s.getString("code"),s.getString("name"),
            s.getString("contact_name"),s.getString("phone"),s.getString("email"),s.getString("address"),
            s.getString("notes"),s.getBoolean("active"),s.getLong("version"));
    }
    public Supplier get(UUID id) {
        return db.query("SELECT * FROM suppliers WHERE id=?",this::map,id).stream().findFirst().orElseThrow(PurchasingSupport::missing);
    }
    public Page<Supplier> list(String q,Boolean active,int page,int size) {
        page(q,page,size);
        String term=InventoryRules.normalizeDigits(q.strip());
        String where=" WHERE position(lower(?) in lower(name||' '||code||' '||phone||' '||contact_name))>0";
        if (active!=null) where+=active?" AND active":" AND NOT active";
        long count=db.queryForObject("SELECT count(*) FROM suppliers"+where,Long.class,term);
        var rows=db.query("SELECT * FROM suppliers"+where+" ORDER BY lower(name),id LIMIT ? OFFSET ?",this::map,term,size,page*size);
        return new Page<>(rows,count,page,size);
    }
    private SupplierInput clean(SupplierInput input) {
        validate(validator,input);
        SupplierInput result=new SupplierInput(input.name().strip(),text(input.contactName()),phone(input.phone()),
            text(input.email()).toLowerCase(Locale.ROOT),text(input.address()),text(input.notes()));
        validate(validator,result); return result;
    }
    @Transactional
    public Supplier create(UUID key,SupplierInput input,AuthenticatedUser actor) {
        SupplierInput r=clean(input);
        String hash=fingerprint(r.name(),r.contactName(),r.phone(),r.email(),r.address(),r.notes());
        lockKey(db,"supplier",key);
        var previous=db.queryForList("SELECT id,request_hash,created_by FROM suppliers WHERE idempotency_key=?",key);
        if (!previous.isEmpty()) {
            var row=previous.getFirst();
            if (!hash.equals(row.get("request_hash")) || !actor.id().equals(row.get("created_by")))
                throw conflict("IDEMPOTENCY_CONFLICT");
            return get((UUID)row.get("id"));
        }
        UUID id=UUID.randomUUID();
        long number=db.queryForObject("SELECT nextval('supplier_number_seq')",Long.class);
        String code="SUP-"+String.format(Locale.ROOT,"%06d",number);
        db.update("INSERT INTO suppliers(id,code,name,contact_name,phone,email,address,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            id,code,r.name(),r.contactName(),r.phone(),r.email(),r.address(),r.notes(),key,hash,actor.id());
        audit.log(actor.id(),"SUPPLIER_CREATE","SUPPLIER",id.toString(),null,r.toString(),null);
        return get(id);
    }
    @Transactional
    public Supplier update(UUID id,SupplierUpdate request,AuthenticatedUser actor) {
        validate(validator,request); SupplierInput r=clean(request.data());
        Supplier old=db.query("SELECT * FROM suppliers WHERE id=? FOR UPDATE",this::map,id)
            .stream().findFirst().orElseThrow(PurchasingSupport::missing);
        if (old.version()!=request.version()) throw conflict("STALE_VERSION");
        db.update("UPDATE suppliers SET name=?,contact_name=?,phone=?,email=?,address=?,notes=?,active=?,version=version+1,updated_at=now() WHERE id=?",
            r.name(),r.contactName(),r.phone(),r.email(),r.address(),r.notes(),request.active(),id);
        audit.log(actor.id(),"SUPPLIER_UPDATE","SUPPLIER",id.toString(),old.toString(),request.toString(),null);
        return get(id);
    }
}
