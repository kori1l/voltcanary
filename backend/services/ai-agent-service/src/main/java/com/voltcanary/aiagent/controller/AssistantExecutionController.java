package com.voltcanary.aiagent.controller;

import com.voltcanary.aiagent.dto.ExecutePlanRequest;
import com.voltcanary.aiagent.dto.ExecutePlanResponse;
import com.voltcanary.aiagent.security.JwtIdentityService;
import com.voltcanary.aiagent.service.ReviewedPlanExecution;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/ai-agent/plans")
@RequiredArgsConstructor
public class AssistantExecutionController {

    private final JwtIdentityService identity;
    private final ReviewedPlanExecution executions;

    @PostMapping("/{planId}/execute")
    public ExecutePlanResponse execute(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("planId") UUID planId,
        @Valid @RequestBody ExecutePlanRequest request
    ) {
        return executions.execute(
            identity.parseBearerToken(authorization),
            planId,
            request,
            authorization
        );
    }
}
