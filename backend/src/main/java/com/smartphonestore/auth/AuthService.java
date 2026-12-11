package com.smartphonestore.auth;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.common.ApiException;
import com.smartphonestore.user.Permission;
import com.smartphonestore.user.Role;
import com.smartphonestore.user.User;
import com.smartphonestore.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class AuthService {
    private final UserRepository userRepository;
    private final UserSessionRepository sessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final AuditService auditService;
    private final LoginThrottleService loginThrottle;
    private final Duration accessTtl;
    private final Duration refreshTtl;
    private final String dummyPasswordHash;

    public AuthService(
            UserRepository userRepository,
            UserSessionRepository sessionRepository,
            PasswordEncoder passwordEncoder,
            TokenService tokenService,
            AuditService auditService,
            LoginThrottleService loginThrottle,
            @Value("${app.auth.access-token-ttl-minutes:720}") long accessTtlMinutes,
            @Value("${app.auth.refresh-token-ttl-days:30}") long refreshTtlDays
    ) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.auditService = auditService;
        this.loginThrottle = loginThrottle;
        this.accessTtl = Duration.ofMinutes(accessTtlMinutes);
        this.refreshTtl = Duration.ofDays(refreshTtlDays);
        this.dummyPasswordHash = passwordEncoder.encode("missing-user-" + UUID.randomUUID());
    }

    @Transactional
    public AuthResponse login(LoginRequest request, String ipAddress) {
        String username = normalizeUsername(request.username());
        loginThrottle.assertAllowed(username, ipAddress);

        var userOptional = userRepository.findByUsername(username);
        String passwordHash = userOptional.map(User::getPasswordHash).orElse(dummyPasswordHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), passwordHash);

        if (userOptional.isEmpty() || !userOptional.get().isActive() || !passwordMatches) {
            loginThrottle.recordFailure(username, ipAddress);
            throw invalidCredentials();
        }

        User user = userOptional.get();
        loginThrottle.recordSuccess(username);

        String accessToken = tokenService.newToken();
        String refreshToken = tokenService.newToken();
        Instant now = Instant.now();
        Instant accessExpiresAt = now.plus(accessTtl);
        Instant refreshExpiresAt = now.plus(refreshTtl);

        UserSession session = new UserSession(
                user,
                tokenService.hash(accessToken),
                tokenService.hash(refreshToken),
                accessExpiresAt,
                refreshExpiresAt,
                request.deviceName(),
                ipAddress
        );
        sessionRepository.save(session);

        auditService.log(user.getId(), "AUTH_LOGIN", "USER_SESSION", session.getId().toString(),
                null, request.deviceName(), ipAddress);

        return response(user, accessToken, refreshToken, accessExpiresAt);
    }

    @Transactional
    public AuthResponse refresh(RefreshRequest request, String ipAddress) {
        UserSession session = sessionRepository.findByRefreshTokenHash(tokenService.hash(request.refreshToken()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION", "انتهت الجلسة. سجل الدخول مرة أخرى."));

        Instant now = Instant.now();
        if (!session.isRefreshValid(now)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "EXPIRED_SESSION", "انتهت الجلسة. سجل الدخول مرة أخرى.");
        }

        String accessToken = tokenService.newToken();
        String refreshToken = tokenService.newToken();
        Instant accessExpiresAt = now.plus(accessTtl);
        Instant refreshExpiresAt = now.plus(refreshTtl);
        session.rotateTokens(tokenService.hash(accessToken), tokenService.hash(refreshToken),
                accessExpiresAt, refreshExpiresAt);

        auditService.log(session.getUser().getId(), "AUTH_REFRESH", "USER_SESSION", session.getId().toString(),
                null, null, ipAddress);

        return response(session.getUser(), accessToken, refreshToken, accessExpiresAt);
    }

    @Transactional
    public void logout(String rawAccessToken, String ipAddress) {
        if (rawAccessToken == null || rawAccessToken.isBlank()) {
            return;
        }
        sessionRepository.findByAccessTokenHash(tokenService.hash(rawAccessToken)).ifPresent(session -> {
            session.revoke();
            auditService.log(session.getUser().getId(), "AUTH_LOGOUT", "USER_SESSION", session.getId().toString(),
                    null, null, ipAddress);
        });
    }

    @Transactional(readOnly = true)
    public UserProfile profile(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION", "انتهت الجلسة. سجل الدخول مرة أخرى."));
        return profile(user);
    }

    public UserProfile profile(User user) {
        Set<String> roles = new LinkedHashSet<>();
        Set<String> permissions = new LinkedHashSet<>();
        for (Role role : user.getRoles()) {
            roles.add(role.getCode());
            for (Permission permission : role.getPermissions()) {
                permissions.add(permission.getCode());
            }
        }
        return new UserProfile(user.getId(), user.getUsername(), user.getDisplayName(), roles, permissions);
    }

    private AuthResponse response(User user, String accessToken, String refreshToken, Instant accessExpiresAt) {
        long expiresIn = Math.max(0, Duration.between(Instant.now(), accessExpiresAt).toSeconds());
        return new AuthResponse(accessToken, refreshToken, expiresIn, profile(user));
    }

    private ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "اسم المستخدم أو كلمة المرور غير صحيحة.");
    }

    private String normalizeUsername(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
