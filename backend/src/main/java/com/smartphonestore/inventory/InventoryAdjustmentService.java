package com.smartphonestore.inventory;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.common.DomainErrors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.smartphonestore.inventory.InventoryDtos.*;

@Service
public class InventoryAdjustmentService {
    private static final Set<String> ALLOWED_REASONS = Set.of(
            "تصحيح جرد",
            "بضاعة موجودة غير مسجلة سابقًا",
            "تسوية مخزون",
            "تعويض نقص سابق",
            "إضافة إدارية معتمدة"
    );

    private final JdbcTemplate db;
    private final AuditService audit;

    public InventoryAdjustmentService(JdbcTemplate db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @Transactional
    public AdjustmentResult add(UUID key, AdjustmentInRequest req, AuthenticatedUser actor) {
        String requestHash = hash(req.toString());
        db.query("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {}, key.toString());

        List<Map<String,Object>> existing = db.queryForList(
                "SELECT id,request_hash,created_by FROM inventory_adjustments WHERE idempotency_key=?", key);
        if (!existing.isEmpty()) {
            var row = existing.getFirst();
            if (!requestHash.equals(row.get("request_hash")) || !actor.id().equals(row.get("created_by"))) {
                throw DomainErrors.conflict("IDEMPOTENCY_CONFLICT");
            }
            return result((UUID) row.get("id"));
        }

        List<Map<String,Object>> variants = db.queryForList("""
                SELECT v.active,p.tracking
                FROM product_variants v
                JOIN products p ON p.id=v.product_id
                WHERE v.id=?
                FOR UPDATE OF v
                """, req.variantId());
        if (variants.isEmpty()) throw DomainErrors.notFound();
        if (!Boolean.TRUE.equals(variants.getFirst().get("active"))) throw DomainErrors.conflict("INACTIVE_PRODUCT");
        if (!"QUANTITY".equals(variants.getFirst().get("tracking"))) throw DomainErrors.conflict("QUANTITY_ONLY_ADJUSTMENT");

        String reason = req.note().strip();
        if (!ALLOWED_REASONS.contains(reason)) throw DomainErrors.invalid("INVALID_INVENTORY_ADJUSTMENT_REASON");

        Boolean warehouseExists = db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM warehouses WHERE id=?)", Boolean.class, req.warehouseId());
        if (!Boolean.TRUE.equals(warehouseExists)) throw DomainErrors.notFound();

        BigDecimal unitCost = req.unitCost().setScale(8, RoundingMode.HALF_UP);
        BigDecimal addedTotal = unitCost.multiply(BigDecimal.valueOf(req.quantity())).setScale(4, RoundingMode.HALF_UP);

        List<Map<String,Object>> balanceRows = db.queryForList(
                "SELECT quantity,total_cost FROM stock_balances WHERE variant_id=? AND warehouse_id=? FOR UPDATE",
                req.variantId(), req.warehouseId());
        int newQuantity;
        BigDecimal newTotal;
        BigDecimal newAverage;
        if (balanceRows.isEmpty()) {
            newQuantity = req.quantity();
            newTotal = addedTotal;
            newAverage = newTotal.divide(BigDecimal.valueOf(newQuantity), 8, RoundingMode.HALF_UP);
            db.update("INSERT INTO stock_balances(variant_id,warehouse_id,quantity,average_cost,total_cost) VALUES (?,?,?,?,?)",
                    req.variantId(), req.warehouseId(), newQuantity, newAverage, newTotal);
        } else {
            var balance = balanceRows.getFirst();
            int currentQuantity = ((Number) balance.get("quantity")).intValue();
            BigDecimal currentTotal = (BigDecimal) balance.get("total_cost");
            newQuantity = currentQuantity + req.quantity();
            newTotal = currentTotal.add(addedTotal).setScale(4, RoundingMode.HALF_UP);
            newAverage = newTotal.divide(BigDecimal.valueOf(newQuantity), 8, RoundingMode.HALF_UP);
            db.update("UPDATE stock_balances SET quantity=?,average_cost=?,total_cost=?,version=version+1 WHERE variant_id=? AND warehouse_id=?",
                    newQuantity, newAverage, newTotal, req.variantId(), req.warehouseId());
        }

        UUID adjustmentId = UUID.randomUUID();
        UUID journalId = UUID.randomUUID();
        db.update("""
                INSERT INTO inventory_adjustments(id,idempotency_key,request_hash,variant_id,warehouse_id,quantity,unit_cost,total_cost,note,created_by)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """, adjustmentId, key, requestHash, req.variantId(), req.warehouseId(), req.quantity(), unitCost,
                addedTotal, reason, actor.id());

        db.update("""
                INSERT INTO stock_movements(id,variant_id,warehouse_id,movement_type,quantity_delta,unit_cost,created_by)
                VALUES (?,?,?,'ADJUSTMENT_IN',?,?,?)
                """, UUID.randomUUID(), req.variantId(), req.warehouseId(), req.quantity(), unitCost, actor.id());

        db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'INVENTORY_ADJUSTMENT',?,?)",
                journalId, adjustmentId, actor.id());
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1200',?,0)",
                UUID.randomUUID(), journalId, addedTotal);
        db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'4195',0,?)",
                UUID.randomUUID(), journalId, addedTotal);

        audit.log(actor.id(), "INVENTORY_ADJUSTMENT_IN", "INVENTORY_ADJUSTMENT", adjustmentId.toString(), null,
                "variant=" + req.variantId() + ";warehouse=" + req.warehouseId() + ";quantity=" + req.quantity() +
                        ";unitCost=" + unitCost + ";reason=" + reason + ";newQuantity=" + newQuantity,
                null);
        return new AdjustmentResult(adjustmentId, journalId, req.quantity(), addedTotal.toPlainString(), newAverage.toPlainString());
    }

    private AdjustmentResult result(UUID id) {
        return db.queryForObject("""
                SELECT a.id,j.id,a.quantity,a.total_cost,sb.average_cost
                FROM inventory_adjustments a
                JOIN journal_entries j ON j.source_id=a.id AND j.source_type='INVENTORY_ADJUSTMENT'
                JOIN stock_balances sb ON sb.variant_id=a.variant_id AND sb.warehouse_id=a.warehouse_id
                WHERE a.id=?
                """, (rs,n) -> new AdjustmentResult(
                rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3),
                rs.getBigDecimal(4).toPlainString(), rs.getBigDecimal(5).toPlainString()), id);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}