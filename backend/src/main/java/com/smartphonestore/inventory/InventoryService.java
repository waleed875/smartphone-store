package com.smartphonestore.inventory;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.catalog.CatalogDtos.Page;
import com.smartphonestore.common.DomainErrors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.smartphonestore.inventory.InventoryDtos.*;

@Service
@Transactional(readOnly=true)
public class InventoryService {
    private final JdbcTemplate db; private final AuditService audit;
    public InventoryService(JdbcTemplate db,AuditService audit) {this.db=db;this.audit=audit;}
    /** Physical inspection changes sale eligibility, not stock or financial postings. */
    @Transactional
    public void releaseAfterInspection(UUID serialId, SerialInspectionRequest request, AuthenticatedUser actor) {
        if(request==null || !Boolean.TRUE.equals(request.inspectionPassed()))
            throw DomainErrors.invalid("INSPECTION_CONFIRMATION_REQUIRED");
        String note=request.note()==null?"":request.note().strip();
        if(note.length()<10 || note.length()>500)
            throw DomainErrors.invalid("INSPECTION_NOTE_REQUIRED");
        var rows=db.queryForList("SELECT status FROM inventory_serial_items WHERE id=? FOR UPDATE",serialId);
        if(rows.isEmpty())throw DomainErrors.notFound();
        if(!"RETURNED_PENDING_INSPECTION".equals(rows.getFirst().get("status")))
            throw DomainErrors.conflict("SERIAL_NOT_PENDING_INSPECTION");
        db.update("UPDATE inventory_serial_items SET status='AVAILABLE',version=version+1 WHERE id=?",serialId);
        audit.log(actor.id(),"SERIAL_INSPECTION_RELEASE","INVENTORY_SERIAL_ITEM",serialId.toString(),
            "RETURNED_PENDING_INSPECTION","AVAILABLE;inspectionNote="+note,null);
    }
    private record Device(String imei1,String imei2,String serial,BigDecimal cost) {}
    private List<Device> devices(OpeningRequest req) {
        List<Device> result=new ArrayList<>(); Set<String> seen=new HashSet<>();
        for(SerialInput input:req.serials()) {
            String one=InventoryRules.imei(input.imei1()),two=InventoryRules.imei(input.imei2()),sn=InventoryRules.serial(input.serialNumber());
            if(one==null && two==null && sn==null) throw DomainErrors.invalid("IDENTIFIER_REQUIRED");
            for(String value:Arrays.asList(one,two))
                if(value!=null && !seen.add("IMEI:"+value)) throw DomainErrors.conflict("DUPLICATE_IMEI");
            if(sn!=null && !seen.add("SERIAL:"+sn)) throw DomainErrors.conflict("DUPLICATE_SERIAL");
            result.add(new Device(one,two,sn,InventoryRules.positiveCost(input.cost())));
        }
        return result;
    }
    @Transactional
    public OpeningResult open(UUID key,OpeningRequest req,AuthenticatedUser actor) {
        if(req.quantity()<1 || req.quantity()>1000000 || req.serials()==null || req.serials().size()>500 || req.note()==null || req.note().isBlank())
            throw DomainErrors.invalid("INVALID_OPENING");
        String hash=hash(req.toString());
        // Serialize requests sharing a key. The row lock below serializes the stock aggregate.
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",(org.springframework.jdbc.core.RowCallbackHandler) rs -> {},key.toString());
        List<Map<String,Object>> existing=db.queryForList("SELECT id,request_hash,created_by FROM opening_batches WHERE idempotency_key=?",key);
        if(!existing.isEmpty()) {
            var row=existing.getFirst();
            if(!hash.equals(row.get("request_hash")) || !actor.id().equals(row.get("created_by"))) throw DomainErrors.conflict("IDEMPOTENCY_CONFLICT");
            return opening((UUID)row.get("id"));
        }
        List<Map<String,Object>> variants=db.queryForList("SELECT v.active,p.tracking FROM product_variants v JOIN products p ON p.id=v.product_id WHERE v.id=? FOR UPDATE OF v",req.variantId());
        if(variants.isEmpty()) throw DomainErrors.notFound();
        if(!Boolean.TRUE.equals(variants.getFirst().get("active"))) throw DomainErrors.conflict("INACTIVE_PRODUCT");
        if(Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM warehouses WHERE id=?)",Boolean.class,req.warehouseId()))) throw DomainErrors.notFound();
        if(Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM stock_movements WHERE variant_id=? AND warehouse_id=?)",Boolean.class,req.variantId(),req.warehouseId())))
            throw DomainErrors.conflict("OPENING_ALREADY_EXISTS");
        boolean serialized="SERIALIZED".equals(variants.getFirst().get("tracking"));
        List<Device> units;
        BigDecimal total;
        if(serialized) {
            if(req.serials().size()!=req.quantity() || req.unitCost()!=null) throw DomainErrors.invalid("SERIAL_COUNT_MISMATCH");
            units=devices(req); total=units.stream().map(Device::cost).reduce(BigDecimal.ZERO,BigDecimal::add);
        } else {
            if(!req.serials().isEmpty()) throw DomainErrors.invalid("UNEXPECTED_SERIALS");
            units=List.of(); total=InventoryRules.positiveCost(req.unitCost()).multiply(BigDecimal.valueOf(req.quantity()));
        }
        total=InventoryRules.positiveCost(total); BigDecimal average=InventoryRules.average(total,req.quantity());
        UUID batch=UUID.randomUUID(),journal=UUID.randomUUID();
        db.update("INSERT INTO opening_batches(id,idempotency_key,request_hash,variant_id,warehouse_id,quantity,total_cost,note,created_by) VALUES (?,?,?,?,?,?,?,?,?)",
          batch,key,hash,req.variantId(),req.warehouseId(),req.quantity(),total,req.note().strip(),actor.id());
        // V4 introduced exact aggregate stock value. New opening balances must populate it too;
        // otherwise serialized sales would see zero inventory value and quantity sales would post zero COGS.
        db.update("INSERT INTO stock_balances(variant_id,warehouse_id,quantity,average_cost,total_cost) VALUES (?,?,?,?,?)",
          req.variantId(),req.warehouseId(),req.quantity(),average,total);
        if(serialized) for(Device unit:units) {
            UUID id=UUID.randomUUID();
            db.update("INSERT INTO inventory_serial_items(id,variant_id,warehouse_id,actual_cost,status) VALUES (?,?,?,?,'AVAILABLE')",id,req.variantId(),req.warehouseId(),unit.cost());
            identifier(id,"IMEI",1,unit.imei1()); identifier(id,"IMEI",2,unit.imei2()); identifier(id,"SERIAL",1,unit.serial());
            movement(req,actor,batch,id,1,unit.cost());
        } else movement(req,actor,batch,null,req.quantity(),average);
        db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'OPENING_STOCK',?,?)",journal,batch,actor.id());
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1200',?,0)",UUID.randomUUID(),journal,total);
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'3000',0,?)",UUID.randomUUID(),journal,total);
        audit.log(actor.id(),"OPENING_STOCK","OPENING_BATCH",batch.toString(),null,"quantity="+req.quantity()+";totalCost="+total,null);
        return new OpeningResult(batch,journal,req.quantity(),total.toPlainString());
    }
    private void identifier(UUID id,String kind,int slot,String value) {
        if(value!=null) db.update("INSERT INTO serial_identifiers(id,serial_item_id,kind,slot,value) VALUES (?,?,?,?,?)",UUID.randomUUID(),id,kind,slot,value);
    }
    private void movement(OpeningRequest req,AuthenticatedUser actor,UUID batch,UUID item,int quantity,BigDecimal cost) {
        db.update("INSERT INTO stock_movements(id,variant_id,warehouse_id,serial_item_id,opening_batch_id,movement_type,quantity_delta,unit_cost,created_by) VALUES (?,?,?,?,?,'OPENING',?,?,?)",
          UUID.randomUUID(),req.variantId(),req.warehouseId(),item,batch,quantity,cost,actor.id());
    }
    private OpeningResult opening(UUID id) {
        return db.queryForObject("SELECT b.id,j.id AS journal_id,b.quantity,b.total_cost FROM opening_batches b JOIN journal_entries j ON j.source_id=b.id WHERE b.id=?",
          (s,n)->new OpeningResult(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getInt(3),s.getBigDecimal(4).toPlainString()),id);
    }
    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(java.security.NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
    private void page(int page,int size,String q) {
        if(page<0 || page>100000 || size<1 || size>100 || q.length()>160) throw DomainErrors.invalid("INVALID_PAGE");
    }
    public Page<Balance> balances(String q,int page,int size,boolean cost) {
        page(page,size,q);String term=InventoryRules.normalizeDigits(q);
        String from=" FROM stock_balances sb JOIN product_variants v ON v.id=sb.variant_id JOIN products p ON p.id=v.product_id JOIN warehouses w ON w.id=sb.warehouse_id WHERE position(lower(?) in lower(p.name||' '||v.name||' '||v.sku))>0";
        Long n=db.queryForObject("SELECT count(*)"+from,Long.class,term);
        List<Balance> rows=db.query("SELECT sb.variant_id,sb.warehouse_id,p.name AS product_name,v.name AS variant_name,v.sku,p.tracking,w.name AS warehouse_name,sb.quantity,v.reorder_level,"+(cost?"sb.average_cost":"NULL::numeric")+" AS average_cost, "+
            "CASE WHEN p.tracking='SERIALIZED' THEN (SELECT count(*) FROM inventory_serial_items si WHERE si.variant_id=sb.variant_id AND si.warehouse_id=sb.warehouse_id AND si.status='AVAILABLE') ELSE sb.quantity END AS sellable_quantity, "+
            "CASE WHEN p.tracking='SERIALIZED' THEN (SELECT count(*) FROM inventory_serial_items si WHERE si.variant_id=sb.variant_id AND si.warehouse_id=sb.warehouse_id AND si.status='RETURNED_PENDING_INSPECTION') ELSE 0 END AS pending_quantity"+from+" ORDER BY p.name,v.name,w.name,sb.variant_id,sb.warehouse_id LIMIT ? OFFSET ?",
          (s,i)->new Balance(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getString(3),s.getString(4),s.getString(5),s.getString(6),s.getString(7),s.getInt(8),s.getInt(9),s.getBigDecimal(10)==null?null:s.getBigDecimal(10).toPlainString(),Math.toIntExact(s.getLong(11)),Math.toIntExact(s.getLong(12))),term,size,page*size);
        return new Page<>(rows,n==null?0:n,page,size);
    }
    public Page<SerialItem> serials(String q,int page,int size,boolean cost) {
        page(page,size,q);String term=InventoryRules.normalizeDigits(q);
        String from="""
          FROM inventory_serial_items s JOIN product_variants v ON v.id=s.variant_id JOIN products p ON p.id=v.product_id JOIN warehouses w ON w.id=s.warehouse_id
          LEFT JOIN serial_identifiers i1 ON i1.serial_item_id=s.id AND i1.kind='IMEI' AND i1.slot=1
          LEFT JOIN serial_identifiers i2 ON i2.serial_item_id=s.id AND i2.kind='IMEI' AND i2.slot=2
          LEFT JOIN serial_identifiers sn ON sn.serial_item_id=s.id AND sn.kind='SERIAL'
          WHERE position(lower(?) in lower(p.name||' '||v.name||' '||v.sku||' '||coalesce(i1.value,'')||' '||coalesce(i2.value,'')||' '||coalesce(sn.value,'')))>0
          """;
        Long n=db.queryForObject("SELECT count(*) "+from,Long.class,term);
        List<SerialItem> rows=db.query("SELECT s.id,s.variant_id,p.name,v.name,w.name,s.status,i1.value,i2.value,sn.value,"+(cost?"s.actual_cost":"NULL::numeric")+",s.received_at "+from+" ORDER BY s.received_at DESC,s.id LIMIT ? OFFSET ?",
          (s,i)->new SerialItem(s.getObject(1,UUID.class),s.getObject(2,UUID.class),s.getString(3),s.getString(4),s.getString(5),s.getString(6),s.getString(7),s.getString(8),s.getString(9),s.getBigDecimal(10)==null?null:s.getBigDecimal(10).toPlainString(),s.getTimestamp(11).toInstant().toString()),term,size,page*size);
        return new Page<>(rows,n==null?0:n,page,size);
    }
    public Page<Movement> movements(int page,int size,boolean cost) {
        page(page,size,"");Long n=db.queryForObject("SELECT count(*) FROM stock_movements",Long.class);
        List<Movement> rows=db.query("SELECT m.id,p.name,v.name,w.name,m.movement_type,m.quantity_delta,"+(cost?"m.unit_cost":"NULL::numeric")+",m.serial_item_id,m.opening_batch_id,m.created_at FROM stock_movements m JOIN product_variants v ON v.id=m.variant_id JOIN products p ON p.id=v.product_id JOIN warehouses w ON w.id=m.warehouse_id ORDER BY m.created_at DESC,m.id LIMIT ? OFFSET ?",
          (s,i)->new Movement(s.getObject(1,UUID.class),s.getString(2),s.getString(3),s.getString(4),s.getString(5),s.getInt(6),s.getBigDecimal(7)==null?null:s.getBigDecimal(7).toPlainString(),s.getObject(8,UUID.class),s.getObject(9,UUID.class),s.getTimestamp(10).toInstant().toString()),size,page*size);
        return new Page<>(rows,n==null?0:n,page,size);
    }
    public Summary summary(boolean cost) {
        long products=db.queryForObject("SELECT count(*) FROM products",Long.class);
        long variants=db.queryForObject("SELECT count(*) FROM product_variants",Long.class);
        long pieces=db.queryForObject("""
            SELECT coalesce(sum(CASE WHEN p.tracking='SERIALIZED'
                THEN (SELECT count(*) FROM inventory_serial_items si
                      WHERE si.variant_id=sb.variant_id AND si.warehouse_id=sb.warehouse_id AND si.status='AVAILABLE')
                ELSE sb.quantity END),0)
            FROM stock_balances sb JOIN product_variants v ON v.id=sb.variant_id
            JOIN products p ON p.id=v.product_id
            """,Long.class);
        long serials=db.queryForObject("SELECT count(*) FROM inventory_serial_items WHERE status='AVAILABLE'",Long.class);
        long low=db.queryForObject("SELECT count(*) FROM product_variants v WHERE v.active AND coalesce((SELECT sum(quantity) FROM stock_balances WHERE variant_id=v.id),0)<=v.reorder_level",Long.class);
        // Exact inventory valuation includes serialized actual costs through stock_balances.total_cost;
        String value=cost?db.queryForObject("SELECT coalesce(sum(total_cost),0) FROM stock_balances",BigDecimal.class).toPlainString():null;
        return new Summary(products,variants,pieces,serials,low,value);
    }
}
