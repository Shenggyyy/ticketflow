package com.ticketflow.shared.api;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

@RestControllerAdvice
public class ApiErrorHandler {
    public record ErrorBody(String code, String message, String requestId) { }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ErrorBody> business(ApiException error, HttpServletRequest request) {
        return response(error.status(), error.code(), error.getMessage(), request);
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
            HttpMessageNotReadableException.class, IllegalArgumentException.class})
    ResponseEntity<ErrorBody> invalid(Exception error, HttpServletRequest request) {
        return response(400, "INVALID_INPUT", "Request validation failed", request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorBody> unexpected(Exception error, HttpServletRequest request) {
        // Exception messages, request bodies and SQL can contain credentials.
        LoggerFactory.getLogger(ApiErrorHandler.class).error("Request {} failed ({})",
                request.getAttribute("requestId"), error.getClass().getSimpleName());
        return response(500, "INTERNAL_ERROR", "Request could not be completed", request);
    }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    ResponseEntity<ErrorBody> infrastructure(Exception error,HttpServletRequest request) {
        return response(503,"DATABASE_UNAVAILABLE","Database operation unavailable; retry using the same key",request);
    }
    @ExceptionHandler({org.springframework.web.bind.MissingRequestHeaderException.class, org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    ResponseEntity<ErrorBody> binding(Exception error,HttpServletRequest request) {
        return response(400,"INVALID_INPUT","Request validation failed",request);
    }

    @ExceptionHandler(org.springframework.web.bind.MissingServletRequestParameterException.class)
    ResponseEntity<ErrorBody> parameter(Exception error, HttpServletRequest request) {
        return response(400,"INVALID_INPUT","Request validation failed",request);
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorBody> media(Exception error, HttpServletRequest request) {
        return response(415,"UNSUPPORTED_MEDIA_TYPE","Use application/json",request);
    }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    ResponseEntity<ErrorBody> missing(Exception error, HttpServletRequest request) {
        return response(404, "NOT_FOUND", "Resource not found", request);
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorBody> method(Exception error, HttpServletRequest request) {
        return response(405, "METHOD_NOT_ALLOWED", "Method not allowed", request);
    }

    private ResponseEntity<ErrorBody> response(int status, String code, String message, HttpServletRequest request) {
        return ResponseEntity.status(status).body(new ErrorBody(code, message, (String) request.getAttribute("requestId")));
    }
}
