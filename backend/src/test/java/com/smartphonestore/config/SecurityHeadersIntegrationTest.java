package com.smartphonestore.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class SecurityHeadersIntegrationTest {
    @DynamicPropertySource static void db(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));
        r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));
    }

    @Autowired WebApplicationContext context;
    @Autowired SecurityHeadersFilter headersFilter;
    @Autowired FilterChainProxy springSecurityFilterChain;
    MockMvc mvc;

    @BeforeEach void setup(){
        mvc=MockMvcBuilders.webAppContextSetup(context)
                .addFilters(headersFilter,springSecurityFilterChain)
                .build();
    }

    @Test void publicHealthCarriesBrowserSecurityHeaders() throws Exception {
        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andExpect(header().string("X-Frame-Options","DENY"))
                .andExpect(header().string("Referrer-Policy","no-referrer"))
                .andExpect(header().string("Cross-Origin-Resource-Policy","same-origin"))
                .andExpect(header().string("Permissions-Policy","camera=(self), microphone=(), geolocation=()"))
                .andExpect(header().string("Content-Security-Policy",org.hamcrest.Matchers.containsString("frame-ancestors 'none'")));
    }

    @Test void protectedApiRejectsAnonymousRequests() throws Exception {
        mvc.perform(get("/api/v1/reports/inventory"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Frame-Options","DENY"));
    }

    @Test void authenticationResponsesAreNeverCacheable() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(header().string("Pragma","no-cache"));
    }
}
