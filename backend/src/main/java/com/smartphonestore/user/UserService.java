package com.smartphonestore.user;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.UserSession;
import com.smartphonestore.auth.UserSessionRepository;
import com.smartphonestore.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class UserService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserSessionRepository sessionRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public UserService(UserRepository userRepository, RoleRepository roleRepository,
                       PermissionRepository permissionRepository, UserSessionRepository sessionRepository,
                       PasswordEncoder passwordEncoder, AuditService auditService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.sessionRepository = sessionRepository;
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
                .sorted(Comparator.comparing(Role::getCode))
                .map(this::toRoleSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PermissionSummary> listPermissions() {
        return permissionRepository.findAll().stream()
                .sorted(Comparator.comparing(Permission::getCode))
                .map(p -> new PermissionSummary(p.getCode(), p.getNameAr()))
                .toList();
    }

    @Transactional
    public UserSummary create(CreateUserRequest request, UUID actorUserId, Set<String> actorAuthorities, String ipAddress) {
        String username = normalizeUsername(request.username());
        if (userRepository.existsByUsername(username)) {
            throw new ApiException(HttpStatus.CONFLICT, "USERNAME_EXISTS", "اسم المستخدم مستخدم مسبقًا.");
        }
        List<Role> roles = resolveRoles(request.roleCodes());
        guardOwnerAssignment(roles, actorAuthorities);
        User user = new User(username, request.displayName().trim(), passwordEncoder.encode(request.password()));
        user.getRoles().addAll(roles);
        userRepository.save(user);
        auditService.log(actorUserId, "USER_CREATE", "USER", user.getId().toString(), null, username, ipAddress);
        return toSummary(user);
    }

    @Transactional
    public UserSummary update(UUID id, UpdateUserRequest request, UUID actorUserId, Set<String> actorAuthorities, String ipAddress) {
        User user = requireUser(id);
        List<Role> roles = resolveRoles(request.roleCodes());
        guardOwnerAssignment(roles, actorAuthorities);
        boolean hadOwner = hasRole(user, "OWNER");
        boolean keepsOwner = roles.stream().anyMatch(r -> "OWNER".equals(r.getCode()));
        if (hadOwner && (!request.active() || !keepsOwner)) ensureAnotherActiveOwner(user.getId());
        if (hadOwner && !isOwner(actorAuthorities)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_PROTECTED", "لا يمكن تعديل حساب المالك إلا بواسطة مالك.");
        }
        user.setDisplayName(request.displayName().trim());
        user.setActive(request.active());
        user.getRoles().clear();
        user.getRoles().addAll(roles);
        userRepository.save(user);
        if (!request.active()) revokeSessions(user.getId());
        auditService.log(actorUserId, "USER_UPDATE", "USER", user.getId().toString(), null, user.getUsername(), ipAddress);
        return toSummary(user);
    }

    @Transactional
    public void resetPassword(UUID id, ResetPasswordRequest request, UUID actorUserId, Set<String> actorAuthorities, String ipAddress) {
        User user = requireUser(id);
        if (hasRole(user, "OWNER") && !isOwner(actorAuthorities)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_PROTECTED", "لا يمكن إعادة تعيين كلمة مرور المالك إلا بواسطة مالك.");
        }
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        userRepository.save(user);
        revokeSessions(user.getId());
        auditService.log(actorUserId, "USER_PASSWORD_RESET", "USER", user.getId().toString(), null, user.getUsername(), ipAddress);
    }

    @Transactional
    public RoleSummary createRole(RoleUpdateRequest request, UUID actorUserId, String ipAddress) {
        String code = request.code().trim().toUpperCase(Locale.ROOT);
        if ("OWNER".equals(code)) throw new ApiException(HttpStatus.BAD_REQUEST, "OWNER_ROLE_PROTECTED", "دور المالك محمي.");
        if (roleRepository.findByCode(code).isPresent()) throw new ApiException(HttpStatus.CONFLICT, "ROLE_EXISTS", "رمز الدور مستخدم مسبقًا.");
        Role role = new Role(code, request.nameAr().trim());
        role.getPermissions().addAll(resolvePermissions(request.permissionCodes()));
        roleRepository.save(role);
        auditService.log(actorUserId, "ROLE_CREATE", "ROLE", role.getId().toString(), null, code, ipAddress);
        return toRoleSummary(role);
    }

    @Transactional
    public RoleSummary updateRole(String roleCode, RoleUpdateRequest request, UUID actorUserId, String ipAddress) {
        String code = roleCode.trim().toUpperCase(Locale.ROOT);
        if ("OWNER".equals(code)) throw new ApiException(HttpStatus.BAD_REQUEST, "OWNER_ROLE_PROTECTED", "دور المالك محمي ولا يمكن تعديله.");
        Role role = roleRepository.findByCode(code).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ROLE_NOT_FOUND", "الدور غير موجود."));
        role.setNameAr(request.nameAr().trim());
        role.getPermissions().clear();
        role.getPermissions().addAll(resolvePermissions(request.permissionCodes()));
        roleRepository.save(role);
        auditService.log(actorUserId, "ROLE_UPDATE", "ROLE", role.getId().toString(), null, code, ipAddress);
        return toRoleSummary(role);
    }

    private User requireUser(UUID id) {
        return userRepository.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "المستخدم غير موجود."));
    }

    private List<Role> resolveRoles(Set<String> roleCodes) {
        Set<String> normalized = roleCodes.stream().map(x -> x.trim().toUpperCase(Locale.ROOT)).collect(Collectors.toCollection(LinkedHashSet::new));
        List<Role> roles = roleRepository.findAllByCodeIn(normalized);
        if (roles.size() != normalized.size()) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "أحد الأدوار المحددة غير صالح.");
        return roles;
    }

    private Set<Permission> resolvePermissions(Set<String> permissionCodes) {
        Set<String> normalized = permissionCodes.stream().map(x -> x.trim().toUpperCase(Locale.ROOT)).collect(Collectors.toCollection(LinkedHashSet::new));
        List<Permission> permissions = permissionRepository.findAllByCodeIn(normalized);
        if (permissions.size() != normalized.size()) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERMISSION", "إحدى الصلاحيات المحددة غير صالحة.");
        return new LinkedHashSet<>(permissions);
    }

    private void guardOwnerAssignment(Collection<Role> roles, Set<String> actorAuthorities) {
        if (roles.stream().anyMatch(r -> "OWNER".equals(r.getCode())) && !isOwner(actorAuthorities)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWNER_ROLE_PROTECTED", "لا يمكن منح دور المالك إلا بواسطة مالك.");
        }
    }

    private boolean isOwner(Set<String> authorities) { return authorities.contains("ROLE_OWNER"); }
    private boolean hasRole(User user, String code) { return user.getRoles().stream().anyMatch(r -> code.equals(r.getCode())); }

    private void ensureAnotherActiveOwner(UUID excludedId) {
        long count = userRepository.findAll().stream().filter(User::isActive).filter(u -> !u.getId().equals(excludedId)).filter(u -> hasRole(u, "OWNER")).count();
        if (count == 0) throw new ApiException(HttpStatus.CONFLICT, "LAST_OWNER", "لا يمكن تعطيل أو إزالة دور آخر مالك نشط.");
    }

    private void revokeSessions(UUID userId) {
        for (UserSession session : sessionRepository.findAllByUserId(userId)) session.revoke();
    }

    private UserSummary toSummary(User user) {
        Set<String> roles = user.getRoles().stream().map(Role::getCode).collect(Collectors.toCollection(LinkedHashSet::new));
        return new UserSummary(user.getId(), user.getUsername(), user.getDisplayName(), user.isActive(), roles, user.getCreatedAt());
    }

    private RoleSummary toRoleSummary(Role role) {
        return new RoleSummary(role.getCode(), role.getNameAr(), role.getPermissions().stream().map(Permission::getCode).collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    private String normalizeUsername(String username) { return username.trim().toLowerCase(Locale.ROOT); }
}
