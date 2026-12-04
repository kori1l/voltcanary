package com.voltcanary.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.voltcanary.telemetry.config.ObservationOwnerProperties;
import com.voltcanary.telemetry.controller.ObservationReadinessController;
import com.voltcanary.telemetry.observation.ObservationCaptureUnavailable;
import com.voltcanary.telemetry.observation.ObservationFailureCode;
import com.voltcanary.telemetry.observation.ObservationReadiness;
import com.voltcanary.telemetry.observation.ObservationReads;
import com.voltcanary.telemetry.observation.SourcePositionProgress;
import com.voltcanary.vcl.VclObservationRead;
import com.voltcanary.vcl.VclObservationReadiness;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ObservationFailureHttpContractTest {

    @ParameterizedTest
    @CsvSource({
        "OBSERVATION_READ_CONFLICT,409,OBSERVATION_READ_CONFLICT",
        "SOURCE_CAPTURE_UNAVAILABLE,422,SOURCE_CAPTURE_UNAVAILABLE",
        "OBSERVATION_INTEGRITY_UNAVAILABLE,422,OBSERVATION_INTEGRITY_UNAVAILABLE",
        "OBSERVATION_JOURNAL_CORRUPT,503,CAPTURE_OWNER_UNAVAILABLE",
    })
    void controllerMapsTypedFailuresAndPreservesSanitizedOwnerResponse(
        String code,
        int status,
        String reason
    ) throws Exception {
        var reads = mock(ObservationReads.class);
        when(reads.read(any())).thenThrow(
            new ObservationCaptureUnavailable(ObservationFailureCode.valueOf(code))
        );
        var properties = new ObservationOwnerProperties();
        properties.setServiceToken("test-token");
        var controller = new ObservationReadinessController(
            mock(ObservationReadiness.class),
            properties,
            reads,
            mock(SourcePositionProgress.class)
        );
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var pin = new VclObservationReadiness.Pin(
            UUID.randomUUID(),
            UUID.randomUUID(),
            UUID.randomUUID(),
            "source",
            1,
            UUID.randomUUID(),
            "a".repeat(64)
        );
        var request = new VclObservationRead(pin, UUID.randomUUID(), "0", "1", 1);
        var response = mvc
            .perform(
                post("/internal/observations/read")
                    .header("X-Internal-Service-Token", "test-token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(request.bytes())
            )
            .andReturn()
            .getResponse();
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getErrorMessage()).isEqualTo(reason);
        verify(reads).read(request);
    }
}
