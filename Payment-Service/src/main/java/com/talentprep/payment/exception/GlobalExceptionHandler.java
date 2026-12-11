package com.talentprep.payment.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    public record ApiErrorResponse(
            Instant timestamp,
            int status,
            String errorCode,
            String message,
            String traceId
    ) {}

    @ExceptionHandler(PaymentException.class)
    public ResponseEntity<ApiErrorResponse> handlePaymentException(PaymentException ex, HttpServletRequest req) {
        String traceId = resolveTraceId(req);
        if (ex.getStatus().is5xxServerError()) {
            log.error("[ERROR] traceId={} code={} msg={}", traceId, ex.getErrorCode(), ex.getMessage(), ex);
        } else {
            log.warn("[WARN] traceId={} status={} code={} msg={}", traceId, ex.getStatus().value(), ex.getErrorCode(), ex.getMessage());
        }
        return ResponseEntity.status(ex.getStatus()).body(new ApiErrorResponse(
                Instant.now(),
                ex.getStatus().value(),
                ex.getErrorCode(),
                ex.getMessage(),
                traceId
        ));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .orElse("Validation failed");
        return ResponseEntity.badRequest().body(new ApiErrorResponse(
                Instant.now(), 400, "VALIDATION_ERROR", msg, resolveTraceId(req)));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingHeader(MissingRequestHeaderException ex, HttpServletRequest req) {
        return ResponseEntity.badRequest().body(new ApiErrorResponse(
                Instant.now(), 400, "MISSING_HEADER", ex.getMessage(), resolveTraceId(req)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArg(IllegalArgumentException ex, HttpServletRequest req) {
        return ResponseEntity.badRequest().body(new ApiErrorResponse(
                Instant.now(), 400, "INVALID_ARGUMENT", ex.getMessage(), resolveTraceId(req)));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex, HttpServletRequest req) {
        String traceId = resolveTraceId(req);
        log.error("[UNEXPECTED] traceId={}", traceId, ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ApiErrorResponse(
                Instant.now(), 500, "INTERNAL_SERVER_ERROR", "An unexpected internal error occurred.", traceId));
    }

    private String resolveTraceId(HttpServletRequest req) {
        String traceHeader = req != null ? req.getHeader("X-Trace-Id") : null;
        return (traceHeader != null && !traceHeader.isBlank()) ? traceHeader : UUID.randomUUID().toString();
    }
}
