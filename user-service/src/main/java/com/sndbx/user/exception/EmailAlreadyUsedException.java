package com.sndbx.user.exception;

import com.sndbx.common.exception.data.ApiProblem;
import com.sndbx.user.exception.config.UserErrorCode;
import com.sndbx.user.exception.config.UserServiceException;

import java.util.List;

public class EmailAlreadyUsedException extends UserServiceException {

    public EmailAlreadyUsedException() {
        super(UserErrorCode.EMAIL_ALREADY_USED, null,
                List.of(new ApiProblem.FieldError("email", "Email is already used")));
    }
}
