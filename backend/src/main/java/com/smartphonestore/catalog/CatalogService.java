package com.smartphonestore.catalog;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.common.DomainErrors;
import com.smartphonestore.inventory.InventoryRules;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.smartphonestore.catalog.CatalogDtos.*;

@Service
@Transactional(readOnly=true)
public class CatalogService {
    private final JdbcTemplate db;
    private final AuditService audit;
    public CatalogService(JdbcTemplate db, AuditService audit) { this.db=db; this.audit=audit; }
    // Only internal whitelist values may ever become SQL identifiers.
    private String table(String kind) {
        return switch(kind) { case "brands" -> "brands"; case "categories" -> "categories";
            case "warehouses" -> "warehouses"; default -> throw DomainErrors.notFound(); };
    }
    public List<Named> names(String kind) {
        return db.query("SELECT id,name FROM "+table(kind)+" ORDER BY name",(s,n)->new Named(s.getObject(1,UUID.class),s.getString(2)));
    }
    public Masters masters() { return new Masters(names("brands"),names("categories"),names("warehouses")); }
    @Transactional
    public Named createName(String kind, NameRequest request, AuthenticatedUser actor) {
        UUID id=UUID.randomUUID(); String name=request.name().strip();
        if(name.isBlank()) throw DomainErrors.invalid("INVALID_NAME");
        db.update("INSERT INTO "+table(kind)+"(id,name) VALUES (?,?)",id,name);
        audit.log(actor.id(),"CATALOG_CREATE",kind,id.toString(),null,name,null);
        return new Named(id,name);
    }
    public List<Product> products() {
        return db.query("SELECT id,name,brand_id,category_id,tracking FROM products ORDER BY name LIMIT 500",
          (s,n)->new Product(s.getObject(1,UUID.class),s.getString(2),s.getObject(3,UUID.class),s.getObject(4,UUID.class),s.getString(5)));
    }
    @Transactional
    public Product createProduct(ProductRequest req, AuthenticatedUser actor) {
        UUID id=UUID.randomUUID(); String name=req.name().strip();
        if(name.isBlank()) throw DomainErrors.invalid("INVALID_NAME");
        db.update("INSERT INTO products(id,name,brand_id,category_id,tracking) VALUES (?,?,?,?,?)",id,name,req.brandId(),req.categoryId(),req.tracking().name());
        audit.log(actor.id(),"PRODUCT_CREATE","PRODUCT",id.toString(),null,name,null);
        return new Product(id,name,req.brandId(),req.categoryId(),req.tracking().name());
    }
    @Transactional
    public Variant createVariant(UUID productId, VariantRequest req, AuthenticatedUser actor) {
        validatePrice(req.salePrice(),req.minimumPrice());
        UUID id=UUID.randomUUID(); String sku=req.sku().strip().toUpperCase(Locale.ROOT);
        if(sku.isBlank() || req.name().isBlank()) throw DomainErrors.invalid("INVALID_NAME");
        if(Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM products WHERE id=?)",Boolean.class,productId))) throw DomainErrors.notFound();
        db.update("INSERT INTO product_variants(id,product_id,name,sku,sale_price,minimum_price,reorder_level) VALUES (?,?,?,?,?,?,?)",
          id,productId,req.name().strip(),sku,req.salePrice(),req.minimumPrice(),req.reorderLevel());
        audit.log(actor.id(),"VARIANT_CREATE","VARIANT",id.toString(),null,sku,null);
        return variant(id);
    }
    @Transactional
    public Variant updateVariant(UUID id, VariantUpdate req, AuthenticatedUser actor) {
        validatePrice(req.salePrice(),req.minimumPrice()); Variant old=variant(id);
        int changed=db.update("UPDATE product_variants SET name=?,sale_price=?,minimum_price=?,reorder_level=?,active=?,version=version+1 WHERE id=? AND version=?",
          req.name().strip(),req.salePrice(),req.minimumPrice(),req.reorderLevel(),req.active(),id,req.version());
        if(changed!=1) throw DomainErrors.conflict("STALE_VERSION");
        audit.log(actor.id(),"VARIANT_UPDATE","VARIANT",id.toString(),old.toString(),req.toString(),null);
        return variant(id);
    }
    @Transactional
    public Variant addBarcode(UUID id, BarcodeRequest request, AuthenticatedUser actor) {
        variant(id); String value=InventoryRules.barcode(request.value());
        db.update("INSERT INTO product_barcodes(id,variant_id,value) VALUES (?,?,?)",UUID.randomUUID(),id,value);
        audit.log(actor.id(),"BARCODE_ADD","VARIANT",id.toString(),null,value,null);
        return variant(id);
    }
    private void validatePrice(java.math.BigDecimal price, java.math.BigDecimal minimum) {
        if(price==null || minimum==null || price.signum()<0 || minimum.signum()<0 || minimum.compareTo(price)>0)
            throw DomainErrors.invalid("INVALID_PRICE");
    }
    private static final String SELECT="""
        SELECT v.*,p.name AS product_name,p.tracking,b.name AS brand,c.name AS category,
               coalesce((SELECT sum(sb.quantity) FROM stock_balances sb WHERE sb.variant_id=v.id),0) AS quantity
        FROM product_variants v JOIN products p ON p.id=v.product_id
        LEFT JOIN brands b ON b.id=p.brand_id LEFT JOIN categories c ON c.id=p.category_id
        """;
    private Variant map(java.sql.ResultSet s) throws java.sql.SQLException {
        UUID id=s.getObject("id",UUID.class);
        List<String> codes=db.queryForList("SELECT value FROM product_barcodes WHERE variant_id=? ORDER BY value",String.class,id);
        return new Variant(id,s.getObject("product_id",UUID.class),s.getString("product_name"),s.getString("name"),s.getString("sku"),
          s.getString("tracking"),s.getString("brand"),s.getString("category"),s.getBigDecimal("sale_price").toPlainString(),
          s.getBigDecimal("minimum_price").toPlainString(),s.getInt("reorder_level"),s.getBoolean("active"),s.getLong("version"),s.getLong("quantity"),codes);
    }
    public Variant variant(UUID id) {
        return db.query(SELECT+" WHERE v.id=?",(s,n)->map(s),id).stream().findFirst().orElseThrow(DomainErrors::notFound);
    }
    public Page<Variant> variants(String q,int page,int size) {
        if(page<0 || page>100000 || size<1 || size>100 || q.length()>160) throw DomainErrors.invalid("INVALID_PAGE");
        String filter=" WHERE (position(lower(?) in lower(p.name||' '||v.name||' '||v.sku))>0 OR EXISTS(SELECT 1 FROM product_barcodes bc WHERE bc.variant_id=v.id AND bc.value=?))";
        String term=InventoryRules.normalizeDigits(q);
        Long count=db.queryForObject("SELECT count(*) FROM product_variants v JOIN products p ON p.id=v.product_id"+filter,Long.class,term,term);
        List<Variant> rows=db.query(SELECT+filter+" ORDER BY p.name,v.name,v.id LIMIT ? OFFSET ?",(s,n)->map(s),term,term,size,page*size);
        return new Page<>(rows,count==null?0:count,page,size);
    }
    public Variant lookup(String input) {
        String value=InventoryRules.barcode(input);
        // A box may encode a product barcode, SKU, IMEI, or serial. Do not guess if ambiguous.
        List<UUID> ids=db.queryForList("""
          SELECT id FROM product_variants WHERE sku=upper(?)
          UNION SELECT variant_id FROM product_barcodes WHERE value=?
          UNION SELECT s.variant_id FROM inventory_serial_items s JOIN serial_identifiers i ON i.serial_item_id=s.id
                WHERE (i.kind='IMEI' AND i.value=?) OR (i.kind='SERIAL' AND i.value=upper(?))
          """,UUID.class,value,value,value,value);
        if(ids.isEmpty()) throw DomainErrors.notFound();
        if(ids.size()>1) throw DomainErrors.conflict("AMBIGUOUS_CODE");
        return variant(ids.getFirst());
    }
}
