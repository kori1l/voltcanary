package com.voltcanary.dashboard.domain;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.voltcanary.common.business.dashboard.DashboardDataFamily;
import com.voltcanary.common.web.DashboardDataFamilyJsonDeserializer;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Exact metadata identities, independent of samples and opaque AI references. */
public final class DashboardDataChoices {

    private DashboardDataChoices() {}

    public record View(
        String widgetType,
        int typeVersion,
        CapabilityPurpose purpose,
        List<String> visualizations,
        List<String> reducers,
        CapabilityReadiness readiness,
        List<String> requirements
    ) {
        public View {
            Objects.requireNonNull(purpose, "Capability purpose is required");
            Objects.requireNonNull(readiness, "Capability readiness is required");
        }
    }

    public record Choice(
        String choiceId,
        UUID deviceId,
        UUID sourceId,
        String externalSourceId,
        @JsonDeserialize(using = DashboardDataFamilyJsonDeserializer.class)
        DashboardDataFamily family,
        String key,
        String label,
        CapabilityValueType valueType,
        String unit,
        CapabilityObservationState currentStatus,
        CapabilitySourceFreshness sourceFreshness,
        CapabilityHistoryState historyStatus,
        Instant recordedAt,
        List<View> views
    ) {
        public Choice {
            Objects.requireNonNull(family, "Data family is required");
            Objects.requireNonNull(valueType, "Capability value type is required");
            Objects.requireNonNull(currentStatus, "Observation state is required");
            Objects.requireNonNull(sourceFreshness, "Source freshness is required");
            Objects.requireNonNull(historyStatus, "History evidence state is required");
        }
    }

    public record Diagnostic(
        CapabilityDiagnosticCode code,
        UUID deviceId,
        String key,
        List<String> choiceIds,
        String message
    ) {}

    public record Resolution(
        int descriptorVersion,
        String snapshotId,
        List<Choice> choices,
        List<Diagnostic> diagnostics
    ) {}
}
