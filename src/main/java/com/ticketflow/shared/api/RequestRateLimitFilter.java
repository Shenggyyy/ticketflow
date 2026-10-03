package com.ticketflow.shared.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

/** Installed once in the security chain, after JWT verification and before controller work. */
public final class RequestRateLimitFilter extends OncePerRequestFilter {
    private final RateLimitProperties properties;
    private final RequestBudget budget;
    public RequestRateLimitFilter(RateLimitProperties properties) {
        this.properties = properties; this.budget = new RequestBudget(properties.maximumKeys(), System::nanoTime);
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String route = RequestPaths.application(request);
        String key = null; int limit = 0;
        if (request.getMethod().equals("POST") && Set.of("/api/v1/auth/login", "/api/v1/auth/register", "/api/v1/auth/refresh").contains(route)) {
            key = "auth:" + request.getRemoteAddr(); limit = properties.authPerMinute();
        } else if (route.startsWith("/api/v1/") && !Set.of("GET", "HEAD", "OPTIONS", "TRACE").contains(request.getMethod())) {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) { key = "write:" + jwt.getSubject(); limit = properties.writesPerMinute(); }
        }
        int retry = key == null ? 0 : budget.acquire(key, limit);
        if (retry == 0) { chain.doFilter(request, response); return; }
        response.setStatus(429); response.setContentType("application/json"); response.setHeader("Cache-Control", "no-store"); response.setHeader("Retry-After", Integer.toString(retry));
        response.getWriter().write("{\"code\":\"RATE_LIMITED\",\"message\":\"Request budget exhausted; retry after the indicated delay\",\"requestId\":\"" + request.getAttribute("requestId") + "\"}");
    }
}
