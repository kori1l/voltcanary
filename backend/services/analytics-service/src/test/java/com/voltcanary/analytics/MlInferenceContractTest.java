package com.voltcanary.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.analytics.config.AnalyticsDownstreamProperties;
import com.voltcanary.analytics.config.AnalyticsInternalProperties;
import com.voltcanary.analytics.domain.FailureRiskBand;
import com.voltcanary.analytics.domain.MlInferenceRiskLevel;
import com.voltcanary.analytics.domain.MlInferenceStatus;
import com.voltcanary.analytics.domain.RiskDriverDirection;
import com.voltcanary.analytics.ml.MlClient;
import com.voltcanary.common.web.JacksonRestClients;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

class MlInferenceContractTest {

    private static final String ML_BASE_URL = "http://ml-service";
    private static final UUID DEVICE = UUID.randomUUID();
    private final ObjectMapper mapper = new ObjectMapper();

    private AnalyticsDownstreamProperties downstream() {
        var properties = new AnalyticsDownstreamProperties();
        properties.getMlService().setBaseUrl(ML_BASE_URL);
        return properties;
    }

    private ObjectNode reply() {
        var reply = mapper
            .createObjectNode()
            .put("deviceId", DEVICE.toString())
            .put("predictionStatus", "TRAINED_MODEL")
            .put("riskLevel", "MEDIUM")
            .put("modelName", "trained-model")
            .put("modelType", "trained_tabular_anomaly")
            .put("modelVersion", "v1")
            .put("failureRiskBand", "MEDIUM");
        reply
            .putArray("riskDrivers")
            .addObject()
            .put("feature", "power")
            .put("value", 12.0)
            .put("weight", -0.5)
            .put("contribution", -0.0)
            .put("direction", "decreases_risk");
        return reply;
    }

    static Stream<Consumer<ObjectNode>> invalidReplies() {
        return Stream.of(
            value -> value.put("predictionStatus", 1),
            value -> value.put("riskLevel", 0),
            value -> value.put("failureRiskBand", "URGENT"),
            value -> value.put("failureRiskBand", 1),
            value ->
                value
                    .putArray("riskDrivers")
                    .addObject()
                    .put("feature", "power")
                    .put("value", 1.0)
                    .put("weight", 0.5)
                    .put("contribution", 0.5)
                    .put("direction", "raises_risk"),
            value ->
                value
                    .putArray("riskDrivers")
                    .addObject()
                    .put("feature", "power")
                    .put("direction", "model_importance"),
            value -> value.put("modelType", "gradient_boosted_tree"),
            value -> value.remove("modelType"),
            value -> value.put("predictionStatus", "MODEL"),
            value -> value.put("predictionStatus", "TRAINED_MODLE"),
            value -> value.put("riskLevel", "URGENT"),
            value -> value.putNull("predictionStatus"),
            value -> value.remove("riskLevel"),
            value -> value.remove("deviceId"),
            value -> value.put("deviceId", UUID.randomUUID().toString())
        );
    }

    @ParameterizedTest
    @MethodSource("invalidReplies")
    void invalidInferenceRepliesUseExistingUnavailableFallback(Consumer<ObjectNode> mutate) {
        var builder = JacksonRestClients.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var meters = new SimpleMeterRegistry();
        var body = reply();
        mutate.accept(body);
        server
            .expect(requestTo(ML_BASE_URL + "/inference"))
            .andRespond(withSuccess(body.toString(), MediaType.APPLICATION_JSON));
        var client = new MlClient(
            builder,
            builder,
            downstream(),
            new AnalyticsInternalProperties(),
            meters
        );
        assertThat(
            client.requestPrediction(DEVICE, Instant.now(), Map.of("metric", "activePowerW"))
        ).isNull();
        assertThat(meters.get("analytics.ml.inference.failures").counter().count()).isEqualTo(1);
        server.verify();
    }

    @Test
    void validReplyCarriesInferenceEnumsThroughTheActualHttpDecoder() {
        var builder = JacksonRestClients.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server
            .expect(requestTo(ML_BASE_URL + "/inference"))
            .andRespond(withSuccess(reply().toString(), MediaType.APPLICATION_JSON));
        var client = new MlClient(
            builder,
            builder,
            downstream(),
            new AnalyticsInternalProperties(),
            new SimpleMeterRegistry()
        );
        var result = client.requestPrediction(
            DEVICE,
            Instant.now(),
            Map.of("metric", "activePowerW")
        );
        assertThat(result).isNotNull();
        assertThat(result.predictionStatus()).isEqualTo(MlInferenceStatus.TRAINED_MODEL);
        assertThat(result.riskLevel()).isEqualTo(MlInferenceRiskLevel.MEDIUM);
        assertThat(result.failureRiskBand()).isEqualTo(FailureRiskBand.MEDIUM);
        assertThat(result.riskDrivers().getFirst().direction()).isEqualTo(
            RiskDriverDirection.DECREASES_RISK
        );
        assertThat(
            Double.doubleToRawLongBits(result.riskDrivers().getFirst().contribution())
        ).isEqualTo(Double.doubleToRawLongBits(-0.0));
        server.verify();
    }
}
