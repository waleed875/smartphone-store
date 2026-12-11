package com.smartphonestore.auth;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.user.Permission;
import com.smartphonestore.user.Role;
import com.smartphonestore.user.User;
import com.smartphonestore.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceProfileTest {
    @Mock UserRepository users;
    @Mock UserSessionRepository sessions;
    @Mock PasswordEncoder passwordEncoder;
    @Mock TokenService tokens;
    @Mock AuditService audit;
    @Mock LoginThrottleService throttle;

    private AuthService service;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn("unused-test-hash");
        service = new AuthService(users, sessions, passwordEncoder, tokens, audit, throttle, 720, 30);
    }

    @Test
    void restoredProfileContainsRolesAndPermissionsExpectedByFrontend() {
        User user = new User("admin", "مدير النظام", "stored-hash");
        Role owner = new Role("OWNER", "صاحب المتجر");
        owner.getPermissions().add(new Permission("SALE_CREATE", "إنشاء المبيعات"));
        owner.getPermissions().add(new Permission("INVENTORY_VIEW", "عرض المخزون"));
        owner.getPermissions().add(new Permission("REPORT_VIEW", "عرض التقارير"));
        user.getRoles().add(owner);
        when(users.findById(user.getId())).thenReturn(Optional.of(user));

        UserProfile profile = service.profile(user.getId());

        assertEquals(user.getId(), profile.id());
        assertEquals("admin", profile.username());
        assertTrue(profile.roles().contains("OWNER"));
        assertTrue(profile.permissions().contains("SALE_CREATE"));
        assertTrue(profile.permissions().contains("INVENTORY_VIEW"));
        assertTrue(profile.permissions().contains("REPORT_VIEW"));
    }

    @Test
    void deletedUserCannotRestoreAProfileFromAnOldSession() {
        UUID id = UUID.randomUUID();
        when(users.findById(id)).thenReturn(Optional.empty());

        var error = assertThrows(com.smartphonestore.common.ApiException.class,
                () -> service.profile(id));

        assertEquals(401, error.getStatus().value());
        assertEquals("INVALID_SESSION", error.getCode());
    }
}
