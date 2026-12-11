package com.Application.AuthService.Exception;

import com.Application.AuthService.Entity.AccountStatus;
import lombok.Getter;

@Getter
public class AccountRestrictedException extends RuntimeException {

    private final AccountStatus accountStatus;
    private final String errorCode;

    public AccountRestrictedException(AccountStatus accountStatus, String errorCode, String message) {
        super(message);
        this.accountStatus = accountStatus;
        this.errorCode = errorCode;
    }
}
