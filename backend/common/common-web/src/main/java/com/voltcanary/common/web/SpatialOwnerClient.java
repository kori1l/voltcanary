package com.voltcanary.common.web;

import static com.voltcanary.common.web.ConfigurableOwnerReads.MAX_BYTES;

import java.util.UUID;

final class SpatialOwnerClient extends OwnerRevisionClient {

    SpatialOwnerClient(BoundedOwnerTransport transport) {
        super(transport);
    }

    public byte[] circleRevision(String authorization, UUID id, long revision, long deadline) {
        return read(
            authorization,
            "/data/spatial-features/{id}/circle?revision={revision}",
            id,
            revision,
            deadline,
            "SPATIAL_CIRCLE"
        );
    }

    public byte[] workerCircleRevision(String assertion, UUID id, long revision, long deadline) {
        return workerCircleRevision(assertion, id, revision, deadline, false);
    }

    public byte[] workerCircleRevision(
        String assertion,
        UUID id,
        long revision,
        long deadline,
        boolean requireCurrent
    ) {
        return workerRevision(
            assertion,
            id,
            revision,
            deadline,
            "/internal/vcl/spatial-features/{id}/circle?revision={revision}" +
                (requireCurrent ? "&current=true" : ""),
            "SPATIAL_FEATURE"
        );
    }
}
