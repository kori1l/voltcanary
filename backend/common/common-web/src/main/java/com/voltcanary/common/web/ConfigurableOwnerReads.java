package com.voltcanary.common.web;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import org.springframework.web.client.RestClient;

/** Fixed read routes only; no model-supplied URL, automatic redirect, credential storage or mutation. */
public final class ConfigurableOwnerReads {

    public static final int MAX_RESPONSE_BYTES = 1_048_576;
    public static final int MAX_READ_REQUEST_BYTES = 1_048_576;

    public static final class Failure extends RuntimeException {

        private final OwnerReadFailureCode code;

        Failure(OwnerReadFailureCode code) {
            super(Objects.requireNonNull(code).name());
            this.code = code;
        }

        public OwnerReadFailureCode code() {
            return code;
        }
    }

    private final DatasetOwnerClient datasetOwnerClient;
    private final SpatialOwnerClient spatialOwnerClient;
    private final SourceCaptureOwnerClient sourceCaptureOwnerClient;
    private final RuleAuthorityOwnerClient ruleAuthorityOwnerClient;
    private final ObservationOwnerClient observationOwnerClient;
    private final AccountLifecycleOwnerClient accountLifecycleOwnerClient;

    public ConfigurableOwnerReads(RestClient.Builder builder, String baseUrl, Duration timeout) {
        var transport = new BoundedOwnerTransport(builder, baseUrl, timeout);
        datasetOwnerClient = new DatasetOwnerClient(transport);
        spatialOwnerClient = new SpatialOwnerClient(transport);
        sourceCaptureOwnerClient = new SourceCaptureOwnerClient(transport);
        ruleAuthorityOwnerClient = new RuleAuthorityOwnerClient(transport);
        observationOwnerClient = new ObservationOwnerClient(transport);
        accountLifecycleOwnerClient = new AccountLifecycleOwnerClient(transport);
    }

    public byte[] dataset(String authorization, UUID id, long revision, long deadline) {
        return datasetOwnerClient.dataset(authorization, id, revision, deadline);
    }

    public byte[] circleRevision(String authorization, UUID id, long revision, long deadline) {
        return spatialOwnerClient.circleRevision(authorization, id, revision, deadline);
    }

    public byte[] datasetAsOf(
        String authorization,
        UUID id,
        byte[] body,
        long deadline,
        boolean split
    ) {
        return datasetOwnerClient.datasetAsOf(authorization, id, body, deadline, split);
    }

    public byte[] datasetAsOfManifest(String authorization, UUID id, byte[] body, long deadline) {
        return datasetOwnerClient.datasetAsOfManifest(authorization, id, body, deadline);
    }

    public byte[] sourceBinding(String authorization, UUID id, long revision, long deadline) {
        return sourceCaptureOwnerClient.sourceBinding(authorization, id, revision, deadline);
    }

    public byte[] sourceCapture(String authorization, UUID id, long revision, long deadline) {
        return sourceCaptureOwnerClient.sourceCapture(authorization, id, revision, deadline);
    }

    public byte[] workerSourceCapture(String assertion, UUID id, long revision, long deadline) {
        return sourceCaptureOwnerClient.workerSourceCapture(assertion, id, revision, deadline);
    }

    public byte[] workerDatasetDescription(
        String assertion,
        UUID id,
        long revision,
        long deadline
    ) {
        return datasetOwnerClient.workerDatasetDescription(assertion, id, revision, deadline);
    }

    public byte[] workerCircleRevision(String assertion, UUID id, long revision, long deadline) {
        return spatialOwnerClient.workerCircleRevision(assertion, id, revision, deadline);
    }

    public byte[] workerCircleRevision(
        String assertion,
        UUID id,
        long revision,
        long deadline,
        boolean requireCurrent
    ) {
        return spatialOwnerClient.workerCircleRevision(
            assertion,
            id,
            revision,
            deadline,
            requireCurrent
        );
    }

    public byte[] workerGrantDescription(String assertion, UUID id, long epoch, long deadline) {
        return ruleAuthorityOwnerClient.workerGrantDescription(assertion, id, epoch, deadline);
    }

    public byte[] workerEvidencePolicy(String assertion, UUID id, long deadline) {
        return ruleAuthorityOwnerClient.workerEvidencePolicy(assertion, id, deadline);
    }

    public byte[] workerDatasetAsOfManifest(String assertion, UUID id, byte[] body, long deadline) {
        return datasetOwnerClient.workerDatasetAsOfManifest(assertion, id, body, deadline);
    }

    public byte[] workerWindowAlertEffect(String assertion, UUID id, byte[] body, long deadline) {
        return ruleAuthorityOwnerClient.workerWindowAlertEffect(assertion, id, body, deadline);
    }

    public byte[] workerWindowAlertReceipt(String assertion, UUID id, byte[] body, long deadline) {
        return ruleAuthorityOwnerClient.workerWindowAlertReceipt(assertion, id, body, deadline);
    }

    public byte[] workerWindowAlertSettlement(
        String assertion,
        UUID id,
        byte[] body,
        long deadline
    ) {
        return ruleAuthorityOwnerClient.workerWindowAlertSettlement(assertion, id, body, deadline);
    }

    public byte[] workerDatasetAsOf(
        String assertion,
        UUID id,
        byte[] body,
        long deadline,
        boolean split
    ) {
        return datasetOwnerClient.workerDatasetAsOf(assertion, id, body, deadline, split);
    }

    public byte[] workerSourceObservations(String assertion, UUID id, byte[] body, long deadline) {
        return sourceCaptureOwnerClient.workerSourceObservations(assertion, id, body, deadline);
    }

    public byte[] workerSourceCoverage(
        String assertion,
        UUID id,
        UUID proof,
        byte[] body,
        long deadline
    ) {
        return sourceCaptureOwnerClient.workerSourceCoverage(assertion, id, proof, body, deadline);
    }

    public byte[] workerSourceCoverageSearch(
        String assertion,
        UUID id,
        byte[] body,
        long deadline
    ) {
        return sourceCaptureOwnerClient.workerSourceCoverageSearch(assertion, id, body, deadline);
    }

    public byte[] sourceObservations(String authorization, UUID id, byte[] body, long deadline) {
        return sourceCaptureOwnerClient.sourceObservations(authorization, id, body, deadline);
    }

    public byte[] sourceCoverage(
        String authorization,
        UUID id,
        UUID proof,
        byte[] body,
        long deadline
    ) {
        return sourceCaptureOwnerClient.sourceCoverage(authorization, id, proof, body, deadline);
    }

    public byte[] observationReadiness(String internalToken, byte[] schemaPin, long deadline) {
        return observationOwnerClient.observationReadiness(internalToken, schemaPin, deadline);
    }

    public byte[] observations(String internalToken, byte[] request, long deadline) {
        return observationOwnerClient.observations(internalToken, request, deadline);
    }

    public byte[] observationCoverage(
        String internalToken,
        UUID proof,
        byte[] request,
        long deadline
    ) {
        return observationOwnerClient.observationCoverage(internalToken, proof, request, deadline);
    }

    public byte[] observationCoverageSearch(String internalToken, byte[] request, long deadline) {
        return observationOwnerClient.observationCoverageSearch(internalToken, request, deadline);
    }

    public byte[] automationGrant(String authorization, UUID id, long deadline) {
        return ruleAuthorityOwnerClient.automationGrant(authorization, id, deadline);
    }

    public byte[] evidencePolicy(String authorization, UUID id, long deadline) {
        return ruleAuthorityOwnerClient.evidencePolicy(authorization, id, deadline);
    }

    public byte[] confirmedRuleCutover(String authorization, UUID id, long deadline) {
        return ruleAuthorityOwnerClient.confirmedRuleCutover(authorization, id, deadline);
    }

    public byte[] confirmedRulePause(String authorization, UUID id, long deadline) {
        return ruleAuthorityOwnerClient.confirmedRulePause(authorization, id, deadline);
    }

    public byte[] accountLifecycle(String internalToken, UUID actor, long deadline) {
        return accountLifecycleOwnerClient.accountLifecycle(internalToken, actor, deadline);
    }

    public static byte[] readBounded(InputStream input, long deadline) throws IOException {
        return BoundedOwnerTransport.readBounded(input, deadline);
    }
}
