package com.ticketflow.shared.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.servlet.HandlerMapping;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = request.getHeader("X-Request-ID");
        if (id == null || !id.matches("[a-zA-Z0-9_-]{1,64}")) id = UUID.randomUUID().toString();
        request.setAttribute("requestId", id);
        response.setHeader("X-Request-ID", id);
        boolean api;
        try { api = RequestPaths.application(request).startsWith("/api/"); }
        catch (IllegalArgumentException malformedPath) { api = request.getRequestURI().startsWith("/api/"); }
        if (api) response.setHeader("Cache-Control", "no-store");
        String previous = MDC.get("requestId"); MDC.put("requestId", id);
        long started = System.nanoTime(); boolean failed = false;
        try { chain.doFilter(request, response); }
        catch (ServletException | IOException | RuntimeException failure) { failed = true; throw failure; }
        finally {
            if (api) {
                int status = failed ? 500 : response.getStatus();
                Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                String route = pattern == null ? "/api/unmatched" : pattern.toString();
                String method = java.util.Set.of("GET","POST","PUT","PATCH","DELETE","HEAD","OPTIONS").contains(request.getMethod()) ? request.getMethod() : "OTHER";
                var logger = LoggerFactory.getLogger(RequestIdFilter.class);
                var event = status >= 500 ? logger.atError() : status >= 400 ? logger.atWarn() : logger.atInfo();
                // Only server route templates: never raw paths, query strings, headers or bodies.
                event.addKeyValue("operation","http_request").addKeyValue("method",method).addKeyValue("route",route)
                        .addKeyValue("status",status).addKeyValue("durationNanos",System.nanoTime()-started).log("HTTP request completed");
            }
            if (previous == null) MDC.remove("requestId"); else MDC.put("requestId",previous);
        }
    }
}
