package com.voltcanary.telemetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.voltcanary.telemetry.config.ObservationOwnerProperties;
import com.voltcanary.telemetry.controller.SourceCoverageController;
import com.voltcanary.telemetry.observation.SourceCoverageAttestations;
import com.voltcanary.vcl.VclCaptureCoverageReason;
import com.voltcanary.vcl.VclSourceCoverage;
import com.voltcanary.vcl.VclSourceCoverageReason;
import com.voltcanary.vcl.VclSourceCoverageStatus;
import com.voltcanary.vcl.VclSourceEventTimeBasis;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SourceCoverageHttpContractTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final SourceCoverageAttestations owner = mock(SourceCoverageAttestations.class);

    @ParameterizedTest
    @ValueSource(
        strings = {
            "0",
            "true",
            "null",
            "[]",
            "{}",
            "\"0\"",
            "\"UNQUALIFIED\"",
            "\"SOURCE_EVENT_TIME_V2\"",
        }
    )
    void malformedBasisFailsActualHttpBindingBeforeOwnerEffects(String value) throws Exception {
        var body = proof();
        body.set("eventTimeBasis", mapper.readTree(value));
        var response = mvc()
            .perform(
                post("/internal/observations/source-coverage")
                    .header("X-Coverage-Attestor-Token", "attestor")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.toString())
            )
            .andReturn()
            .getResponse();
        assertEquals(400, response.getStatus());
        verifyNoInteractions(owner);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void explicitBasisAndUnsignedProofRemainDistinctAtTheActualHttpBoundary(
        boolean qualified
    ) throws Exception {
        var body = proof();
        if (qualified) {
            body.put("eventTimeBasis", "SOURCE_EVENT_TIME_V1");
        }
        when(owner.attest(any(), any())).thenReturn(
            new SourceCoverageAttestations.Result(
                UUID.fromString(body.path("proofId").asText()),
                null,
                UUID.fromString(body.at("/pin/snapshotId").asText()),
                VclSourceCoverageStatus.UNKNOWN,
                VclSourceCoverageReason.PROOF_UNAVAILABLE,
                null,
                null,
                null
            )
        );
        var response = mvc()
            .perform(
                post("/internal/observations/source-coverage")
                    .header("X-Coverage-Attestor-Token", "attestor")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.toString())
            )
            .andReturn()
            .getResponse();
        assertEquals(200, response.getStatus());
        var supplied = ArgumentCaptor.forClass(SourceCoverageAttestations.Proof.class);
        verify(owner).attest(any(), supplied.capture());
        assertEquals(
            qualified ? VclSourceEventTimeBasis.SOURCE_EVENT_TIME_V1 : null,
            supplied.getValue().eventTimeBasis()
        );
        assertEquals(
            VclCaptureCoverageReason.PROOF_UNAVAILABLE,
            VclSourceCoverage.parse(response.getContentAsByteArray()).reason()
        );
    }

    private MockMvc mvc() {
        var properties = new ObservationOwnerProperties();
        properties.setServiceToken("internal");
        properties.setCoverageAttestorToken("attestor");
        return MockMvcBuilders.standaloneSetup(new SourceCoverageController(owner, properties))
            .setMessageConverters(
                new ByteArrayHttpMessageConverter(),
                new MappingJackson2HttpMessageConverter(mapper)
            )
            .build();
    }

    private ObjectNode proof() {
        var body = mapper
            .createObjectNode()
            .put("proofId", UUID.randomUUID().toString())
            .put("inputGeneration", UUID.randomUUID().toString())
            .put("producerEpoch", UUID.randomUUID().toString())
            .put("throughSequence", "7")
            .put("from", "2026-11-01T00:00:00Z")
            .put("until", "2026-11-01T01:00:00Z");
        body.putObject("pin")
            .put("bindingId", UUID.randomUUID().toString())
            .put("accountId", UUID.randomUUID().toString())
            .put("deviceId", UUID.randomUUID().toString())
            .put("externalSourceId", "source")
            .put("schemaRevision", 1)
            .put("snapshotId", UUID.randomUUID().toString())
            .put("definitionDigest", "a".repeat(64));
        return body;
    }
}
