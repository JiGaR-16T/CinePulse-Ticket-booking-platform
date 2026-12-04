package com.cinepulse.common;

import org.springframework.http.HttpStatus;

public class GoneException extends ApiException {

    public GoneException(String message) {
        super(HttpStatus.GONE, "GONE", message);
    }

    public GoneException(String code, String message) {
        super(HttpStatus.GONE, code, message);
    }
}
