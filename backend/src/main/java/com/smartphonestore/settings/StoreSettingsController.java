package com.smartphonestore.settings;

import com.smartphonestore.auth.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import static com.smartphonestore.settings.StoreSettingsDtos.*;

@RestController
@RequestMapping("/api/v1/settings")
public class StoreSettingsController {
    private final StoreSettingsService service;
    public StoreSettingsController(StoreSettingsService service){this.service=service;}

    @GetMapping
    public StoreSettings get(){return service.get();}

    @PutMapping
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public StoreSettings update(@Valid @RequestBody UpdateStoreSettingsRequest request, Authentication authentication, HttpServletRequest httpRequest){
        AuthenticatedUser actor=(AuthenticatedUser)authentication.getPrincipal();
        return service.update(request,actor.id(),httpRequest.getRemoteAddr());
    }
}
