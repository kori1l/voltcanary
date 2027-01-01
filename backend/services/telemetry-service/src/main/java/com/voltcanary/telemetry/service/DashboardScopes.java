package com.voltcanary.telemetry.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.web.DashboardOwnerReadRequest;
import java.util.List;
import java.util.UUID;

/** Current access of a dashboard reader to the devices of one read. */
public interface DashboardScopes {
    /** Devices of the request that the reader may still read. */
    List<UUID> authorize(String token, String authorization, DashboardOwnerReadRequest request);

    /** The same check, answered with the owner's fresh description of the scope. */
    JsonNode renewedScope(String token, String authorization, DashboardOwnerReadRequest request);
}
