package com.voltcanary.device.commercial;

import java.util.UUID;

/** Removes the device of a finished demo together with its simulator sources. */
public interface DemoDeviceRemoval {
    /** Returns false when the device is no longer a temporary demo or has real sources. */
    boolean retireDemo(UUID account, UUID device, UUID actor);
}
