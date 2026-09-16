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
    private final PermissionRepository permissionRepository; private final RoleRepository roleRepository; private final UserRepository userRepository; private final PasswordEncoder passwordEncoder;
    @Value("${app.bootstrap.admin-username:admin}") private String adminUsername;
    @Value("${app.bootstrap.admin-password:}") private String adminPassword;
    @Value("${app.bootstrap.admin-display-name:مدير النظام}") private String adminDisplayName;
    public FoundationDataInitializer(PermissionRepository permissionRepository,RoleRepository roleRepository,UserRepository userRepository,PasswordEncoder passwordEncoder){this.permissionRepository=permissionRepository;this.roleRepository=roleRepository;this.userRepository=userRepository;this.passwordEncoder=passwordEncoder;}
    @Override @Transactional public void run(ApplicationArguments args){Map<String,Permission> permissions=seedPermissions();Map<String,Role> roles=seedRoles(permissions);seedInitialAdmin(roles.get("OWNER"));}
    private Map<String,Permission> seedPermissions(){Map<String,String>d=new LinkedHashMap<>();
        d.put("DASHBOARD_VIEW","عرض لوحة التحكم");d.put("USER_MANAGE","إدارة المستخدمين");d.put("ROLE_VIEW","عرض الأدوار والصلاحيات");d.put("PRODUCT_VIEW","عرض المنتجات");d.put("PRODUCT_CREATE","إضافة المنتجات");d.put("PRODUCT_EDIT","تعديل المنتجات");d.put("PRODUCT_VIEW_COST","عرض تكلفة المنتجات");d.put("SALE_VIEW","عرض المبيعات");d.put("SALE_CREATE","إنشاء المبيعات");d.put("SALE_RETURN","إرجاع المبيعات");d.put("WARRANTY_VIEW","عرض الضمان والصيانة");d.put("WARRANTY_MANAGE","إدارة حالات الضمان والصيانة");d.put("PURCHASE_VIEW","عرض المشتريات");d.put("PURCHASE_CREATE","إنشاء المشتريات");d.put("PURCHASE_APPROVE","اعتماد المشتريات");d.put("INVENTORY_OPENING","اعتماد المخزون الافتتاحي");d.put("INVENTORY_VIEW","عرض المخزون");d.put("INVENTORY_ADJUST","تعديل المخزون");d.put("CUSTOMER_VIEW","عرض العملاء");d.put("CUSTOMER_MANAGE","إدارة العملاء");d.put("SUPPLIER_VIEW","عرض الموردين");d.put("SUPPLIER_MANAGE","إدارة الموردين");d.put("EXPENSE_CREATE","تسجيل المصروفات");d.put("CASH_SESSION","فتح وإغلاق وردية الصندوق");d.put("CASH_MANAGE","إدارة الصندوق");d.put("ACCOUNTING_VIEW","عرض المحاسبة");d.put("REPORT_VIEW","عرض التقارير");d.put("REPORT_PROFIT_VIEW","عرض تقارير الأرباح");d.put("BACKUP_CREATE","إنشاء نسخة احتياطية");d.put("BACKUP_RESTORE","استعادة نسخة احتياطية");d.put("AUDIT_VIEW","عرض سجل التدقيق");d.put("SETTINGS_MANAGE","إدارة الإعدادات");d.put("REMOTE_ACCESS","الوصول عن بعد");
        Map<String,Permission> result=new LinkedHashMap<>();for(var e:d.entrySet()){Permission p=permissionRepository.findByCode(e.getKey()).orElseGet(()->permissionRepository.save(new Permission(e.getKey(),e.getValue())));result.put(e.getKey(),p);}return result;}
    private Map<String,Role> seedRoles(Map<String,Permission> p){Map<String,Role> r=new LinkedHashMap<>();r.put("OWNER",upsertRole("OWNER","صاحب المتجر",p.keySet(),p,true));r.put("MANAGER",upsertRole("MANAGER","المدير",Set.of("DASHBOARD_VIEW","USER_MANAGE","ROLE_VIEW","PRODUCT_VIEW","PRODUCT_CREATE","PRODUCT_EDIT","PRODUCT_VIEW_COST","SALE_VIEW","SALE_CREATE","SALE_RETURN","WARRANTY_VIEW","WARRANTY_MANAGE","PURCHASE_VIEW","PURCHASE_CREATE","PURCHASE_APPROVE","INVENTORY_VIEW","INVENTORY_ADJUST","INVENTORY_OPENING","CUSTOMER_VIEW","CUSTOMER_MANAGE","SUPPLIER_VIEW","SUPPLIER_MANAGE","EXPENSE_CREATE","CASH_SESSION","CASH_MANAGE","ACCOUNTING_VIEW","REPORT_VIEW","REPORT_PROFIT_VIEW","AUDIT_VIEW"),p,false));r.put("CASHIER",upsertRole("CASHIER","الكاشير",Set.of("DASHBOARD_VIEW","PRODUCT_VIEW","SALE_VIEW","SALE_CREATE","SALE_RETURN","WARRANTY_VIEW","WARRANTY_MANAGE","CUSTOMER_VIEW","CUSTOMER_MANAGE","INVENTORY_VIEW","CASH_SESSION"),p,false));r.put("INVENTORY",upsertRole("INVENTORY","موظف المخزن",Set.of("PRODUCT_VIEW","PRODUCT_CREATE","PRODUCT_EDIT","PURCHASE_VIEW","PURCHASE_CREATE","INVENTORY_VIEW","INVENTORY_ADJUST","SUPPLIER_VIEW","WARRANTY_VIEW"),p,false));r.put("ACCOUNTANT",upsertRole("ACCOUNTANT","المحاسب",Set.of("DASHBOARD_VIEW","SALE_VIEW","PURCHASE_VIEW","CUSTOMER_VIEW","SUPPLIER_VIEW","EXPENSE_CREATE","CASH_SESSION","CASH_MANAGE","ACCOUNTING_VIEW","REPORT_VIEW","REPORT_PROFIT_VIEW","WARRANTY_VIEW"),p,false));return r;}
    private Role upsertRole(String code,String nameAr,Collection<String> codes,Map<String,Permission> permissions,boolean forceSync){Optional<Role> existing=roleRepository.findByCode(code);if(existing.isPresent()&&!forceSync)return existing.get();Role role=existing.orElseGet(()->new Role(code,nameAr));role.getPermissions().clear();codes.stream().map(permissions::get).filter(Objects::nonNull).forEach(role.getPermissions()::add);return roleRepository.save(role);}
    private void seedInitialAdmin(Role ownerRole){if(userRepository.count()>0)return;if(adminPassword==null||adminPassword.isBlank()){log.warn("No users exist and APP_BOOTSTRAP_ADMIN_PASSWORD is empty. Set it before first login.");return;}String username=adminUsername.trim().toLowerCase(Locale.ROOT);User admin=new User(username,adminDisplayName.trim(),passwordEncoder.encode(adminPassword));admin.getRoles().add(ownerRole);userRepository.save(admin);log.info("Initial OWNER user created with username '{}'. Change the bootstrap password environment variable after first setup.",username);}
}
