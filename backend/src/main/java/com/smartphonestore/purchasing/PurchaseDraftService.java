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
import java.util.*;
import static com.smartphonestore.purchasing.PurchasingDtos.*;
import static com.smartphonestore.purchasing.PurchasingSupport.*;

/** Purchase drafts only: no receipts, supplier debt, tax, stock or accounting writes. */
@Service
@Transactional(readOnly=true)
public class PurchaseDraftService {
    private final JdbcTemplate db;
    private final AuditService audit;
    private final Validator validator;
    public PurchaseDraftService(JdbcTemplate db,AuditService audit,Validator validator) {
        this.db=db;this.audit=audit;this.validator=validator;
    }
    private static final String SELECT="""
        SELECT d.*,s.name AS supplier_name,w.name AS warehouse_name
        FROM purchase_drafts d JOIN suppliers s ON s.id=d.supplier_id
        JOIN warehouses w ON w.id=d.warehouse_id
        """;
    private DraftHeader header(ResultSet s,int row) throws SQLException {
        return new DraftHeader(s.getObject("id",UUID.class),s.getString("document_number"),
            s.getObject("supplier_id",UUID.class),s.getString("supplier_name"),s.getString("supplier_invoice"),
            s.getObject("warehouse_id",UUID.class),s.getString("warehouse_name"),s.getDate("document_date").toLocalDate(),
            s.getString("currency"),s.getString("status"),s.getBigDecimal("subtotal").toPlainString(),
            s.getBigDecimal("discount").toPlainString(),s.getBigDecimal("total").toPlainString(),
            s.getString("notes"),s.getString("cancel_reason"),s.getLong("version"));
    }
    private DraftHeader header(UUID id,boolean lock) {
        return db.query(SELECT+" WHERE d.id=?"+(lock?" FOR UPDATE OF d":""),this::header,id)
            .stream().findFirst().orElseThrow(PurchasingSupport::missing);
    }
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Draft get(UUID id) {
        DraftHeader h=header(id,false);
        var lines=db.query("SELECT * FROM purchase_draft_lines WHERE draft_id=? ORDER BY line_number",
            (s,n)->new DraftLine(s.getObject("id",UUID.class),s.getObject("variant_id",UUID.class),
                s.getString("description"),s.getString("sku"),s.getString("tracking"),s.getInt("quantity"),
                s.getBigDecimal("unit_cost").toPlainString(),s.getBigDecimal("line_total").toPlainString()),id);
        return new Draft(h,lines);
    }
    public Page<DraftHeader> list(String q,String status,int page,int size) {
        page(q,page,size);
        if (!Set.of("","DRAFT","RECEIVED","CANCELLED").contains(status)) throw invalid("INVALID_DRAFT_STATUS");
        String term=InventoryRules.normalizeDigits(q.strip());
        String where=" WHERE position(lower(?) in lower(d.document_number||' '||s.name||' '||d.supplier_invoice))>0";
        if (!status.isEmpty()) where+=" AND d.status='"+status+"'"; // validated fixed enum above
        long count=db.queryForObject("SELECT count(*) FROM purchase_drafts d JOIN suppliers s ON s.id=d.supplier_id"+where,Long.class,term);
        var rows=db.query(SELECT+where+" ORDER BY d.created_at DESC,d.id LIMIT ? OFFSET ?",this::header,term,size,page*size);
        return new Page<>(rows,count,page,size);
    }
    private DraftInput clean(DraftInput r) {
        validate(validator,r);
        if (r.documentDate().getYear()<1900 || r.documentDate().getYear()>2200) throw invalid("INVALID_PURCHASE_DATE");
        String currency=r.currency().trim().toUpperCase(Locale.ROOT);
        try { Currency.getInstance(currency); } catch (IllegalArgumentException e) { throw invalid("INVALID_CURRENCY"); }
        String storeCurrency=db.queryForObject("SELECT currency FROM store_settings WHERE id=1",String.class);
        if (!currency.equals(storeCurrency)) throw conflict("PURCHASE_CURRENCY_MUST_MATCH_STORE");
        Set<UUID> seen=new HashSet<>();
        for (var line:r.lines()) if (!seen.add(line.variantId())) throw invalid("DUPLICATE_PURCHASE_VARIANT");
        return new DraftInput(r.supplierId(),text(r.supplierInvoice()),r.warehouseId(),r.documentDate(),currency,
            PurchaseMath.money(r.discount(),true),text(r.notes()),r.lines().stream()
                .map(l->new DraftLineInput(l.variantId(),l.quantity(),PurchaseMath.money(l.unitCost(),false))).toList());
    }
    private String hash(DraftInput r) {
        List<String> fields=new ArrayList<>(List.of(r.supplierId().toString(),r.supplierInvoice(),r.warehouseId().toString(),
            r.documentDate().toString(),r.currency(),r.discount().toPlainString(),r.notes()));
        for (var l:r.lines()) { fields.add(l.variantId().toString()); fields.add(Integer.toString(l.quantity()));fields.add(l.unitCost().toPlainString()); }
        return fingerprint(fields.toArray(String[]::new));
    }
    private record Item(String description,String sku,String tracking) {}
    private Map<UUID,Item> validateReferences(DraftInput r,UUID ownId) {
        var suppliers=db.queryForList("SELECT active FROM suppliers WHERE id=? FOR SHARE",r.supplierId());
        if (suppliers.isEmpty()) throw missing();
        if (!Boolean.TRUE.equals(suppliers.getFirst().get("active"))) throw conflict("INACTIVE_SUPPLIER");
        if (!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM warehouses WHERE id=?)",Boolean.class,r.warehouseId()))) throw missing();
        if (!r.supplierInvoice().isEmpty() && Boolean.TRUE.equals(db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM purchase_drafts WHERE supplier_id=?
              AND lower(btrim(supplier_invoice))=lower(?) AND status<>'CANCELLED' AND id<>?)
            """,Boolean.class,r.supplierId(),r.supplierInvoice(),ownId))) throw conflict("DUPLICATE_SUPPLIER_INVOICE");
        Map<UUID,Item> items=new HashMap<>();
        for (UUID id:r.lines().stream().map(DraftLineInput::variantId).sorted().toList()) {
            var rows=db.queryForList("SELECT v.sku,v.name,p.name AS product_name,p.tracking,v.active FROM product_variants v JOIN products p ON p.id=v.product_id WHERE v.id=? FOR SHARE OF v",id);
            if (rows.isEmpty()) throw missing(); var row=rows.getFirst();
            if (!Boolean.TRUE.equals(row.get("active"))) throw conflict("INACTIVE_PRODUCT");
            items.put(id,new Item(row.get("product_name")+" / "+row.get("name"),(String)row.get("sku"),(String)row.get("tracking")));
        }
        return items;
    }
    private void lines(UUID id,DraftInput r,Map<UUID,Item> items) {
        int position=0;
        for (var line:r.lines()) {
            Item item=items.get(line.variantId());
            db.update("INSERT INTO purchase_draft_lines(id,draft_id,line_number,variant_id,description,sku,tracking,quantity,unit_cost) VALUES (?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(),id,++position,line.variantId(),item.description(),item.sku(),item.tracking(),line.quantity(),line.unitCost());
        }
    }
    private PurchaseMath.Totals totals(DraftInput r) {
        return PurchaseMath.calculate(r.lines().stream().map(l->new PurchaseMath.Line(l.quantity(),l.unitCost())).toList(),r.discount());
    }
    @Transactional
    public Draft create(UUID key,DraftInput input,AuthenticatedUser actor) {
        DraftInput r=clean(input);var amounts=totals(r);String hash=hash(r);
        lockKey(db,"purchase-draft",key);
        var previous=db.queryForList("SELECT id,request_hash,created_by FROM purchase_drafts WHERE idempotency_key=?",key);
        if (!previous.isEmpty()) {
            var row=previous.getFirst();
            if (!hash.equals(row.get("request_hash")) || !actor.id().equals(row.get("created_by"))) throw conflict("IDEMPOTENCY_CONFLICT");
            return get((UUID)row.get("id"));
        }
        UUID id=UUID.randomUUID();var items=validateReferences(r,id);
        long number=db.queryForObject("SELECT nextval('purchase_draft_number_seq')",Long.class);
        String document="PD-"+String.format(Locale.ROOT,"%06d",number);
        db.update("INSERT INTO purchase_drafts(id,document_number,supplier_id,supplier_invoice,warehouse_id,document_date,currency,subtotal,discount,total,notes,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            id,document,r.supplierId(),r.supplierInvoice(),r.warehouseId(),r.documentDate(),r.currency(),amounts.subtotal(),amounts.discount(),amounts.total(),r.notes(),key,hash,actor.id());
        lines(id,r,items);
        audit.log(actor.id(),"PURCHASE_DRAFT_CREATE","PURCHASE_DRAFT",id.toString(),null,r.toString(),null);
        return get(id);
    }
    @Transactional
    public Draft update(UUID id,DraftUpdate request,AuthenticatedUser actor) {
        validate(validator,request);DraftInput r=clean(request.data());var amounts=totals(r);
        DraftHeader old=header(id,true);
        if (!old.status().equals("DRAFT")) throw conflict("DRAFT_NOT_EDITABLE");
        if (old.version()!=request.version()) throw conflict("STALE_VERSION");
        var items=validateReferences(r,id);
        db.update("UPDATE purchase_drafts SET supplier_id=?,supplier_invoice=?,warehouse_id=?,document_date=?,currency=?,subtotal=?,discount=?,total=?,notes=?,version=version+1,updated_at=now() WHERE id=?",
            r.supplierId(),r.supplierInvoice(),r.warehouseId(),r.documentDate(),r.currency(),amounts.subtotal(),amounts.discount(),amounts.total(),r.notes(),id);
        db.update("DELETE FROM purchase_draft_lines WHERE draft_id=?",id);lines(id,r,items);
        audit.log(actor.id(),"PURCHASE_DRAFT_UPDATE","PURCHASE_DRAFT",id.toString(),old.toString(),r.toString(),null);
        return get(id);
    }
    @Transactional
    public Draft cancel(UUID id,CancelInput r,AuthenticatedUser actor) {
        validate(validator,r);DraftHeader old=header(id,true);String reason=r.reason().strip();
        if (old.status().equals("CANCELLED") && old.version()==r.version()+1 && reason.equals(old.cancelReason())) return get(id);
        if (!old.status().equals("DRAFT")) throw conflict("DRAFT_NOT_EDITABLE");
        if (old.version()!=r.version()) throw conflict("STALE_VERSION");
        db.update("UPDATE purchase_drafts SET status='CANCELLED',cancel_reason=?,version=version+1,updated_at=now() WHERE id=?",reason,id);
        audit.log(actor.id(),"PURCHASE_DRAFT_CANCEL","PURCHASE_DRAFT",id.toString(),old.toString(),reason,null);
        return get(id);
    }
}
