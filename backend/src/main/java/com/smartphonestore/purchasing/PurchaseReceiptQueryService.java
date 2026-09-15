package com.smartphonestore.purchasing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.smartphonestore.purchasing.PurchaseReceiptDtos.*;
import static com.smartphonestore.purchasing.PurchasingSupport.*;

@Service
@Transactional(readOnly=true)
public class PurchaseReceiptQueryService {
    private final JdbcTemplate db;
    public PurchaseReceiptQueryService(JdbcTemplate db){this.db=db;}

    public ReceiptDetail byDraft(UUID draftId){
        var rows=db.queryForList("""
            SELECT r.id,r.receipt_number,r.draft_id,r.supplier_id,s.name supplier_name,
                   r.warehouse_id,w.name warehouse_name,r.total,r.currency
            FROM purchase_receipts r JOIN suppliers s ON s.id=r.supplier_id JOIN warehouses w ON w.id=r.warehouse_id
            WHERE r.draft_id=?
            """,draftId);
        if(rows.isEmpty()) throw missing(); var h=rows.getFirst(); UUID receipt=(UUID)h.get("id");
        var lines=db.query("""
            SELECT l.id,l.variant_id,p.name||' / '||v.name description,p.tracking,l.quantity,l.net_total,
                   coalesce((SELECT sum(x.quantity) FROM purchase_return_lines x WHERE x.receipt_line_id=l.id),0) returned_quantity
            FROM purchase_receipt_lines l JOIN product_variants v ON v.id=l.variant_id JOIN products p ON p.id=v.product_id
            WHERE l.receipt_id=? ORDER BY l.id
            """,(s,n)->{
                UUID line=s.getObject("id",UUID.class); String tracking=s.getString("tracking");
                List<ReceiptSerial> serials=tracking.equals("SERIALIZED")?db.query("""
                    SELECT i.id,
                      max(CASE WHEN x.kind='IMEI' AND x.slot=1 THEN x.value END) imei1,
                      max(CASE WHEN x.kind='IMEI' AND x.slot=2 THEN x.value END) imei2,
                      max(CASE WHEN x.kind='SERIAL' THEN x.value END) serial_number,i.status
                    FROM inventory_serial_items i LEFT JOIN serial_identifiers x ON x.serial_item_id=i.id
                    WHERE i.purchase_receipt_line_id=? GROUP BY i.id,i.status ORDER BY i.received_at,i.id
                    """,(r,m)->new ReceiptSerial(r.getObject("id",UUID.class),r.getString("imei1"),r.getString("imei2"),r.getString("serial_number"),r.getString("status")),line):List.of();
                return new ReceiptLineView(line,s.getObject("variant_id",UUID.class),s.getString("description"),tracking,s.getInt("quantity"),s.getInt("returned_quantity"),s.getBigDecimal("net_total").toPlainString(),serials);
            },receipt);
        return new ReceiptDetail(receipt,(String)h.get("receipt_number"),(UUID)h.get("draft_id"),(UUID)h.get("supplier_id"),(String)h.get("supplier_name"),(UUID)h.get("warehouse_id"),(String)h.get("warehouse_name"),h.get("total").toString(),(String)h.get("currency"),lines);
    }
}
