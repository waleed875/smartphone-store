package com.smartphonestore.setup;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.common.ApiException;
import com.smartphonestore.settings.StoreSettingsService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.smartphonestore.settings.StoreSettingsDtos.UpdateStoreSettingsRequest;
import static com.smartphonestore.setup.InitialSetupDtos.*;

@Service
public class InitialSetupService {
    private final JdbcTemplate db;
    private final StoreSettingsService settingsService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;

    public InitialSetupService(JdbcTemplate db, StoreSettingsService settingsService,
                               PasswordEncoder passwordEncoder, AuditService audit) {
        this.db = db;
        this.settingsService = settingsService;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public SetupStatus status() {
        Timestamp completed = db.queryForObject(
                "SELECT initial_setup_completed_at FROM store_settings WHERE id=1",
                (rs, n) -> rs.getTimestamp(1));
        List<WarehouseOption> warehouses = db.query(
                "SELECT id,name FROM warehouses ORDER BY created_at,name,id",
                (rs, n) -> new WarehouseOption(rs.getObject(1, UUID.class), rs.getString(2)));
        return new SetupStatus(completed == null, completed == null ? null : completed.toInstant(),
                settingsService.get(), warehouses);
    }

    @Transactional
    public SetupStatus complete(CompleteSetupRequest request, AuthenticatedUser actor, String ipAddress) {
        Timestamp completed = db.queryForObject(
                "SELECT initial_setup_completed_at FROM store_settings WHERE id=1 FOR UPDATE",
                (rs, n) -> rs.getTimestamp(1));
        if (completed != null) {
            throw new ApiException(HttpStatus.CONFLICT, "SETUP_ALREADY_COMPLETED", "تم إعداد المتجر مسبقًا.");
        }

        String currency = request.currency().trim().toUpperCase(Locale.ROOT);
        try {
            Currency.getInstance(currency);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURRENCY", "رمز العملة غير صالح.");
        }
        if (request.receiptPaperWidth() != 58 && request.receiptPaperWidth() != 80) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RECEIPT_WIDTH", "عرض الإيصال يجب أن يكون 58 أو 80 ملم.");
        }

        UUID warehouseId = resolveWarehouse(request.defaultWarehouseId(), request.warehouseName(), actor, ipAddress);
        settingsService.update(new UpdateStoreSettingsRequest(
                request.storeName(), request.storePhone(), request.storeAddress(), currency,
                request.receiptFooter(), request.receiptPaperWidth(), request.autoPrintReceipt(),
                warehouseId, request.defaultWarrantyDays(), request.allowCreditSales(),
                request.backupRetentionDays()), actor.id(), ipAddress);

        String passwordHash = null;
        if (request.newOwnerPassword() != null && !request.newOwnerPassword().isBlank()) {
            passwordHash = passwordEncoder.encode(request.newOwnerPassword());
        }
        int changed = passwordHash == null
                ? db.update("UPDATE app_users SET display_name=?,updated_at=now() WHERE id=?",
                    request.ownerDisplayName().trim(), actor.id())
                : db.update("UPDATE app_users SET display_name=?,password_hash=?,updated_at=now() WHERE id=?",
                    request.ownerDisplayName().trim(), passwordHash, actor.id());
        if (changed != 1) {
            throw new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "حساب المالك غير موجود.");
        }

        db.update("UPDATE store_settings SET initial_setup_completed_at=now(),initial_setup_completed_by=? WHERE id=1", actor.id());
        audit.log(actor.id(), "INITIAL_SETUP_COMPLETE", "STORE_SETTINGS", "1", null,
                "warehouse=" + warehouseId + ";owner=" + actor.username(), ipAddress);
        return status();
    }

    private UUID resolveWarehouse(UUID requestedId, String requestedName, AuthenticatedUser actor, String ipAddress) {
        if (requestedId != null) {
            Boolean exists = db.queryForObject("SELECT EXISTS(SELECT 1 FROM warehouses WHERE id=?)", Boolean.class, requestedId);
            if (!Boolean.TRUE.equals(exists)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WAREHOUSE", "المخزن المحدد غير موجود.");
            }
            return requestedId;
        }

        String name = requestedName == null ? "" : requestedName.trim();
        if (!name.isEmpty()) {
            List<UUID> existing = db.queryForList(
                    "SELECT id FROM warehouses WHERE lower(btrim(name))=lower(btrim(?)) ORDER BY id LIMIT 1",
                    UUID.class, name);
            if (!existing.isEmpty()) return existing.getFirst();
            UUID id = UUID.randomUUID();
            db.update("INSERT INTO warehouses(id,name) VALUES (?,?)", id, name);
            audit.log(actor.id(), "WAREHOUSE_CREATE", "WAREHOUSE", id.toString(), null, name, ipAddress);
            return id;
        }

        List<UUID> first = db.queryForList("SELECT id FROM warehouses ORDER BY created_at,name,id LIMIT 1", UUID.class);
        if (!first.isEmpty()) return first.getFirst();
        throw new ApiException(HttpStatus.BAD_REQUEST, "WAREHOUSE_REQUIRED", "أدخل اسم المخزن الرئيسي لإكمال الإعداد.");
    }
}
