package com.smartphonestore.config;

import com.smartphonestore.user.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Component
public class FoundationDataInitializer implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(FoundationDataInitializer.class);

    private final PermissionRepository permissionRepository;
    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.bootstrap.admin-username:admin}")
    private String adminUsername;

    @Value("${app.bootstrap.admin-password:}")
    private String adminPassword;

    @Value("${app.bootstrap.admin-display-name:مدير النظام}")
    private String adminDisplayName;

    public FoundationDataInitializer(PermissionRepository permissionRepository,
                                     RoleRepository roleRepository,
                                     UserRepository userRepository,
                                     PasswordEncoder passwordEncoder) {
        this.permissionRepository = permissionRepository;
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Map<String, Permission> permissions = seedPermissions();
        Map<String, Role> roles = seedRoles(permissions);
        seedInitialAdmin(roles.get("OWNER"));
    }

    private Map<String, Permission> seedPermissions() {
        Map<String, String> definitions = new LinkedHashMap<>();
        definitions.put("DASHBOARD_VIEW", "عرض لوحة التحكم");
        definitions.put("USER_MANAGE", "إدارة المستخدمين");
        definitions.put("ROLE_VIEW", "عرض الأدوار والصلاحيات");
        definitions.put("PRODUCT_VIEW", "عرض المنتجات");
        definitions.put("PRODUCT_CREATE", "إضافة المنتجات");
        definitions.put("PRODUCT_EDIT", "تعديل المنتجات");
        definitions.put("PRODUCT_VIEW_COST", "عرض تكلفة المنتجات");
        definitions.put("SALE_VIEW", "عرض المبيعات");
        definitions.put("SALE_CREATE", "إنشاء المبيعات");
        definitions.put("SALE_RETURN", "إرجاع المبيعات");
        definitions.put("PURCHASE_VIEW", "عرض المشتريات");
        definitions.put("PURCHASE_CREATE", "إنشاء المشتريات");
        definitions.put("PURCHASE_APPROVE", "اعتماد المشتريات");
        definitions.put("INVENTORY_OPENING", "اعتماد المخزون الافتتاحي");
        definitions.put("INVENTORY_VIEW", "عرض المخزون");
        definitions.put("INVENTORY_ADJUST", "تعديل المخزون");
        definitions.put("CUSTOMER_VIEW", "عرض العملاء");
        definitions.put("CUSTOMER_MANAGE", "إدارة العملاء");
        definitions.put("SUPPLIER_VIEW", "عرض الموردين");
        definitions.put("SUPPLIER_MANAGE", "إدارة الموردين");
        definitions.put("EXPENSE_CREATE", "تسجيل المصروفات");
        definitions.put("CASH_SESSION", "فتح وإغلاق وردية الصندوق");
        definitions.put("CASH_MANAGE", "إدارة الصندوق");
        definitions.put("ACCOUNTING_VIEW", "عرض المحاسبة");
        definitions.put("REPORT_VIEW", "عرض التقارير");
        definitions.put("REPORT_PROFIT_VIEW", "عرض تقارير الأرباح");
        definitions.put("BACKUP_CREATE", "إنشاء نسخة احتياطية");
        definitions.put("BACKUP_RESTORE", "استعادة نسخة احتياطية");
        definitions.put("AUDIT_VIEW", "عرض سجل التدقيق");
        definitions.put("SETTINGS_MANAGE", "إدارة الإعدادات");
        definitions.put("REMOTE_ACCESS", "الوصول عن بعد");

        Map<String, Permission> result = new LinkedHashMap<>();
        for (var entry : definitions.entrySet()) {
            Permission permission = permissionRepository.findByCode(entry.getKey())
                    .orElseGet(() -> permissionRepository.save(new Permission(entry.getKey(), entry.getValue())));
            result.put(entry.getKey(), permission);
        }
        return result;
    }

    private Map<String, Role> seedRoles(Map<String, Permission> p) {
        Map<String, Role> result = new LinkedHashMap<>();
        result.put("OWNER", upsertRole("OWNER", "صاحب المتجر", p.keySet(), p));
        result.put("MANAGER", upsertRole("MANAGER", "المدير", Set.of(
                "DASHBOARD_VIEW", "USER_MANAGE", "ROLE_VIEW", "PRODUCT_VIEW", "PRODUCT_CREATE", "PRODUCT_EDIT", "PRODUCT_VIEW_COST",
                "SALE_VIEW", "SALE_CREATE", "SALE_RETURN", "PURCHASE_VIEW", "PURCHASE_CREATE", "PURCHASE_APPROVE",
                "INVENTORY_VIEW", "INVENTORY_ADJUST", "INVENTORY_OPENING", "CUSTOMER_VIEW", "CUSTOMER_MANAGE", "SUPPLIER_VIEW", "SUPPLIER_MANAGE",
                "EXPENSE_CREATE", "CASH_SESSION", "CASH_MANAGE", "ACCOUNTING_VIEW", "REPORT_VIEW", "REPORT_PROFIT_VIEW", "AUDIT_VIEW"
        ), p));
        result.put("CASHIER", upsertRole("CASHIER", "الكاشير", Set.of(
                "DASHBOARD_VIEW", "PRODUCT_VIEW", "SALE_VIEW", "SALE_CREATE", "SALE_RETURN", "CUSTOMER_VIEW", "CUSTOMER_MANAGE", "INVENTORY_VIEW", "CASH_SESSION"
        ), p));
        result.put("INVENTORY", upsertRole("INVENTORY", "موظف المخزن", Set.of(
                "PRODUCT_VIEW", "PRODUCT_CREATE", "PRODUCT_EDIT", "PURCHASE_VIEW", "PURCHASE_CREATE", "INVENTORY_VIEW", "INVENTORY_ADJUST", "SUPPLIER_VIEW"
        ), p));
        result.put("ACCOUNTANT", upsertRole("ACCOUNTANT", "المحاسب", Set.of(
                "DASHBOARD_VIEW", "SALE_VIEW", "PURCHASE_VIEW", "CUSTOMER_VIEW", "SUPPLIER_VIEW", "EXPENSE_CREATE", "CASH_SESSION", "CASH_MANAGE",
                "ACCOUNTING_VIEW", "REPORT_VIEW", "REPORT_PROFIT_VIEW"
        ), p));
        return result;
    }

    private Role upsertRole(String code, String nameAr, Collection<String> permissionCodes, Map<String, Permission> permissions) {
        Role role = roleRepository.findByCode(code).orElseGet(() -> roleRepository.save(new Role(code, nameAr)));
        role.getPermissions().clear();
        permissionCodes.stream().map(permissions::get).filter(Objects::nonNull).forEach(role.getPermissions()::add);
        return roleRepository.save(role);
    }

    private void seedInitialAdmin(Role ownerRole) {
        if (userRepository.count() > 0) {
            return;
        }
        if (adminPassword == null || adminPassword.isBlank()) {
            log.warn("No users exist and APP_BOOTSTRAP_ADMIN_PASSWORD is empty. Set it before first login.");
            return;
        }
        String username = adminUsername.trim().toLowerCase(Locale.ROOT);
        User admin = new User(username, adminDisplayName.trim(), passwordEncoder.encode(adminPassword));
        admin.getRoles().add(ownerRole);
        userRepository.save(admin);
        log.info("Initial OWNER user created with username '{}'. Change the bootstrap password environment variable after first setup.", username);
    }
}
