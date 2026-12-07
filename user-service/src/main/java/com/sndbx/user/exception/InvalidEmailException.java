package com.sndbx.user.exception;

import com.sndbx.common.exception.data.ApiProblem;
import com.sndbx.common.exception.data.CommonErrorCode;
import com.sndbx.user.exception.config.UserServiceException;

import java.util.List;

public class InvalidEmailException extends UserServiceException {

    public InvalidEmailException() {
        super(CommonErrorCode.VALIDATION_FAILED, null,
                List.of(new ApiProblem.FieldError("email", "Email is not accepted")));
    }
}
