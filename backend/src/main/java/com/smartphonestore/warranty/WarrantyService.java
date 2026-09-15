package com.smartphonestore.warranty;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import com.smartphonestore.common.ApiException;
import com.smartphonestore.inventory.InventoryRules;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.Year;
import java.util.*;
import java.util.HexFormat;

import static com.smartphonestore.warranty.WarrantyDtos.*;

@Service
@Transactional(readOnly = true)
public class WarrantyService {
    private final JdbcTemplate db;
    private final AuditService audit;
    private final Validator validator;

    public WarrantyService(JdbcTemplate db, AuditService audit, Validator validator) {
        this.db = db;
        this.audit = audit;
        this.validator = validator;
    }

    public List<EligibleUnit> eligible(String query) {
        String q = text(query);
        if (q.length() > 160) throw invalid("INVALID_SEARCH");
        String normalized = InventoryRules.normalizeDigits(q);
        String like = "%" + normalized.toLowerCase(Locale.ROOT) + "%";
        String sql = """
            WITH returned AS (
              SELECT sale_item_id,coalesce(sum(quantity),0)::int qty
              FROM sale_return_lines GROUP BY sale_item_id
            ), candidates AS (
              SELECT s.id sale_id,s.document_number,i.id sale_item_id,NULL::uuid serial_item_id,
                     i.description,i.sku,i.tracking,c.name customer_name,c.phone customer_phone,
                     NULL::varchar imei1,NULL::varchar imei2,NULL::varchar serial_number,
                     i.warranty_until,(i.quantity-coalesce(r.qty,0))::int remaining_quantity,s.completed_at
              FROM sale_items i JOIN sales s ON s.id=i.sale_id
              LEFT JOIN customers c ON c.id=s.customer_id LEFT JOIN returned r ON r.sale_item_id=i.id
              WHERE i.tracking='QUANTITY' AND s.status IN ('COMPLETED','PARTIALLY_RETURNED')
                AND i.quantity-coalesce(r.qty,0)>0
              UNION ALL
              SELECT s.id,s.document_number,i.id,ss.serial_item_id,
                     i.description,i.sku,i.tracking,c.name,c.phone,
                     i1.value,i2.value,sn.value,i.warranty_until,1,s.completed_at
              FROM sale_items i JOIN sales s ON s.id=i.sale_id
              JOIN sale_serial_items ss ON ss.sale_item_id=i.id
              JOIN inventory_serial_items si ON si.id=ss.serial_item_id
              LEFT JOIN customers c ON c.id=s.customer_id
              LEFT JOIN serial_identifiers i1 ON i1.serial_item_id=si.id AND i1.kind='IMEI' AND i1.slot=1
              LEFT JOIN serial_identifiers i2 ON i2.serial_item_id=si.id AND i2.kind='IMEI' AND i2.slot=2
              LEFT JOIN serial_identifiers sn ON sn.serial_item_id=si.id AND sn.kind='SERIAL'
              WHERE i.tracking='SERIALIZED' AND s.status IN ('COMPLETED','PARTIALLY_RETURNED')
                AND si.status='SOLD'
                AND (SELECT sm.sale_item_id FROM stock_movements sm
                     WHERE sm.serial_item_id=si.id AND sm.movement_type='SALE'
                     ORDER BY sm.created_at DESC,sm.id DESC LIMIT 1)=i.id
            )
            SELECT *, (warranty_until IS NOT NULL AND warranty_until>=CURRENT_DATE) under_warranty
            FROM candidates
            WHERE lower(document_number||' '||description||' '||sku||' '||coalesce(customer_name,'')||' '||
                        coalesce(imei1,'')||' '||coalesce(imei2,'')||' '||coalesce(serial_number,'')) LIKE ?
            ORDER BY completed_at DESC,sale_item_id,serial_item_id NULLS FIRST LIMIT 50
            """;
        return db.query(sql, (r,n) -> new EligibleUnit(
                r.getObject("sale_id", UUID.class), r.getString("document_number"),
                r.getObject("sale_item_id", UUID.class), r.getObject("serial_item_id", UUID.class),
                r.getString("description"), r.getString("sku"), r.getString("tracking"),
                r.getString("customer_name"), r.getString("customer_phone"), r.getString("imei1"),
                r.getString("imei2"), r.getString("serial_number"), r.getObject("warranty_until", LocalDate.class),
                r.getInt("remaining_quantity"), r.getBoolean("under_warranty"), r.getTimestamp("completed_at").toInstant()), like);
    }

    public Page<CaseSummary> cases(String query, String status, int page, int size) {
        if (page < 0 || page > 100000 || size < 1 || size > 100) throw invalid("INVALID_PAGE");
        String q = text(query);
        if (q.length() > 160) throw invalid("INVALID_SEARCH");
        String st = text(status).toUpperCase(Locale.ROOT);
        if (!st.isEmpty()) {
            try { CaseStatus.valueOf(st); } catch (Exception e) { throw invalid("INVALID_STATUS"); }
        }
        String where = " WHERE lower(w.case_number||' '||s.document_number||' '||i.description||' '||i.sku||' '||coalesce(c.name,'')||' '||coalesce(w.contact_name,'')||' '||coalesce(i1.value,'')||' '||coalesce(i2.value,'')||' '||coalesce(sn.value,'')) LIKE ? AND (?='' OR w.status=?)";
        String from = " FROM warranty_cases w JOIN sales s ON s.id=w.sale_id JOIN sale_items i ON i.id=w.sale_item_id LEFT JOIN customers c ON c.id=w.customer_id LEFT JOIN serial_identifiers i1 ON i1.serial_item_id=w.serial_item_id AND i1.kind='IMEI' AND i1.slot=1 LEFT JOIN serial_identifiers i2 ON i2.serial_item_id=w.serial_item_id AND i2.kind='IMEI' AND i2.slot=2 LEFT JOIN serial_identifiers sn ON sn.serial_item_id=w.serial_item_id AND sn.kind='SERIAL'";
        String like = "%" + InventoryRules.normalizeDigits(q).toLowerCase(Locale.ROOT) + "%";
        long count = Optional.ofNullable(db.queryForObject("SELECT count(*)" + from + where, Long.class, like, st, st)).orElse(0L);
        String select = "SELECT w.id,w.case_number,w.case_type,w.status,s.document_number,i.description,i.sku,coalesce(i1.value,sn.value,'') serial_label,c.name customer_name,w.contact_name,w.contact_phone,w.coverage_until,w.opened_at,w.updated_at,w.version";
        List<CaseSummary> rows = db.query(select + from + where + " ORDER BY w.updated_at DESC,w.id LIMIT ? OFFSET ?", (r,n) -> mapSummary(r), like, st, st, size, page * size);
        return new Page<>(rows, count, page, size);
    }

    public CaseDetail detail(UUID id) {
        String sql = """
            SELECT w.id,w.case_number,w.case_type,w.status,s.document_number,i.description,i.sku,
                   coalesce(i1.value,sn.value,'') serial_label,c.name customer_name,w.contact_name,w.contact_phone,
                   w.coverage_until,w.opened_at,w.updated_at,w.version,w.sale_id,w.sale_item_id,w.serial_item_id,
                   w.quantity,w.issue,w.received_condition,w.diagnosis,w.resolution,w.assigned_to,u.display_name assigned_name,w.closed_at
            FROM warranty_cases w JOIN sales s ON s.id=w.sale_id JOIN sale_items i ON i.id=w.sale_item_id
            LEFT JOIN customers c ON c.id=w.customer_id LEFT JOIN app_users u ON u.id=w.assigned_to
            LEFT JOIN serial_identifiers i1 ON i1.serial_item_id=w.serial_item_id AND i1.kind='IMEI' AND i1.slot=1
            LEFT JOIN serial_identifiers sn ON sn.serial_item_id=w.serial_item_id AND sn.kind='SERIAL'
            WHERE w.id=?
            """;
        var rows = db.queryForList(sql, id);
        if (rows.isEmpty()) throw missing();
        var x = rows.getFirst();
        CaseSummary summary = new CaseSummary((UUID)x.get("id"),(String)x.get("case_number"),(String)x.get("case_type"),(String)x.get("status"),(String)x.get("document_number"),(String)x.get("description"),(String)x.get("sku"),(String)x.get("serial_label"),(String)x.get("customer_name"),(String)x.get("contact_name"),(String)x.get("contact_phone"),localDate(x.get("coverage_until")),((Timestamp)x.get("opened_at")).toInstant(),((Timestamp)x.get("updated_at")).toInstant(),((Number)x.get("version")).longValue());
        List<EventView> events = db.query("SELECT e.id,e.event_type,e.from_status,e.to_status,e.note,u.display_name,e.created_at FROM warranty_case_events e JOIN app_users u ON u.id=e.created_by WHERE e.case_id=? ORDER BY e.created_at,e.id", (r,n) -> new EventView(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getTimestamp(7).toInstant()), id);
        Timestamp closed = (Timestamp)x.get("closed_at");
        return new CaseDetail(summary,(UUID)x.get("sale_id"),(UUID)x.get("sale_item_id"),(UUID)x.get("serial_item_id"),((Number)x.get("quantity")).intValue(),(String)x.get("issue"),(String)x.get("received_condition"),(String)x.get("diagnosis"),(String)x.get("resolution"),(UUID)x.get("assigned_to"),(String)x.get("assigned_name"),closed==null?null:closed.toInstant(),events);
    }

    @Transactional
    public CaseDetail create(UUID key, CreateCase input, AuthenticatedUser actor) {
        validate(input);
        lock("warranty-case", key);
        String issue = required(input.issue(), "ISSUE_REQUIRED");
        String condition = text(input.receivedCondition());
        String contactName = text(input.contactName());
        String contactPhone = phone(input.contactPhone());
        String hash = fingerprint(input.saleItemId().toString(), Objects.toString(input.serialItemId(),""), input.type().name(), Integer.toString(input.quantity()), issue, condition, contactName, contactPhone, Objects.toString(input.assignedTo(),""));
        var previous = db.queryForList("SELECT id,request_hash,opened_by FROM warranty_cases WHERE idempotency_key=?", key);
        if (!previous.isEmpty()) {
            var p = previous.getFirst();
            if (!hash.equals(p.get("request_hash")) || !actor.id().equals(p.get("opened_by"))) throw conflict("IDEMPOTENCY_CONFLICT");
            return detail((UUID)p.get("id"));
        }

        var items = db.queryForList("""
            SELECT i.sale_id,s.document_number,s.customer_id,c.name customer_name,c.phone customer_phone,s.status sale_status,
                   i.tracking,i.quantity,i.warranty_until
            FROM sale_items i JOIN sales s ON s.id=i.sale_id LEFT JOIN customers c ON c.id=s.customer_id
            WHERE i.id=? FOR UPDATE OF s
            """, input.saleItemId());
        if (items.isEmpty()) throw missing();
        var item = items.getFirst();
        if (!Set.of("COMPLETED","PARTIALLY_RETURNED").contains(item.get("sale_status"))) throw conflict("SALE_NOT_SERVICEABLE");
        String tracking = (String)item.get("tracking");
        UUID saleId = (UUID)item.get("sale_id");
        UUID customerId = (UUID)item.get("customer_id");
        LocalDate coverage = localDate(item.get("warranty_until"));
        LocalDate today = db.queryForObject("SELECT CURRENT_DATE", LocalDate.class);
        if (input.type() == CaseType.WARRANTY && (coverage == null || coverage.isBefore(today))) throw conflict("WARRANTY_EXPIRED_OR_NOT_CONFIGURED");

        if (input.assignedTo() != null) requireActiveUser(input.assignedTo());
        if (contactName.isBlank()) contactName = text((String)item.get("customer_name"));
        if (contactPhone.isBlank()) contactPhone = phone((String)item.get("customer_phone"));
        if (customerId == null && contactName.isBlank() && contactPhone.isBlank()) throw invalid("CONTACT_REQUIRED");

        if ("SERIALIZED".equals(tracking)) {
            if (input.serialItemId() == null || input.quantity() != 1) throw invalid("SERIAL_REQUIRED");
            var serial = db.queryForList("""
                SELECT si.status FROM inventory_serial_items si
                JOIN sale_serial_items ss ON ss.serial_item_id=si.id AND ss.sale_item_id=?
                WHERE si.id=?
                  AND (SELECT sm.sale_item_id FROM stock_movements sm WHERE sm.serial_item_id=si.id AND sm.movement_type='SALE' ORDER BY sm.created_at DESC,sm.id DESC LIMIT 1)=?
                FOR UPDATE OF si
                """, input.saleItemId(), input.serialItemId(), input.saleItemId());
            if (serial.isEmpty() || !"SOLD".equals(serial.getFirst().get("status"))) throw conflict("SERIAL_NOT_CURRENTLY_SOLD_FROM_THIS_SALE");
            if (Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM warranty_cases WHERE serial_item_id=? AND status NOT IN ('CLOSED','REJECTED'))", Boolean.class, input.serialItemId()))) throw conflict("ACTIVE_WARRANTY_CASE_EXISTS");
        } else {
            if (input.serialItemId() != null) throw invalid("UNEXPECTED_SERIAL");
            int returned = Optional.ofNullable(db.queryForObject("SELECT coalesce(sum(quantity),0) FROM sale_return_lines WHERE sale_item_id=?", Integer.class, input.saleItemId())).orElse(0);
            int remaining = ((Number)item.get("quantity")).intValue() - returned;
            if (input.quantity() > remaining) throw conflict("SERVICE_QUANTITY_EXCEEDS_SOLD_REMAINING");
        }

        UUID id = UUID.randomUUID();
        long seq = db.queryForObject("SELECT nextval('warranty_case_number_seq')", Long.class);
        String number = "W" + String.format(Locale.ROOT,"%02d", Year.now().getValue()%100) + "-" + String.format(Locale.ROOT,"%06d", seq);
        db.update("""
            INSERT INTO warranty_cases(id,case_number,case_type,sale_id,sale_item_id,serial_item_id,customer_id,contact_name,contact_phone,quantity,coverage_until,status,issue,received_condition,assigned_to,idempotency_key,request_hash,opened_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,'OPEN',?,?,?,?,?,?)
            """, id,number,input.type().name(),saleId,input.saleItemId(),input.serialItemId(),customerId,contactName,contactPhone,input.quantity(),coverage,issue,condition,input.assignedTo(),key,hash,actor.id());
        db.update("INSERT INTO warranty_case_events(id,case_id,event_type,from_status,to_status,note,created_by) VALUES (?,?,'OPENED',NULL,'OPEN',?,?)", UUID.randomUUID(), id, issue, actor.id());
        audit.log(actor.id(),"WARRANTY_CASE_OPEN","WARRANTY_CASE",id.toString(),null,"number="+number+";sale="+item.get("document_number")+";type="+input.type(),null);
        return detail(id);
    }

    @Transactional
    public CaseDetail transition(UUID id, TransitionCase input, AuthenticatedUser actor) {
        validate(input);
        var rows = db.queryForList("SELECT status,version,diagnosis,resolution FROM warranty_cases WHERE id=? FOR UPDATE", id);
        if (rows.isEmpty()) throw missing();
        var old = rows.getFirst();
        long version = ((Number)old.get("version")).longValue();
        if (version != input.version()) throw conflict("STALE_VERSION");
        CaseStatus from = CaseStatus.valueOf((String)old.get("status"));
        CaseStatus to = input.status();
        if (from == CaseStatus.CLOSED || from == CaseStatus.REJECTED) throw conflict("WARRANTY_CASE_CLOSED");
        if (!allowed(from,to)) throw conflict("INVALID_WARRANTY_TRANSITION");
        if (input.assignedTo() != null) requireActiveUser(input.assignedTo());
        String diagnosis = input.diagnosis()==null ? (String)old.get("diagnosis") : text(input.diagnosis());
        String resolution = input.resolution()==null ? (String)old.get("resolution") : text(input.resolution());
        String note = text(input.note());
        if ((to==CaseStatus.CLOSED || to==CaseStatus.REJECTED) && resolution.isBlank()) throw invalid("RESOLUTION_REQUIRED");
        boolean terminal = to==CaseStatus.CLOSED || to==CaseStatus.REJECTED;
        int changed = db.update("UPDATE warranty_cases SET status=?,diagnosis=?,resolution=?,assigned_to=?,version=version+1,updated_at=now(),closed_at=CASE WHEN ? THEN now() ELSE NULL END WHERE id=? AND version=?", to.name(),diagnosis,resolution,input.assignedTo(),terminal,id,input.version());
        if (changed != 1) throw conflict("STALE_VERSION");
        db.update("INSERT INTO warranty_case_events(id,case_id,event_type,from_status,to_status,note,created_by) VALUES (?,?,?, ?,?,?,?)", UUID.randomUUID(),id,from==to?"NOTE":"TRANSITION",from.name(),to.name(),note,actor.id());
        audit.log(actor.id(),"WARRANTY_CASE_UPDATE","WARRANTY_CASE",id.toString(),from.name(),to.name()+";note="+note,null);
        return detail(id);
    }

    private boolean allowed(CaseStatus from, CaseStatus to) {
        if (from == to) return true;
        return switch (from) {
            case OPEN -> Set.of(CaseStatus.DIAGNOSING,CaseStatus.WAITING_PARTS,CaseStatus.READY,CaseStatus.CLOSED,CaseStatus.REJECTED).contains(to);
            case DIAGNOSING -> Set.of(CaseStatus.WAITING_PARTS,CaseStatus.READY,CaseStatus.CLOSED,CaseStatus.REJECTED).contains(to);
            case WAITING_PARTS -> Set.of(CaseStatus.DIAGNOSING,CaseStatus.READY,CaseStatus.CLOSED,CaseStatus.REJECTED).contains(to);
            case READY -> Set.of(CaseStatus.DIAGNOSING,CaseStatus.CLOSED,CaseStatus.REJECTED).contains(to);
            case CLOSED, REJECTED -> false;
        };
    }

    private CaseSummary mapSummary(java.sql.ResultSet r) throws java.sql.SQLException {
        return new CaseSummary(r.getObject(1,UUID.class),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getString(7),r.getString(8),r.getString(9),r.getString(10),r.getString(11),r.getObject(12,LocalDate.class),r.getTimestamp(13).toInstant(),r.getTimestamp(14).toInstant(),r.getLong(15));
    }

    private LocalDate localDate(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate date) return date;
        if (value instanceof java.sql.Date date) return date.toLocalDate();
        throw new IllegalStateException("Unsupported SQL date value: " + value.getClass().getName());
    }
    private void requireActiveUser(UUID id) {
        if (!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM app_users WHERE id=? AND active)",Boolean.class,id))) throw invalid("ASSIGNEE_NOT_ACTIVE");
    }
    private void validate(Object value) { if (value==null || !validator.validate(value).isEmpty()) throw invalid("INVALID_WARRANTY_INPUT"); }
    private String required(String value,String code) { String v=text(value); if(v.isBlank()) throw invalid(code); return v; }
    private String text(String value) { return value==null?"":value.strip(); }
    private String phone(String value) { String v=InventoryRules.normalizeDigits(text(value)).replaceAll("[\\s().-]",""); if(!v.isEmpty()&&!v.matches("\\+?[0-9]{5,20}")) throw invalid("INVALID_PHONE"); return v; }
    private void lock(String scope,UUID key) { if(key==null)throw invalid("IDEMPOTENCY_KEY_REQUIRED"); db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",(RowCallbackHandler)r->{},scope+":"+key); }
    private String fingerprint(String... fields) { try { MessageDigest md=MessageDigest.getInstance("SHA-256"); for(String f:fields){byte[] b=f.getBytes(StandardCharsets.UTF_8);md.update((b.length+":").getBytes(StandardCharsets.US_ASCII));md.update(b);} return HexFormat.of().formatHex(md.digest()); } catch(Exception e){throw new IllegalStateException(e);} }
    private ApiException invalid(String code) { return new ApiException(HttpStatus.BAD_REQUEST,code,"تحقق من بيانات حالة الضمان أو الصيانة."); }
    private ApiException conflict(String code) { return new ApiException(HttpStatus.CONFLICT,code,"تعذر تنفيذ العملية لأن حالة البيع أو الضمان تغيرت."); }
    private ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","السجل المطلوب غير موجود."); }
}
