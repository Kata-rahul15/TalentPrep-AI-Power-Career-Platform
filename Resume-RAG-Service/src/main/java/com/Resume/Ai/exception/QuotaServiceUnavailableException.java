package com.Resume.Ai.exception;

public class QuotaServiceUnavailableException extends RuntimeException {

    public QuotaServiceUnavailableException(String message) {
        super(message);
    }

    public QuotaServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
