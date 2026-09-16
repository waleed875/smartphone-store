package com.smartphonestore.setup;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import static com.smartphonestore.setup.InitialSetupDtos.*;

@RestController
@RequestMapping("/api/v1/setup")
public class InitialSetupController {
    private final InitialSetupService service;

    public InitialSetupController(InitialSetupService service) {
        this.service = service;
    }

    @GetMapping("/status")
    public SetupStatus status() {
        return service.status();
    }

    @PostMapping("/complete")
    @PreAuthorize("hasRole('OWNER')")
    public SetupStatus complete(@Valid @RequestBody CompleteSetupRequest request,
                                @AuthenticationPrincipal AuthenticatedUser actor,
                                HttpServletRequest httpRequest) {
        return service.complete(request, actor, httpRequest.getRemoteAddr());
    }
}
