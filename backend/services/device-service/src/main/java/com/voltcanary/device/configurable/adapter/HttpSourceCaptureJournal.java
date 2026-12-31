package com.voltcanary.device.configurable.adapter;

import com.voltcanary.common.web.ConfigurableOwnerReads;
import com.voltcanary.common.web.JacksonRestClients;
import com.voltcanary.device.configurable.domain.PlainJson;
import com.voltcanary.device.configurable.port.SourceCaptureJournal;
import com.voltcanary.vcl.VclCoverageSearch;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationRead;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceCoverage;
import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class HttpSourceCaptureJournal implements SourceCaptureJournal {

    private final ConfigurableOwnerReads reads;
    private final SourceCaptureProperties properties;

    public HttpSourceCaptureJournal(SourceCaptureProperties properties) {
        this.properties = properties;
        reads = new ConfigurableOwnerReads(
            JacksonRestClients.builder(),
            properties.getTelemetryServiceBaseUrl(),
            properties.getTimeout()
        );
    }

    @Override
    public VclObservationReadiness read(VclObservationReadiness.Pin pin) {
        try {
            byte[] request = PlainJson.MAPPER.writeValueAsBytes(pin);
            var value = VclObservationReadiness.parse(
                reads.observationReadiness(
                    properties.getInternalServiceToken(),
                    request,
                    System.nanoTime() + Duration.ofSeconds(10).toNanos()
                )
            );
            if (!pin.equals(value.pin())) {
                throw new VclException("OWNER_SNAPSHOT_INVALID", "");
            }
            return value;
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        } catch (IOException failure) {
            throw new VclException("CAPTURE_OWNER_UNAVAILABLE", "");
        }
    }

    @Override
    public VclObservationPage page(VclObservationRead request) {
        try {
            var value = VclObservationPage.parse(
                reads.observations(
                    properties.getInternalServiceToken(),
                    request.bytes(),
                    System.nanoTime() + Duration.ofSeconds(10).toNanos()
                )
            );
            if (!request.equals(value.request())) {
                throw new VclException("OWNER_SNAPSHOT_INVALID", "");
            }
            return value;
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        }
    }

    @Override
    public VclSourceCoverage coverage(VclObservationReadiness.Pin pin, UUID proof) {
        try {
            return VclSourceCoverage.parse(
                reads.observationCoverage(
                    properties.getInternalServiceToken(),
                    proof,
                    PlainJson.MAPPER.writeValueAsBytes(pin),
                    System.nanoTime() + Duration.ofSeconds(10).toNanos()
                )
            );
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        } catch (IOException failure) {
            throw new VclException("CAPTURE_OWNER_UNAVAILABLE", "");
        }
    }

    @Override
    public UUID findQualifiedCoverage(VclCoverageSearch request) {
        try {
            return VclCoverageSearch.parseResult(
                reads.observationCoverageSearch(
                    properties.getInternalServiceToken(),
                    request.bytes(),
                    System.nanoTime() + Duration.ofSeconds(10).toNanos()
                )
            );
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        }
    }
}
