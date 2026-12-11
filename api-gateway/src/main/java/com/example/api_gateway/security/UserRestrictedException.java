package com.example.api_gateway.security;

public class UserRestrictedException extends RuntimeException {
    public UserRestrictedException(String message) {
        super(message);
    }
}
