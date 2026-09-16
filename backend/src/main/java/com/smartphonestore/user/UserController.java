package com.smartphonestore.user;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class UserController {
    private final UserService userService;

    public UserController(UserService userService) { this.userService = userService; }

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public List<UserSummary> users() { return userService.listUsers(); }

    @PostMapping("/users")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserSummary createUser(@Valid @RequestBody CreateUserRequest request, Authentication authentication, HttpServletRequest httpRequest) {
        AuthenticatedUser actor = actor(authentication);
        return userService.create(request, actor.id(), actor.authorities(), httpRequest.getRemoteAddr());
    }

    @PutMapping("/users/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserSummary updateUser(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request, Authentication authentication, HttpServletRequest httpRequest) {
        AuthenticatedUser actor = actor(authentication);
        return userService.update(id, request, actor.id(), actor.authorities(), httpRequest.getRemoteAddr());
    }

    @PostMapping("/users/{id}/reset-password")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public void resetPassword(@PathVariable UUID id, @Valid @RequestBody ResetPasswordRequest request, Authentication authentication, HttpServletRequest httpRequest) {
        AuthenticatedUser actor = actor(authentication);
        userService.resetPassword(id, request, actor.id(), actor.authorities(), httpRequest.getRemoteAddr());
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAnyAuthority('USER_MANAGE','ROLE_VIEW')")
    public List<RoleSummary> roles() { return userService.listRoles(); }

    @GetMapping("/permissions")
    @PreAuthorize("hasAnyAuthority('USER_MANAGE','ROLE_VIEW')")
    public List<PermissionSummary> permissions() { return userService.listPermissions(); }

    @PostMapping("/roles")
    @PreAuthorize("hasRole('OWNER')")
    public RoleSummary createRole(@Valid @RequestBody RoleUpdateRequest request, Authentication authentication, HttpServletRequest httpRequest) {
        AuthenticatedUser actor = actor(authentication);
        return userService.createRole(request, actor.id(), httpRequest.getRemoteAddr());
    }

    @PutMapping("/roles/{code}")
    @PreAuthorize("hasRole('OWNER')")
    public RoleSummary updateRole(@PathVariable String code, @Valid @RequestBody RoleUpdateRequest request, Authentication authentication, HttpServletRequest httpRequest) {
        AuthenticatedUser actor = actor(authentication);
        return userService.updateRole(code, request, actor.id(), httpRequest.getRemoteAddr());
    }

    private AuthenticatedUser actor(Authentication authentication) { return (AuthenticatedUser) authentication.getPrincipal(); }
}
