package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.test.IsolatedTestEnvironment;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class OrganizationSelectionFilterTest {

    private final OrganizationSelectionFilter filter = new OrganizationSelectionFilter(
        IsolatedTestEnvironment.INTERNAL_TOKEN
    );
    private final UUID workspace = UUID.randomUUID();
    private final UUID correlation = UUID.randomUUID();
    private final String proof = UUID.randomUUID().toString();

    @Test
    void correlationRequiresServiceProofAndSelection() throws Exception {
        ReflectionTestUtils.setField(filter, "serviceToken", proof);
        var request = new MockHttpServletRequest("POST", "/devices");
        request.addHeader(OrganizationSelection.HEADER, workspace.toString());
        request.addHeader(OrganizationSelection.AGENT_CORRELATION, correlation.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) ->
                assertThat(OrganizationSelection.agentCorrelation()).isNull()
            );
            request.addHeader(OrganizationSelection.AGENT_PROOF, proof);
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) ->
                assertThat(OrganizationSelection.agentCorrelation()).isEqualTo(correlation)
            );
            assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
            assertThat(OrganizationSelection.agentCorrelation()).isEqualTo(correlation);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void conflictingWorkspaceOrForgedAgentNeverReachesTheHandler() throws Exception {
        var request = new MockHttpServletRequest(
            "GET",
            "/workspaces/" + UUID.randomUUID() + "/devices/query"
        );
        request.addHeader(OrganizationSelection.HEADER, workspace.toString());
        deny(request);
        request.setRequestURI("/devices");
        request.addHeader(OrganizationSelection.AGENT_PROOF, "untrusted");
        deny(request);
    }

    private void deny(MockHttpServletRequest request) throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
            throw new AssertionError();
        });
        assertThat(response.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }
}
