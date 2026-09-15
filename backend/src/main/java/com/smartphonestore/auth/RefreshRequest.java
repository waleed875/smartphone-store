package com.smartphonestore.auth;

import jakarta.validation.constraints.NotBlank;

public record RefreshRequest(
        @NotBlank(message = "رمز التحديث مطلوب")
        String refreshToken
) {}
