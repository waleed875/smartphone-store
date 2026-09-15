package com.smartphonestore.auth;

import java.util.Set;
import java.util.UUID;

public record UserProfile(
        UUID id,
        String username,
        String displayName,
        Set<String> roles,
        Set<String> permissions
) {}
