package com.smartphonestore.user;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class UserController {
    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public List<UserSummary> users() {
        return userService.listUsers();
    }

    @PostMapping("/users")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserSummary createUser(@Valid @RequestBody CreateUserRequest request,
                                  Authentication authentication,
                                  HttpServletRequest httpRequest) {
        AuthenticatedUser actor = (AuthenticatedUser) authentication.getPrincipal();
        return userService.create(request, actor.id(), httpRequest.getRemoteAddr());
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAnyAuthority('USER_MANAGE','ROLE_VIEW')")
    public List<RoleSummary> roles() {
        return userService.listRoles();
    }
}
