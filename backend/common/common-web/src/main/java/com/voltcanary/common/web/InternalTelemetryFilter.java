package com.voltcanary.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;

/** Protects the explicitly declared, read-only telemetry service contracts. */
public final class InternalTelemetryFilter extends OncePerRequestFilter {

    private static final String ROOT = "/internal/telemetry/";

    /** Reads of many series or devices. They take their selection as a request body. */
    private static final Set<String> BATCH_READS = Set.of(ROOT + "metrics", ROOT + "readings");

    private final String token;

    public InternalTelemetryFilter(String token) {
        this.token = token;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !path(request).startsWith(ROOT);
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain chain
    ) throws ServletException, IOException {
        String supplied = request.getHeader(InternalServiceToken.HEADER);
        if (!isRead(request) || !InternalServiceToken.matches(token, supplied)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean isRead(HttpServletRequest request) {
        return (
            HttpMethod.GET.matches(request.getMethod()) ||
            (HttpMethod.POST.matches(request.getMethod()) && BATCH_READS.contains(path(request)))
        );
    }

    private static String path(HttpServletRequest request) {
        String path = request.getServletPath();
        return path == null || path.isEmpty()
            ? request.getRequestURI().substring(request.getContextPath().length())
            : path;
    }
}
