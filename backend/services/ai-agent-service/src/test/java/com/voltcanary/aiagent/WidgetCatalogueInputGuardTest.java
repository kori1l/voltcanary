package com.voltcanary.aiagent;

import static org.junit.jupiter.api.Assertions.*;

import com.voltcanary.aiagent.service.PlanningInputGuard;
import com.voltcanary.common.business.failure.ApplicationFailure;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WidgetCatalogueInputGuardTest {

    private final PlanningInputGuard guard = new PlanningInputGuard();

    private List<Map<String, Object>> catalogue() {
        var properties = new LinkedHashMap<String, Object>();
        for (int i = 0; i < 24; i++) {
            properties.put(
                "option" + i,
                Map.of(
                    "type",
                    List.of("boolean", "null"),
                    "description",
                    "A supported presentation option",
                    "default",
                    false
                )
            );
        }
        var widgets = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < 18; i++) {
            widgets.add(
                Map.of(
                    "type",
                    "widget-" + i,
                    "capabilities",
                    Map.of("settingsSchema", Map.of("type", "object", "properties", properties))
                )
            );
        }
        return widgets;
    }

    @Test
    void fullOwnerCatalogueIsAcceptedButClientLimitsStayUnchanged() {
        var catalogue = catalogue();
        assertDoesNotThrow(() -> guard.inspectWidgetCatalogue(catalogue));
        assertThrows(ApplicationFailure.class, () ->
            guard.inspect(Map.of("dashboardWidgetTypes", catalogue))
        );
        assertThrows(ApplicationFailure.class, () ->
            guard.validate("client message", Map.of("dashboardWidgetTypes", catalogue))
        );
    }

    @Test
    void ownerCatalogueStillRejectsSecretsNonfiniteNumbersAndOversizedInput() {
        assertThrows(ApplicationFailure.class, () ->
            guard.inspectWidgetCatalogue(List.of(Map.of("apiKey", "secret")))
        );
        assertThrows(ApplicationFailure.class, () ->
            guard.inspectWidgetCatalogue(List.of(Map.of("label", "Bearer private-value")))
        );
        assertThrows(ApplicationFailure.class, () ->
            guard.inspectWidgetCatalogue(List.of(Map.of("default", Double.NaN)))
        );
        assertThrows(ApplicationFailure.class, () ->
            guard.inspectWidgetCatalogue(Collections.nCopies(65, Map.of()))
        );
        assertThrows(ApplicationFailure.class, () ->
            guard.inspectWidgetCatalogue(List.of(Map.of("label", "x".repeat(8001))))
        );
    }
}
