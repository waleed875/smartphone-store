package com.smartphonestore.remoteaccess;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import static com.smartphonestore.remoteaccess.RemoteAccessService.RemoteAccessStatus;

@RestController
@RequestMapping("/api/v1/remote-access")
@PreAuthorize("hasAuthority('REMOTE_ACCESS')")
public class RemoteAccessController {
    private final RemoteAccessService service;

    public RemoteAccessController(RemoteAccessService service) {
        this.service = service;
    }

    @GetMapping("/status")
    public RemoteAccessStatus status() {
        return service.status();
    }

    @PostMapping("/connect")
    public RemoteAccessStatus connect() {
        return service.connect();
    }

    @PostMapping("/enable")
    public RemoteAccessStatus enable() {
        return service.enable();
    }
}
