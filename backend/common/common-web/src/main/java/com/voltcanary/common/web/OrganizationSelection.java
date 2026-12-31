package com.voltcanary.common.web;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

/** A client-selected workspace is a request for authorization, never a trusted account. */
public final class OrganizationSelection {

    public static final String HEADER = "X-Organization-Workspace";

    public static final String AGENT_CORRELATION = "X-Organization-Agent-Request";
    public static final String AGENT_PROOF = "X-Organization-Agent-Proof";

    private OrganizationSelection() {}

    public static UUID agentCorrelation() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            Object value = attrs.getRequest().getAttribute(AGENT_CORRELATION);
            if (value instanceof UUID id) {
                return id;
            }
        }
        return null;
    }

    public static UUID current() {
        if (
            !(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)
        ) {
            return null;
        }
        return parse(Collections.list(attrs.getRequest().getHeaders(HEADER)));
    }

    public static UUID from(HttpHeaders headers) {
        return parse(headers.get(HEADER));
    }

    static UUID parse(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        if (values.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String raw = values.getFirst();
        try {
            UUID workspace = UUID.fromString(raw);
            if (workspace.toString().equalsIgnoreCase(raw)) {
                return workspace;
            }
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
}
