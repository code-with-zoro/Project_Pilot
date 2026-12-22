package com.projectpilot.exceptions.handler;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.dao.*;
import com.projectpilot.exceptions.custom.ApiException;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler({org.springframework.web.bind.MethodArgumentNotValidException.class,
        org.springframework.http.converter.HttpMessageNotReadableException.class})
    ProblemDetail invalid() {
        return ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    }
    @ExceptionHandler
    ProblemDetail handle(ApiException ex) {
        return ProblemDetail.forStatus(ex.status);
    }

    @ExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class})
    ProblemDetail conflict() {
        return ProblemDetail.forStatus(HttpStatus.CONFLICT);
    }
}
