package com.voltcanary.telemetry.service;

import com.voltcanary.telemetry.variable.VariableSeriesQueries;
import com.voltcanary.telemetry.variable.domain.VariableSeriesData.Descriptor;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Stored variable series together with their current state at the device owner. */
@Service
@RequiredArgsConstructor
public class VariableCatalogue {

    private final VariableSources sources;
    private final VariableSeriesQueries queries;

    /** Call after the device has been authorized. */
    public List<Descriptor> descriptors(UUID device) {
        var descriptors = queries.descriptors(device);
        var active = sources.active(device, descriptors);
        return descriptors
            .stream()
            .map(item ->
                item.withEnabled(
                    item.enabled() &&
                        active.contains(
                            new VariableSources.ActiveVariable(
                                item.dataSourceId(),
                                item.variableId()
                            )
                        )
                )
            )
            .toList();
    }
}
