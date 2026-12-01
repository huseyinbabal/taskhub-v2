package com.huseyin.taskhub.config;

import com.huseyin.taskhub.common.ForbiddenException;
import com.huseyin.taskhub.common.UnauthorizedException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Errors raised in the security filter chain never reach the MVC layer by themselves. This sets the standard
 * {@code WWW-Authenticate} header, then hands over to the global exception handler for the ProblemDetail body.
 */
@Component
class ProblemDetailSecurityHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final AuthenticationEntryPoint bearerUnauthorized = new BearerTokenAuthenticationEntryPoint();
    private final AccessDeniedHandler bearerForbidden = new BearerTokenAccessDeniedHandler();
    private final HandlerExceptionResolver exceptionResolver;

    ProblemDetailSecurityHandlers(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        this.exceptionResolver = exceptionResolver;
    }

    /** 401: no token, or an invalid one. */
    @Override
    public void commence(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException authException)
            throws IOException, ServletException {
        bearerUnauthorized.commence(request, response, authException);
        exceptionResolver.resolveException(
                request, response, null, new UnauthorizedException("A valid access token is required."));
    }

    /** 403: a valid token without the required authority. */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException denied)
            throws IOException, ServletException {
        bearerForbidden.handle(request, response, denied);
        exceptionResolver.resolveException(request, response, null, new ForbiddenException("Access is denied."));
    }

    /** 403: the CORS allow-list doesn't cover this request. */
    void corsRejected(HttpServletRequest request, HttpServletResponse response) {
        exceptionResolver.resolveException(
                request, response, null, new ForbiddenException("This cross-origin request is not allowed."));
    }
}
