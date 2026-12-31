package com.voltcanary.aiagent.port;

import java.util.Map;

/** Reviewed source provisioning; implementations own fixed provider-specific destinations. */
public interface DeviceIntegration {
    /** External identifier of the Helsinki vehicle feed. */
    String HSL_PROVIDER = "HSL_HFP";
    /** Code of the device type that a vehicle feed can be connected to. */
    String VEHICLE_TYPE = "VEHICLE";

    String provider();
    void prepare(Map<String, Object> intent, String authorization, String creationKey);
    Map<String, Object> connect(
        String deviceId,
        Map<String, Object> intent,
        String authorization,
        String creationKey
    );
    Map<?, ?> status(String deviceId, String authorization);
}
