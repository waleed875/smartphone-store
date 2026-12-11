package com.smartphonestore.settings;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Currency;
import java.util.Locale;
import java.util.UUID;

import static com.smartphonestore.settings.StoreSettingsDtos.*;

@Service
public class StoreSettingsService {
    private final JdbcTemplate db;
    private final AuditService audit;
    public StoreSettingsService(JdbcTemplate db, AuditService audit){this.db=db;this.audit=audit;}

    @Transactional(readOnly=true)
    public StoreSettings get(){
        return db.queryForObject("""
            SELECT s.store_name,s.store_phone,s.store_address,s.currency,s.receipt_footer,s.receipt_paper_width,
                   s.auto_print_receipt,s.default_warehouse_id,w.name,s.default_warranty_days,s.allow_credit_sales,
                   s.backup_retention_days,s.updated_at
            FROM store_settings s LEFT JOIN warehouses w ON w.id=s.default_warehouse_id WHERE s.id=1
            """,(rs,n)->new StoreSettings(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getInt(6),rs.getBoolean(7),rs.getObject(8,UUID.class),rs.getString(9),rs.getInt(10),rs.getBoolean(11),rs.getInt(12),rs.getTimestamp(13).toInstant()));
    }

    @Transactional
    public StoreSettings update(UpdateStoreSettingsRequest r, UUID actor, String ip){
        String currency=r.currency().trim().toUpperCase(Locale.ROOT);
        try{Currency.getInstance(currency);}catch(Exception e){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_CURRENCY","رمز العملة غير صالح.");}
        if(r.receiptPaperWidth()!=58&&r.receiptPaperWidth()!=80)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_RECEIPT_WIDTH","عرض الإيصال يجب أن يكون 58 أو 80 ملم.");
        if(r.defaultWarehouseId()!=null){Boolean ok=db.queryForObject("SELECT EXISTS(SELECT 1 FROM warehouses WHERE id=?)",Boolean.class,r.defaultWarehouseId());if(!Boolean.TRUE.equals(ok))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_WAREHOUSE","المخزن الافتراضي غير موجود.");}
        // Base currency is also the unit of inventory valuation and sales COGS.
        // Never relabel posted amounts by changing the currency after trading begins.
        db.queryForObject("SELECT id FROM store_settings WHERE id=1 FOR UPDATE",Integer.class);
        StoreSettings old=get();
        if(!old.currency().equals(currency)&&Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM journal_entries)",Boolean.class)))
            throw new ApiException(HttpStatus.CONFLICT,"STORE_CURRENCY_LOCKED",
                    "لا يمكن تغيير عملة المتجر بعد تسجيل حركات مالية. استخدم متجرًا جديدًا أو نظام تحويل عملات معتمدًا.");
        db.update("""
            UPDATE store_settings SET store_name=?,store_phone=?,store_address=?,currency=?,receipt_footer=?,receipt_paper_width=?,
              auto_print_receipt=?,default_warehouse_id=?,default_warranty_days=?,allow_credit_sales=?,backup_retention_days=?,updated_by=?,updated_at=now()
            WHERE id=1
            """,r.storeName().trim(),text(r.storePhone()),text(r.storeAddress()),currency,r.receiptFooter().trim(),r.receiptPaperWidth(),r.autoPrintReceipt(),r.defaultWarehouseId(),r.defaultWarrantyDays(),r.allowCreditSales(),r.backupRetentionDays(),actor);
        StoreSettings saved=get();
        audit.log(actor,"SETTINGS_UPDATE","STORE_SETTINGS","1",old.toString(),saved.toString(),ip);
        return saved;
    }

    @Transactional(readOnly=true)
    public boolean allowCreditSales(){return Boolean.TRUE.equals(db.queryForObject("SELECT allow_credit_sales FROM store_settings WHERE id=1",Boolean.class));}
    private String text(String v){return v==null||v.trim().isEmpty()?null:v.trim();}
}
