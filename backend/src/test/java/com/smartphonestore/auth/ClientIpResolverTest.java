package com.smartphonestore.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientIpResolverTest {
    private final ClientIpResolver resolver = new ClientIpResolver();

    @Test void trustsFirstForwardedAddressOnlyFromLoopbackProxy() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "100.101.102.103, 127.0.0.1");
        assertEquals("100.101.102.103", resolver.resolve(request));
    }

    @Test void ignoresForwardedHeaderFromNonLoopbackPeer() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.50");
        request.addHeader("X-Forwarded-For", "100.64.0.8");
        assertEquals("192.168.1.50", resolver.resolve(request));
    }

    @Test void rejectsMalformedForwardedValue() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("::1");
        request.addHeader("X-Forwarded-For", "not-an-ip");
        assertEquals("::1", resolver.resolve(request));
    }

    @Test void acceptsTailscaleIpv6Literal() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("0:0:0:0:0:0:0:1");
        request.addHeader("X-Forwarded-For", "fd7a:115c:a1e0::1234:5678");
        assertEquals("fd7a:115c:a1e0::1234:5678", resolver.resolve(request));
    }
}
