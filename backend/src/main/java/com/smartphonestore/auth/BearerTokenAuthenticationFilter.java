package com.smartphonestore.auth;

import com.smartphonestore.user.Permission;
import com.smartphonestore.user.Role;
import com.smartphonestore.user.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

@Component
public class BearerTokenAuthenticationFilter extends OncePerRequestFilter {
    private final UserSessionRepository sessionRepository;
    private final TokenService tokenService;

    public BearerTokenAuthenticationFilter(UserSessionRepository sessionRepository, TokenService tokenService) {
        this.sessionRepository = sessionRepository;
        this.tokenService = tokenService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String rawToken = extractBearer(request);
        if (rawToken != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            sessionRepository.findByAccessTokenHash(tokenService.hash(rawToken)).ifPresent(session -> {
                if (session.isAccessValid(Instant.now())) {
                    User user = session.getUser();
                    Set<String> authorities = authorities(user);
                    AuthenticatedUser principal = new AuthenticatedUser(
                            user.getId(), user.getUsername(), user.getDisplayName(), authorities);
                    var granted = authorities.stream().map(SimpleGrantedAuthority::new).toList();
                    var authentication = new UsernamePasswordAuthenticationToken(principal, rawToken, granted);
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            });
        }
        filterChain.doFilter(request, response);
    }

    private Set<String> authorities(User user) {
        Set<String> values = new LinkedHashSet<>();
        for (Role role : user.getRoles()) {
            values.add("ROLE_" + role.getCode());
            for (Permission permission : role.getPermissions()) {
                values.add(permission.getCode());
            }
        }
        return values;
    }

    public static String extractBearer(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String token = header.substring(7).trim();
            return token.isBlank() ? null : token;
        }
        return null;
    }
}
