package com.projectpilot.exceptions.custom;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    public final HttpStatus status;

    public ApiException(HttpStatus status) {
        this.status = status;
    }
}
