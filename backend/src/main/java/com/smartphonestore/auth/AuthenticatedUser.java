package com.smartphonestore.auth;

import java.util.Set;
import java.util.UUID;

public record AuthenticatedUser(
        UUID id,
        String username,
        String displayName,
        Set<String> authorities
) {}
