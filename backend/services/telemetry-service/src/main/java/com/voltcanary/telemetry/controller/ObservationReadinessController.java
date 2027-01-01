package com.voltcanary.telemetry.controller;

import com.voltcanary.common.web.InternalServiceToken;
import com.voltcanary.telemetry.config.ObservationOwnerProperties;
import com.voltcanary.telemetry.observation.ObservationCaptureUnavailable;
import com.voltcanary.telemetry.observation.ObservationReadiness;
import com.voltcanary.telemetry.observation.ObservationReads;
import com.voltcanary.telemetry.observation.SourcePositionProgress;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationRead;
import com.voltcanary.vcl.VclObservationReadiness;
import java.time.DateTimeException;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ObservationReadinessController {

    private static final String OWNER_UNAVAILABLE_REASON = "CAPTURE_OWNER_UNAVAILABLE";

    private final ObservationReadiness readiness;
    private final String token;
    private final ObservationReads reads;
    private final SourcePositionProgress progress;

    public ObservationReadinessController(
        ObservationReadiness readiness,
        ObservationOwnerProperties properties,
        ObservationReads reads,
        SourcePositionProgress progress
    ) {
        this.readiness = readiness;
        this.token = properties.getServiceToken();
        this.reads = reads;
        this.progress = progress;
    }

    @PostMapping("/internal/observations/source-progress")
    public SourcePositionProgress.Evidence progress(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String actual,
        @RequestParam UUID producerEpoch,
        @RequestBody byte[] body
    ) {
        requireToken(actual);
        VclObservationReadiness.Pin pin;
        try {
            pin = VclObservationReadiness.parsePin(body);
        } catch (VclException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.code());
        }
        try {
            return progress.read(pin, producerEpoch);
        } catch (ObservationCaptureUnavailable unavailable) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                unavailable.code().name()
            );
        }
    }

    @PostMapping("/internal/observations/binding-readiness")
    public VclObservationReadiness read(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String actual,
        @RequestBody byte[] body
    ) {
        requireToken(actual);
        VclObservationReadiness.Pin pin;
        try {
            pin = VclObservationReadiness.parsePin(body);
        } catch (VclException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.code());
        }
        try {
            return readiness.read(pin);
        } catch (ObservationCaptureUnavailable unavailable) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                unavailable.code().name()
            );
        } catch (DataAccessException | VclException unavailable) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                OWNER_UNAVAILABLE_REASON
            );
        }
    }

    @PostMapping("/internal/observations/read")
    public VclObservationPage observations(
        @RequestHeader(value = "X-Internal-Service-Token", required = false) String actual,
        @RequestBody byte[] body
    ) {
        requireToken(actual);
        VclObservationRead request;
        try {
            request = VclObservationRead.parse(body);
        } catch (VclException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.code());
        }
        try {
            return reads.read(request);
        } catch (ObservationCaptureUnavailable unavailable) {
            HttpStatus status = switch (unavailable.code()) {
                case OBSERVATION_READ_CONFLICT -> HttpStatus.CONFLICT;
                case
                    SOURCE_CAPTURE_UNAVAILABLE,
                    OBSERVATION_INTEGRITY_UNAVAILABLE -> HttpStatus.UNPROCESSABLE_CONTENT;
                default -> HttpStatus.SERVICE_UNAVAILABLE;
            };
            throw new ResponseStatusException(
                status,
                status == HttpStatus.SERVICE_UNAVAILABLE
                    ? OWNER_UNAVAILABLE_REASON
                    : unavailable.code().name()
            );
        } catch (DataAccessException | VclException | DateTimeException unavailable) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                OWNER_UNAVAILABLE_REASON
            );
        }
    }

    private void requireToken(String actual) {
        if (!InternalServiceToken.matches(token, actual)) {
            throw new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Internal service token required"
            );
        }
    }
}
