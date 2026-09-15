package com.smartphonestore.common;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApi(ApiException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(ApiError.of(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(error ->
                errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.badRequest().body(
                new ApiError("VALIDATION_ERROR", "تحقق من البيانات المدخلة.", Instant.now(), errors)
        );
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> constraint(org.springframework.dao.DataIntegrityViolationException ex) {
        return ResponseEntity.status(409).body(ApiError.of("DATA_CONFLICT", "\u062a\u0648\u062c\u062f \u0628\u064a\u0627\u0646\u0627\u062a \u0645\u0643\u0631\u0631\u0629 \u0623\u0648 \u0645\u0631\u062c\u0639 \u063a\u064a\u0631 \u0635\u062d\u064a\u062d. \u0644\u0645 \u062a\u062d\u0641\u0638 \u0627\u0644\u0639\u0645\u0644\u064a\u0629."));
    }
    @ExceptionHandler({IllegalArgumentException.class,org.springframework.http.converter.HttpMessageNotReadableException.class,org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiError> invalid(Exception ex) {
        String code=ex instanceof IllegalArgumentException && ex.getMessage()!=null && ex.getMessage().matches("[A-Z_]{3,60}")?ex.getMessage():"INVALID_REQUEST";
        return ResponseEntity.badRequest().body(ApiError.of(code,"\u062a\u062d\u0642\u0642 \u0645\u0646 \u0627\u0644\u0628\u064a\u0627\u0646\u0627\u062a \u0627\u0644\u0645\u062f\u062e\u0644\u0629."));
    }
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ApiError> forbidden(Exception ex) {
        return ResponseEntity.status(403).body(ApiError.of("FORBIDDEN","\u0644\u064a\u0633\u062a \u0644\u062f\u064a\u0643 \u0635\u0644\u0627\u062d\u064a\u0629 \u0644\u0647\u0630\u0647 \u0627\u0644\u0639\u0645\u0644\u064a\u0629."));
    }

}
