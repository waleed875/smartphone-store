package com.smartphonestore.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record RoleUpdateRequest(
        @NotBlank(message = "رمز الدور مطلوب")
        @Pattern(regexp = "[A-Z][A-Z0-9_]{1,59}", message = "رمز الدور غير صالح")
        String code,
        @NotBlank(message = "اسم الدور مطلوب")
        @Size(max = 120, message = "اسم الدور طويل جدًا")
        String nameAr,
        @NotEmpty(message = "يجب اختيار صلاحية واحدة على الأقل")
        Set<String> permissionCodes
) {}
