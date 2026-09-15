package com.smartphonestore.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record CreateUserRequest(
        @NotBlank(message = "اسم المستخدم مطلوب")
        @Size(max = 80, message = "اسم المستخدم طويل جدًا")
        String username,

        @NotBlank(message = "اسم العرض مطلوب")
        @Size(max = 160, message = "اسم العرض طويل جدًا")
        String displayName,

        @NotBlank(message = "كلمة المرور مطلوبة")
        @Size(min = 10, max = 200, message = "كلمة المرور يجب أن تكون 10 أحرف على الأقل")
        String password,

        @NotEmpty(message = "يجب اختيار دور واحد على الأقل")
        Set<String> roleCodes
) {}
