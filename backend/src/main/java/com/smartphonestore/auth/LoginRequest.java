package com.smartphonestore.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank(message = "اسم المستخدم مطلوب")
        @Size(max = 80, message = "اسم المستخدم طويل جدًا")
        String username,

        @NotBlank(message = "كلمة المرور مطلوبة")
        @Size(max = 200, message = "كلمة المرور طويلة جدًا")
        String password,

        @Size(max = 200, message = "اسم الجهاز طويل جدًا")
        String deviceName
) {}
