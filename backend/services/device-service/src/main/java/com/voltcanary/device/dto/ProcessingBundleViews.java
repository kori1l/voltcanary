package com.voltcanary.device.dto;

import com.voltcanary.device.domain.SourceVariable;
import java.util.List;
import java.util.UUID;

public final class ProcessingBundleViews {

    private ProcessingBundleViews() {}

    public record RuntimeRequest(UUID deviceId, List<SourceVariable> targets) {}
}
