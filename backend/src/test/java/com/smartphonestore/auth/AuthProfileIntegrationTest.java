package com.smartphonestore.auth;

import com.smartphonestore.user.RoleRepository;
import com.smartphonestore.user.User;
import com.smartphonestore.user.UserProfile;
import com.smartphonestore.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class AuthProfileIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DB_USERNAME", "postgres"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DB_PASSWORD", "postgres"));
    }

    @Autowired TestRestTemplate http;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder passwordEncoder;

    @Test
    void refreshedSessionReturnsTheSameRoleAndPermissionContractAsLogin() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String username = "profile-" + suffix;
        String password = "Profile-test-password-2026!";
        User user = new User(username, "اختبار استعادة الصلاحيات", passwordEncoder.encode(password));
        user.getRoles().add(roles.findByCode("OWNER").orElseThrow());
        users.saveAndFlush(user);

        try {
            ResponseEntity<AuthResponse> login = http.postForEntity("/api/v1/auth/login",
                    Map.of("username", username, "password", password, "deviceName", "permission-contract-test"),
                    AuthResponse.class);
            assertEquals(200, login.getStatusCode().value());
            assertNotNull(login.getBody());
            assertTrue(login.getBody().user().permissions().contains("SALE_CREATE"));

            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(login.getBody().accessToken());
            ResponseEntity<UserProfile> restored = http.exchange("/api/v1/auth/me", HttpMethod.GET,
                    new HttpEntity<>(headers), UserProfile.class);

            assertEquals(200, restored.getStatusCode().value());
            assertNotNull(restored.getBody());
            assertEquals(login.getBody().user().roles(), restored.getBody().roles());
            assertEquals(login.getBody().user().permissions(), restored.getBody().permissions());
            assertTrue(restored.getBody().roles().contains("OWNER"));
            assertTrue(restored.getBody().permissions().contains("SALE_CREATE"));
            assertTrue(restored.getBody().permissions().contains("INVENTORY_VIEW"));
            assertTrue(restored.getBody().permissions().contains("REPORT_VIEW"));
        } finally {
            users.deleteById(user.getId());
        }
    }
}
