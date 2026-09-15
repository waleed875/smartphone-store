package com.smartphonestore.common;

import org.springframework.http.HttpStatus;

public final class DomainErrors {
    private DomainErrors() {}
    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND", "\u0627\u0644\u0633\u062c\u0644 \u063a\u064a\u0631 \u0645\u0648\u062c\u0648\u062f.");
    }
    public static ApiException invalid(String code) {
        return new ApiException(HttpStatus.BAD_REQUEST,code,"\u062a\u062d\u0642\u0642 \u0645\u0646 \u0627\u0644\u0628\u064a\u0627\u0646\u0627\u062a \u0627\u0644\u0645\u062f\u062e\u0644\u0629.");
    }
    public static ApiException conflict(String code) {
        return new ApiException(HttpStatus.CONFLICT,code,"\u062a\u0639\u0630\u0631 \u062d\u0641\u0638 \u0627\u0644\u0639\u0645\u0644\u064a\u0629. \u062d\u062f\u062b \u0627\u0644\u0628\u064a\u0627\u0646\u0627\u062a \u0648\u062d\u0627\u0648\u0644 \u0645\u062c\u062f\u062f\u0627.");
    }
}
