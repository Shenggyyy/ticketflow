package com.ticketflow.shared.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.util.UrlPathHelper;

/** Match the decoded application path used by MVC, rather than a raw encoded URI. */
public final class RequestPaths {
    private RequestPaths() { }
    public static String application(HttpServletRequest request) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(request);
    }
}
