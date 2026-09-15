package com.smartphonestore.user;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record UserSummary(
        UUID id,
        String username,
        String displayName,
        boolean active,
        Set<String> roles,
        Instant createdAt
) {}
