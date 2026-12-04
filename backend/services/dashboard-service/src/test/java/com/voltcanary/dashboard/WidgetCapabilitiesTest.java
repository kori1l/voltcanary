package com.voltcanary.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.dashboard.domain.CapabilityValueType;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.WidgetCapabilities;
import com.voltcanary.dashboard.query.WidgetManifests;
import org.junit.jupiter.api.Test;

class WidgetCapabilitiesTest {

    @Test
    void translationMetadataDoesNotChangeSchemasOrDescriptorHashesAcrossRequestLocales() throws Exception {
        var original = org.springframework.context.i18n.LocaleContextHolder.getLocaleContext();
        try {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(
                java.util.Locale.ENGLISH
            );
            var english = mapper.valueToTree(WidgetCapabilities.forType("vehicle-map"));
            var englishSchema = mapper.valueToTree(
                WidgetCapabilities.forType("vehicle-map").settingsSchema()
            );
            org.springframework.context.i18n.LocaleContextHolder.setLocale(
                java.util.Locale.forLanguageTag("ru")
            );
            var russian = mapper.valueToTree(WidgetCapabilities.forType("vehicle-map"));
            assertThat(russian).isEqualTo(english);
            var russianSchema = mapper.valueToTree(
                WidgetCapabilities.forType("vehicle-map").settingsSchema()
            );
            assertThat(russianSchema).isEqualTo(englishSchema);
            assertThat(englishSchema.at("/properties/showTitle/description").asText()).isEqualTo(
                "Show panel title"
            );
            assertThat(englishSchema.at("/properties/mapFields/items/pattern").asText()).isEqualTo(
                "^[A-Za-z][A-Za-z0-9_.]{0,99}$"
            );
            assertThat(
                java.security.MessageDigest.getInstance("SHA-256").digest(
                    mapper.writeValueAsBytes(russian)
                )
            ).isEqualTo(
                java.security.MessageDigest.getInstance("SHA-256").digest(
                    mapper.writeValueAsBytes(english)
                )
            );
            for (var manifest : new WidgetManifests().all()) {
                for (var setting : manifest.capabilities().settings()) {
                    assertThat(setting.labelKey()).startsWith("dashboards.widgetSettings.");
                    assertThat(setting.groupKey()).startsWith("dashboards.widgetSettingGroups.");
                    assertThat(setting.choices()).allSatisfy(choice ->
                        assertThat(choice.labelKey()).isNotBlank()
                    );
                }
            }
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.setLocaleContext(original);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "BOOLEAN,GENERAL",
        "AUTO_BOOLEAN,APPEARANCE",
        "TEXT,APPEARANCE",
        "SELECT,APPEARANCE",
        "FIELD_SET,APPEARANCE",
    })
    void typedSettingMetadataKeepsWireNames(String type, String section) throws Exception {
        var input = mapper.readTree(
            "{\"key\":\"fixture\",\"type\":\"" + type + "\",\"section\":\"" + section + "\"}"
        );
        var setting = mapper.treeToValue(input, WidgetCapabilities.Setting.class);
        var output = mapper.valueToTree(setting);
        assertThat(output.path("type")).isEqualTo(input.path("type"));
        assertThat(output.path("section")).isEqualTo(input.path("section"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
        strings = { "0", "1", "true", "null", "\"0\"", "\"UNKNOWN\"", "\"boolean\"" }
    )
    void malformedSettingDiscriminatorsCannotBecomeTypedMetadata(String value) {
        for (String field : new String[] { "type", "section" }) {
            String counterpart = field.equals("type")
                ? "\"section\":\"GENERAL\""
                : "\"type\":\"BOOLEAN\"";
            assertThatThrownBy(() ->
                mapper.readValue(
                    "{\"" + field + "\":" + value + "," + counterpart + "}",
                    WidgetCapabilities.Setting.class
                )
            ).isInstanceOf(com.fasterxml.jackson.databind.JsonMappingException.class);
        }
    }

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void catalogueDescriptionsAndSchemasCoverEveryOwnedSetting() throws Exception {
        for (var manifest : new WidgetManifests().all()) {
            assertThat(manifest.description()).isNotBlank();
            var capabilities = mapper.valueToTree(manifest.capabilities());
            var schema = capabilities.path("settingsSchema");
            assertThat(schema.path("properties").size()).isEqualTo(
                manifest.capabilities().settings().size()
            );
            for (var setting : manifest.capabilities().settings()) {
                assertThat(
                    schema.at("/properties/" + setting.key() + "/description").asText()
                ).isEqualTo(setting.label());
                var settings = mapper.createObjectNode();
                settings.set(setting.key(), mapper.valueToTree(setting.defaultValue()));
                WidgetCapabilities.validate(manifest.type(), settings, true);
            }
        }
        var mapSchema = mapper.valueToTree(
            WidgetCapabilities.forType("vehicle-map").settingsSchema()
        );
        assertThat(mapSchema.at("/properties/mapFields/maxItems").asInt()).isEqualTo(50);
        var compact = mapper.valueToTree(
            WidgetCapabilities.forType("latest-value").settingsSchema()
        );
        assertThat(compact.at("/properties/compact/type").toString()).contains("boolean", "null");
        assertThat(compact.at("/properties/compact/enum").isMissingNode()).isTrue();
    }

    @Test
    void everyWidgetUsesTheSameGeneralHeaderAndEvidenceSettings() {
        for (var manifest : new WidgetManifests().all()) {
            var general = manifest
                .capabilities()
                .settings()
                .stream()
                .filter(
                    setting ->
                        setting.section() ==
                        com.voltcanary.dashboard.domain.WidgetSettingSection.GENERAL
                )
                .toList();
            assertThat(general)
                .extracting(WidgetCapabilities.Setting::key)
                .containsExactly("showTitle", "showDetails");
            assertThat(manifest.capabilities().visualizations()).isEqualTo(
                manifest.visualizations()
            );
        }
    }

    @Test
    void validatesActualTypeSpecificSettingsAndDoesNotTreatFalseAsMissing() throws Exception {
        WidgetCapabilities.validate(
            "vehicle-map",
            mapper.readTree("{\"showTitle\":false,\"showMapNotices\":false}"),
            true
        );
        assertThatThrownBy(() ->
            WidgetCapabilities.validate(
                "latest-value",
                mapper.readTree("{\"showMapNotices\":false}"),
                true
            )
        ).isInstanceOf(DashboardFailure.class);
        assertThatThrownBy(() ->
            WidgetCapabilities.validate(
                "vehicle-map",
                mapper.readTree("{\"showTitle\":\"false\"}"),
                true
            )
        ).isInstanceOf(DashboardFailure.class);
        assertThatThrownBy(() ->
            WidgetCapabilities.validate(
                "prediction-evidence",
                mapper.readTree("{\"predictionSort\":\"MADE_UP\"}"),
                true
            )
        ).isInstanceOf(DashboardFailure.class);
        WidgetCapabilities.validate(
            "vehicle-map",
            mapper.readTree("{\"historicalClientSetting\":true}"),
            false
        );
    }

    @Test
    void historyGraphsRejectTextCapabilitiesWhileObservationListsRetainThem() {
        var descriptor = WidgetCapabilities.forType("vehicle-timeline");
        assertThat(descriptor.visualizationValueTypes().get("line")).containsExactly(
            CapabilityValueType.NUMBER,
            CapabilityValueType.BOOLEAN
        );
        assertThat(descriptor.visualizationValueTypes().get("list")).contains(
            CapabilityValueType.STRING
        );
        assertThat(descriptor.binding().maxDevices()).isEqualTo(1);
    }
}
