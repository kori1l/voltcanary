package com.voltcanary.common.web;

import java.util.EnumMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Revision targets keep user and worker conflict semantics explicit. */
enum OwnerRevisionKind {
    AUTOMATION_GRANT(
        OwnerReadFailureCode.AUTOMATION_GRANT_UNAVAILABLE,
        OwnerReadFailureCode.AUTOMATION_GRANT_OWNER_UNAVAILABLE,
        Map.of()
    ),
    DATASET(
        OwnerReadFailureCode.DATASET_UNAVAILABLE,
        OwnerReadFailureCode.DATASET_OWNER_UNAVAILABLE,
        Map.of()
    ),
    EVIDENCE_POLICY(
        OwnerReadFailureCode.EVIDENCE_POLICY_UNAVAILABLE,
        OwnerReadFailureCode.EVIDENCE_POLICY_OWNER_UNAVAILABLE,
        Map.of()
    ),
    RULE_CUTOVER_REVIEW(
        OwnerReadFailureCode.RULE_CUTOVER_REVIEW_UNAVAILABLE,
        OwnerReadFailureCode.RULE_CUTOVER_REVIEW_OWNER_UNAVAILABLE,
        Map.of()
    ),
    RULE_PAUSE_REVIEW(
        OwnerReadFailureCode.RULE_PAUSE_REVIEW_UNAVAILABLE,
        OwnerReadFailureCode.RULE_PAUSE_REVIEW_OWNER_UNAVAILABLE,
        Map.of()
    ),
    SOURCE_BINDING(
        OwnerReadFailureCode.SOURCE_BINDING_UNAVAILABLE,
        OwnerReadFailureCode.SOURCE_BINDING_OWNER_UNAVAILABLE,
        Map.of()
    ),
    SOURCE_CAPTURE(
        OwnerReadFailureCode.SOURCE_CAPTURE_UNAVAILABLE,
        OwnerReadFailureCode.SOURCE_CAPTURE_OWNER_UNAVAILABLE,
        Map.of(HttpStatus.CONFLICT, OwnerReadFailureCode.METADATA_SNAPSHOT_CHANGED)
    ),
    SPATIAL_CIRCLE(
        OwnerReadFailureCode.SPATIAL_CIRCLE_UNAVAILABLE,
        OwnerReadFailureCode.SPATIAL_CIRCLE_OWNER_UNAVAILABLE,
        Map.of()
    ),
    SPATIAL_FEATURE(
        OwnerReadFailureCode.SPATIAL_FEATURE_UNAVAILABLE,
        OwnerReadFailureCode.SPATIAL_FEATURE_OWNER_UNAVAILABLE,
        Map.of()
    );

    final OwnerReadFailureCode ownerUnavailable;
    final OwnerResponsePolicy userResponse;
    final OwnerResponsePolicy workerResponse;

    OwnerRevisionKind(
        OwnerReadFailureCode unavailable,
        OwnerReadFailureCode ownerUnavailable,
        Map<HttpStatus, OwnerReadFailureCode> userFailures
    ) {
        this.ownerUnavailable = ownerUnavailable;
        var failures = new EnumMap<HttpStatus, OwnerReadFailureCode>(HttpStatus.class);
        failures.put(HttpStatus.UNAUTHORIZED, OwnerReadFailureCode.OWNER_ACCESS_REVOKED);
        failures.put(HttpStatus.FORBIDDEN, OwnerReadFailureCode.OWNER_ACCESS_REVOKED);
        failures.put(HttpStatus.NOT_FOUND, unavailable);
        failures.putAll(userFailures);
        userResponse = new OwnerResponsePolicy(ownerUnavailable, failures);
        failures.put(HttpStatus.CONFLICT, OwnerReadFailureCode.METADATA_SNAPSHOT_CHANGED);
        workerResponse = new OwnerResponsePolicy(ownerUnavailable, failures);
    }
}
