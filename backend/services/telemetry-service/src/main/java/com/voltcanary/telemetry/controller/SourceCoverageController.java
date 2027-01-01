package com.voltcanary.telemetry.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.telemetry.config.ObservationOwnerProperties;
import com.voltcanary.telemetry.observation.ObservationCaptureUnavailable;
import com.voltcanary.telemetry.observation.SourceCoverageAttestations;
import com.voltcanary.telemetry.observation.SourceCoverageStatement;
import com.voltcanary.vcl.VclCoverageSearch;
import com.voltcanary.vcl.VclObservationReadiness;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/observations/source-coverage")
@RequiredArgsConstructor
public class SourceCoverageController {

    private final SourceCoverageAttestations coverage;
    private final ObservationOwnerProperties properties;

    @PostMapping
    public SourceCoverageAttestations.Result attest(
        @RequestHeader(value = "X-Coverage-Attestor-Token", required = false) String token,
        @RequestBody byte[] body
    ) {
        String expected = properties.getCoverageAttestorToken();
        if (expected.equals(properties.getServiceToken())) {
            unauthorized();
        }
        requireToken(expected, token);
        SourceCoverageStatement statement;
        try {
            statement = SourceCoverageStatement.parse(body);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "SOURCE_COVERAGE_PROOF_INVALID"
            );
        }
        try {
            return coverage.attest(statement.pin(), statement.proof());
        } catch (ObservationCaptureUnavailable unavailable) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, unavailable.code().name());
        } catch (DuplicateKeyException conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "SOURCE_COVERAGE_CONFLICT");
        }
    }

    @PostMapping("/{proofId}/read")
    public SourceCoverageAttestations.Result read(
        @PathVariable UUID proofId,
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
        @RequestBody byte[] body
    ) {
        requireToken(properties.getServiceToken(), token);
        VclObservationReadiness.Pin pin;
        try {
            pin = VclObservationReadiness.parsePin(body);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "SOURCE_COVERAGE_PROOF_INVALID"
            );
        }
        return coverage.read(pin, proofId);
    }

    @PostMapping("/find")
    public JsonNode find(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String token,
        @RequestBody byte[] body
    ) {
        requireToken(properties.getServiceToken(), token);
        var id = coverage.findQualified(VclCoverageSearch.parse(body));
        var result = JsonNodeFactory.instance.objectNode();
        if (id == null) {
            result.putNull("proofId");
        } else {
            result.put("proofId", id.toString());
        }
        return result;
    }

    private static void requireToken(String expected, String actual) {
        if (!InternalServiceToken.matches(expected, actual)) {
            unauthorized();
        }
    }

    private static void unauthorized() {
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
}
