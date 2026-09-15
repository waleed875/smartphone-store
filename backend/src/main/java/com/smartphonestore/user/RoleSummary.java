package com.smartphonestore.user;

import java.util.Set;

public record RoleSummary(
        String code,
        String nameAr,
        Set<String> permissions
) {}
