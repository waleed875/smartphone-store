package com.smartphonestore.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record UpdateUserRequest(
        @NotBlank(message = "اسم العرض مطلوب")
        @Size(max = 160, message = "اسم العرض طويل جدًا")
        String displayName,
        boolean active,
        @NotEmpty(message = "يجب اختيار دور واحد على الأقل")
        Set<String> roleCodes
) {}
