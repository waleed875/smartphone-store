package com.smartphonestore.auth;

import com.smartphonestore.common.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "app.auth.login-throttle.account-failures=3",
        "app.auth.login-throttle.ip-failures=4",
        "app.auth.login-throttle.window-minutes=10",
        "app.auth.login-throttle.block-minutes=15"
})
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class LoginThrottleIntegrationTest {
    @DynamicPropertySource static void db(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
    }

    @Autowired LoginThrottleService throttle;
    @Autowired JdbcTemplate db;

    @BeforeEach void clear(){db.update("DELETE FROM auth_login_attempts");}

    @Test void accountIsBlockedAfterConfiguredFailures(){
        throttle.recordFailure("alice","10.0.0.1");
        throttle.recordFailure("alice","10.0.0.1");
        assertDoesNotThrow(()->throttle.assertAllowed("alice","10.0.0.1"));
        throttle.recordFailure("alice","10.0.0.1");
        ApiException ex=assertThrows(ApiException.class,()->throttle.assertAllowed("alice","10.0.0.1"));
        assertEquals("LOGIN_THROTTLED",ex.getCode());
        assertEquals(429,ex.getStatus().value());
    }

    @Test void successfulLoginClearsAccountCounterButNotSharedIpCounter(){
        throttle.recordFailure("alice","10.0.0.2");
        throttle.recordFailure("alice","10.0.0.2");
        throttle.recordSuccess("alice");
        assertDoesNotThrow(()->throttle.assertAllowed("alice","10.0.0.2"));
        assertEquals(1,Integer.class.cast(db.queryForObject("SELECT count(*) FROM auth_login_attempts",Integer.class)));
    }

    @Test void ipScopeBlocksDistributedUsernamesAndStoresOnlyHashes(){
        throttle.recordFailure("u1","10.0.0.3");
        throttle.recordFailure("u2","10.0.0.3");
        throttle.recordFailure("u3","10.0.0.3");
        throttle.recordFailure("u4","10.0.0.3");
        assertThrows(ApiException.class,()->throttle.assertAllowed("new-user","10.0.0.3"));
        for(String hash:db.queryForList("SELECT scope_hash FROM auth_login_attempts",String.class)){
            assertEquals(64,hash.length());
            assertFalse(hash.contains("10.0.0.3"));
            assertFalse(hash.contains("u1"));
        }
    }
}
