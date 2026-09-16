package com.smartphonestore.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @NotBlank(message = "كلمة المرور مطلوبة")
        @Size(min = 10, max = 200, message = "كلمة المرور يجب أن تكون 10 أحرف على الأقل")
        String password
) {}
