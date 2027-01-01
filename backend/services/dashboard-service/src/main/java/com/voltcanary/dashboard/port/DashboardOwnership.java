package com.voltcanary.dashboard.port;

import com.voltcanary.dashboard.domain.DashboardActor;
import java.util.Set;
import java.util.UUID;

/** No raw business values cross the ownership boundary. */
public interface DashboardOwnership {
    DashboardActor resolveReadOnly(String authorization);
    DashboardActor resolve(String authorization);

    /** The part of the devices that the actor may read; one request for the whole set. */
    Set<UUID> readableDevices(String authorization, Set<UUID> deviceIds, DashboardActor actor);

    /** The part of the locations that the actor may read; one request for the whole set. */
    Set<UUID> readableLocations(String authorization, Set<UUID> locationIds, DashboardActor actor);
}
