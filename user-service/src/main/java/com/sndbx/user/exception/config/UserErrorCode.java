package com.sndbx.user.exception.config;

import com.sndbx.common.exception.data.ErrorCode;
import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
@AllArgsConstructor
public enum UserErrorCode implements ErrorCode {
    EMAIL_ALREADY_USED(HttpStatus.CONFLICT, "Email Already Used", "This email is already used by another account"),
    UPSTREAM_ERROR(HttpStatus.BAD_GATEWAY, "Upstream Error", "A dependent service returned an unexpected response"),
    ;

    private final HttpStatus status;
    private final String title;
    private final String defaultDetail;
}
