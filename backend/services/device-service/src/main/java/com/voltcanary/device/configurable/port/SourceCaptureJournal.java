package com.voltcanary.device.configurable.port;

import com.voltcanary.vcl.VclCoverageSearch;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclObservationPage;
import com.voltcanary.vcl.VclObservationRead;
import com.voltcanary.vcl.VclObservationReadiness;
import com.voltcanary.vcl.VclSourceCoverage;
import java.util.UUID;

public interface SourceCaptureJournal {
    VclObservationReadiness read(VclObservationReadiness.Pin pin);
    VclObservationPage page(VclObservationRead request);
    VclSourceCoverage coverage(VclObservationReadiness.Pin pin, UUID proof);

    default UUID findQualifiedCoverage(VclCoverageSearch request) {
        throw new VclException("SOURCE_CAPTURE_UNAVAILABLE", "");
    }
}
