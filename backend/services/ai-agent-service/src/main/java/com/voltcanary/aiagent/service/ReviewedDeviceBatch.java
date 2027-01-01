package com.voltcanary.aiagent.service;

import static com.voltcanary.common.web.Commercial.BATCH;
import static com.voltcanary.common.web.Commercial.DEMO;

import com.voltcanary.aiagent.model.AgentPlan;
import com.voltcanary.aiagent.model.AgentTool;
import com.voltcanary.common.web.Commercial.Meter;
import com.voltcanary.common.web.Commercial.Phase;
import com.voltcanary.common.web.Commercial.Request;
import com.voltcanary.common.web.CommercialClient;
import com.voltcanary.common.web.OrganizationSelection;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class ReviewedDeviceBatch {

    private ReviewedDeviceBatch() {}

    static UUID reserve(CommercialClient client, UUID account, AgentPlan plan, String digest) {
        long devices = plan
            .actions()
            .stream()
            .filter(
                a -> a.tool() == AgentTool.CREATE_DEVICE || a.tool() == AgentTool.CREATE_DEMO_DEVICE
            )
            .count();
        if (devices < DeviceGroup.MINIMUM_ROWS) {
            return null;
        }
        var request = new Request(account, plan.id(), Meter.DEVICE, devices, 0, 0, digest);
        var permit = client.require(request);
        if (permit.phase() != Phase.RESERVED) {
            throw CommercialClient.conflict(Meter.DEVICE);
        }
        return plan.id();
    }

    public static void bind(UUID id) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            attrs.getRequest().setAttribute(BATCH, id);
        } else if (id != null) {
            throw CommercialClient.conflict(Meter.DEVICE);
        }
    }

    public static void forward(HttpHeaders headers, String proof) {
        if (
            RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs &&
            attrs.getRequest().getAttribute(BATCH) instanceof UUID id
        ) {
            headers.set(BATCH, id.toString());
        }
        if (headers.containsHeader(BATCH) || headers.containsHeader(DEMO)) {
            headers.set(OrganizationSelection.AGENT_PROOF, proof);
        }
    }
}
