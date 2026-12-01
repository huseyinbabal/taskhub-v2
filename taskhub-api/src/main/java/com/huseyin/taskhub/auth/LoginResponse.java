package com.huseyin.taskhub.auth;

/** {@code expiresIn} is in seconds. */
record LoginResponse(String accessToken, String tokenType, long expiresIn) {

    /** Keeps the token out of logs. */
    @Override
    public String toString() {
        return "LoginResponse[accessToken=***, tokenType=%s, expiresIn=%d]".formatted(tokenType, expiresIn);
    }
}
