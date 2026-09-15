package com.smartphonestore.auth;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class ClientIpResolver {
    private static final Pattern IP_LITERAL = Pattern.compile("[0-9A-Fa-f:.]{2,80}");

    public String resolve(HttpServletRequest request) {
        String remote = normalize(request.getRemoteAddr());
        if (!isLoopback(remote)) {
            return remote;
        }

        // Tailscale Serve reverse-proxies to the localhost-only backend and supplies
        // X-Forwarded-For. Trust it only when the direct peer is loopback so an
        // external caller can never spoof the address if binding is changed later.
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return remote;
        }
        String first = forwarded.split(",", 2)[0].trim();
        return IP_LITERAL.matcher(first).matches() ? first : remote;
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) return "unknown";
        String trimmed = value.trim();
        return trimmed.length() <= 80 ? trimmed : trimmed.substring(0, 80);
    }

    private boolean isLoopback(String value) {
        return "127.0.0.1".equals(value)
                || "::1".equals(value)
                || "0:0:0:0:0:0:0:1".equals(value);
    }
}
