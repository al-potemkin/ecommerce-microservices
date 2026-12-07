package com.sndbx.user.exception;

import com.sndbx.user.exception.config.UserErrorCode;
import com.sndbx.user.exception.config.UserServiceException;

public class IdentityProviderException extends UserServiceException {

    public IdentityProviderException(String detail) {
        super(UserErrorCode.UPSTREAM_ERROR, detail);
    }
}
