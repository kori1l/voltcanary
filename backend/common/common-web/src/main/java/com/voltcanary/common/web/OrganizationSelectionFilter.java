package com.voltcanary.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

/** A selected company must never silently fall back to a personal-only handler. */
public final class OrganizationSelectionFilter extends OncePerRequestFilter {

    private static final String ID = "[0-9a-fA-F-]{36}";
    private static final Pattern SCOPED = Pattern.compile(
        "/(?:telemetry/|analytics/|alerts/)?workspaces/(" + ID + ")(/.*)?"
    );
    private static final Pattern SUPPORTED = Pattern.compile(
        "/(?:accounts/current(?:/scope|/usage)?|device-types|locations(?:/" +
            ID +
            ")?|" +
            "devices(?:/export[.]csv|/imports/csv|/deletions|/" +
            ID +
            "(?:/enable|/disable|/decommission|/deletion|/data-sources(?:/imports/csv|/export[.]csv|/" +
            ID +
            "(?:/token(?:/revoke)?)?)?)?)?|" +
            "telemetry/devices/" +
            ID +
            "/(?:readings(?:/export|/envelope)?|quality|latest|metrics)|" +
            "dashboards(?:/.*)?|dashboard-preferences/me|dashboard-templates(?:/.*)?|dashboard-widget-types|" +
            "alert-rules(?:/organization-audit|/effective|/test|/" +
            ID +
            "(?:/enable|/disable)?)?|" +
            "alerts/notification-(?:channels|preferences)(?:/.*)?|" +
            "ai-agent/(?:conversations|plans|orchestrations|orchestration|dashboard-tasks|device-setups|tools)(?:/.*)?)"
    );

    private final String serviceToken;

    public OrganizationSelectionFilter(@Value("${INTERNAL_SERVICE_TOKEN}") String serviceToken) {
        this.serviceToken = serviceToken;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain chain
    ) throws IOException, ServletException {
        UUID selected;
        try {
            selected = OrganizationSelection.parse(
                Collections.list(request.getHeaders(OrganizationSelection.HEADER))
            );
        } catch (ResponseStatusException invalid) {
            response.sendError(invalid.getStatusCode().value());
            return;
        }
        if (selected != null) {
            String proof = request.getHeader(OrganizationSelection.AGENT_PROOF);
            if (proof != null) {
                if (!InternalServiceToken.matches(serviceToken, proof)) {
                    response.sendError(HttpServletResponse.SC_FORBIDDEN);
                    return;
                }
                try {
                    request.setAttribute(
                        OrganizationSelection.AGENT_CORRELATION,
                        UUID.fromString(request.getHeader(OrganizationSelection.AGENT_CORRELATION))
                    );
                } catch (IllegalArgumentException | NullPointerException invalid) {
                    response.sendError(HttpServletResponse.SC_BAD_REQUEST);
                    return;
                }
            }
            String path = request.getRequestURI().substring(request.getContextPath().length());
            var scoped = SCOPED.matcher(path);
            boolean matches =
                scoped.matches() && selected.toString().equalsIgnoreCase(scoped.group(1));
            if (!matches && !SUPPORTED.matcher(path).matches()) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
