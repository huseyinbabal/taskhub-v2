package com.huseyin.taskhub.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.DefaultCorsProcessor;

/** Spring rejects a CORS request with a plain-text body. Ours is a ProblemDetail like every other error. */
class ProblemDetailCorsProcessor extends DefaultCorsProcessor {

    private final ProblemDetailSecurityHandlers handlers;

    ProblemDetailCorsProcessor(ProblemDetailSecurityHandlers handlers) {
        this.handlers = handlers;
    }

    @Override
    public boolean processRequest(CorsConfiguration config, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        boolean allowed = super.processRequest(config, request, response);
        if (!allowed) {
            handlers.corsRejected(request, response);
        }
        return allowed;
    }

    @Override
    protected void rejectRequest(ServerHttpResponse response) {
        // Nothing here: the default writes and commits the plain-text body. processRequest writes ours instead.
    }
}
