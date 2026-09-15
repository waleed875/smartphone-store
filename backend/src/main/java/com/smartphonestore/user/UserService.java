package com.smartphonestore.user;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class UserService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public UserService(UserRepository userRepository, RoleRepository roleRepository,
                       PasswordEncoder passwordEncoder, AuditService auditService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<UserSummary> listUsers() {
        return userRepository.findAll().stream().map(this::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public List<RoleSummary> listRoles() {
        return roleRepository.findAll().stream()
                .map(role -> new RoleSummary(
                        role.getCode(),
                        role.getNameAr(),
                        role.getPermissions().stream().map(Permission::getCode)
                                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new))
                ))
                .toList();
    }

    @Transactional
    public UserSummary create(CreateUserRequest request, UUID actorUserId, String ipAddress) {
        String username = normalizeUsername(request.username());
        if (userRepository.existsByUsername(username)) {
            throw new ApiException(HttpStatus.CONFLICT, "USERNAME_EXISTS", "اسم المستخدم مستخدم مسبقًا.");
        }

        List<Role> roles = roleRepository.findAllByCodeIn(request.roleCodes());
        if (roles.size() != request.roleCodes().size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "أحد الأدوار المحددة غير صالح.");
        }

        User user = new User(username, request.displayName().trim(), passwordEncoder.encode(request.password()));
        user.getRoles().addAll(roles);
        userRepository.save(user);

        auditService.log(actorUserId, "USER_CREATE", "USER", user.getId().toString(),
                null, username, ipAddress);
        return toSummary(user);
    }

    private UserSummary toSummary(User user) {
        Set<String> roles = user.getRoles().stream().map(Role::getCode)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        return new UserSummary(user.getId(), user.getUsername(), user.getDisplayName(),
                user.isActive(), roles, user.getCreatedAt());
    }

    private String normalizeUsername(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }
}
