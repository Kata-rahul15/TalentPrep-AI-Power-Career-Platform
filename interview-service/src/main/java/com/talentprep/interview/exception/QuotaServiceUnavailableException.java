package com.talentprep.interview.exception;

public class QuotaServiceUnavailableException extends RuntimeException {

    public QuotaServiceUnavailableException(String message) {
        super(message);
    }

    public QuotaServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
