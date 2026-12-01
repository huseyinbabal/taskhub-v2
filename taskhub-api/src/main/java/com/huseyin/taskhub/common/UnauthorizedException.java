package com.huseyin.taskhub.common;

import org.springframework.http.HttpStatus;

/** The caller isn't authenticated: bad credentials, or a missing or invalid token (401). */
public final class UnauthorizedException extends DomainException {

    public UnauthorizedException(String detail) {
        super(HttpStatus.UNAUTHORIZED, ProblemTypes.UNAUTHORIZED, detail);
    }
}
