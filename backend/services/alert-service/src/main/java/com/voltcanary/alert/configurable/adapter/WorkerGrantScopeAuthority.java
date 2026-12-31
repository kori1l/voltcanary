package com.voltcanary.alert.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.alert.config.AlertAuthorizationProperties;
import com.voltcanary.alert.configurable.domain.AutomationGrantScope;
import com.voltcanary.common.security.VclWorkerAssertion;
import com.voltcanary.common.security.VclWorkerOperation;
import com.voltcanary.common.security.VclWorkerRequestMethod;
import com.voltcanary.common.web.ConfigurableOwnerReads;
import com.voltcanary.common.web.VclWorkerIdentityProperties;
import com.voltcanary.vcl.VclDatasetDescriptions;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclSourceCaptureDescription;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Renews the exact source/dataset grant pins using only scoped, short-lived machine assertions. */
@Component
public final class WorkerGrantScopeAuthority
    implements com.voltcanary.alert.configurable.port.WorkerGrantAuthority
{

    /** The owner checks a digest of these bytes, so application JSON settings must not apply. */
    private static final ObjectMapper CANONICAL_PIN_MAPPER = new ObjectMapper();
    private static final java.time.Duration OWNER_REQUEST_TIMEOUT = java.time.Duration.ofSeconds(
        20
    );

    private final ConfigurableOwnerReads reads;
    private final VclWorkerAssertion signer;

    public WorkerGrantScopeAuthority(
        RestClient.Builder builder,
        AlertAuthorizationProperties properties,
        VclWorkerIdentityProperties identity
    ) {
        reads = new ConfigurableOwnerReads(
            builder,
            properties.getDeviceServiceBaseUrl(),
            properties.getTimeout()
        );
        signer = identity.forAudience("device-service");
    }

    public JsonNode validate(VclWorkerAssertion.Scope worker, AutomationGrantScope scope) {
        if (signer == null) throw new VclException("WORKER_IDENTITY_UNAVAILABLE", "");
        long deadline = System.nanoTime() + OWNER_REQUEST_TIMEOUT.toNanos();
        var pins = new GrantScopePins(worker.actor(), worker.account());
        try {
            for (var target : scope.sourceBindings()) {
                var path =
                    "/internal/vcl/source-bindings/" +
                    target.id() +
                    "/capture?schemaRevision=" +
                    target.schemaRevision();
                var assertion = sign(
                    worker,
                    target.id(),
                    VclWorkerOperation.SOURCE_CAPTURE,
                    VclWorkerRequestMethod.GET,
                    path
                );
                var value = VclSourceCaptureDescription.parse(
                    reads.workerSourceCapture(
                        assertion,
                        target.id(),
                        target.schemaRevision(),
                        deadline
                    )
                ).source();
                pins.addSource(target, value);
            }
            for (var target : scope.datasets()) {
                var path =
                    "/internal/vcl/datasets/" +
                    target.id() +
                    "?schemaRevision=" +
                    target.schemaRevision();
                var assertion = sign(
                    worker,
                    target.id(),
                    VclWorkerOperation.DATASET_DESCRIPTION,
                    VclWorkerRequestMethod.GET,
                    path
                );
                var value = VclDatasetDescriptions.parse(
                    reads.workerDatasetDescription(
                        assertion,
                        target.id(),
                        target.schemaRevision(),
                        deadline
                    )
                );
                pins.addDataset(target, value);
            }
            return pins.json();
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        } catch (VclException failure) {
            throw failure;
        } catch (IllegalArgumentException | ClassCastException failure) {
            throw new VclException("OWNER_SNAPSHOT_INVALID", "");
        }
    }

    private String sign(
        VclWorkerAssertion.Scope worker,
        UUID target,
        VclWorkerOperation operation,
        VclWorkerRequestMethod method,
        String path
    ) {
        return signer.sign(
            new VclWorkerAssertion.Scope(
                worker.actor(),
                worker.account(),
                worker.rule(),
                worker.epoch(),
                worker.grant(),
                target,
                operation,
                VclWorkerAssertion.requestDigest(method, path, new byte[0])
            ),
            VclWorkerAssertion.DEFAULT_LIFETIME_SECONDS
        );
    }

    UUID verifyWindowSource(VclWorkerAssertion.Scope worker, WindowAlertProposal proposal) {
        if (signer == null) throw new VclException("WORKER_IDENTITY_UNAVAILABLE", "");
        UUID binding = proposal.binding();
        long revision = proposal.schemaRevision();
        long deadline = System.nanoTime() + OWNER_REQUEST_TIMEOUT.toNanos();
        try {
            var path =
                "/internal/vcl/source-bindings/" + binding + "/capture?schemaRevision=" + revision;
            var capture = readCapture(worker, binding, revision, path, deadline);
            var pin = capture.capture().pin();
            requireCapture(worker, proposal, capture);
            byte[] body = com.voltcanary.vcl.VclCanonical.encode(
                CANONICAL_PIN_MAPPER.valueToTree(pin)
            ).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            UUID proofId = proposal.uuid("coverageProof");
            var proofPath = "/internal/vcl/source-bindings/" + binding + "/coverage/" + proofId;
            var proofAssertion = signer.sign(
                new VclWorkerAssertion.Scope(
                    worker.actor(),
                    worker.account(),
                    worker.rule(),
                    worker.epoch(),
                    worker.grant(),
                    binding,
                    VclWorkerOperation.SOURCE_COVERAGE,
                    VclWorkerAssertion.requestDigest(VclWorkerRequestMethod.POST, proofPath, body)
                ),
                VclWorkerAssertion.DEFAULT_LIFETIME_SECONDS
            );
            var proof = com.voltcanary.vcl.VclSourceCoverage.parse(
                reads.workerSourceCoverage(proofAssertion, binding, proofId, body, deadline)
            );
            requireProof(proposal, capture, proof);
            var renewed = readCapture(worker, binding, revision, path, deadline);
            requireUnchanged(capture, renewed);
            return pin.deviceId();
        } catch (ConfigurableOwnerReads.Failure failure) {
            throw new VclException(failure.code().name(), "");
        }
    }

    private static void requireCapture(
        VclWorkerAssertion.Scope worker,
        WindowAlertProposal proposal,
        VclSourceCaptureDescription capture
    ) {
        var pin = capture.capture().pin();
        if (
            !worker.account().equals(pin.accountId()) ||
            !worker.actor().equals(capture.source().actorId()) ||
            !proposal.binding().equals(pin.bindingId()) ||
            proposal.schemaRevision() != pin.schemaRevision() ||
            !capture.source().sourceActive() ||
            !capture.capture().journalReady() ||
            !proposal.uuid("snapshot").equals(pin.snapshotId()) ||
            !proposal.uuid("generation").equals(capture.capture().inputGeneration())
        ) {
            throw new VclException("ALERT_EVIDENCE_CHANGED", "");
        }
    }

    private static void requireProof(
        WindowAlertProposal proposal,
        VclSourceCaptureDescription capture,
        com.voltcanary.vcl.VclSourceCoverage proof
    ) {
        var pin = capture.capture().pin();
        var coverageEnd = proposal.effectEnd();
        if (proposal.interval()) {
            var contract = com.voltcanary.vcl.VclSourceBindingProfile.intervalFields(
                capture.source().definition()
            ).orElseThrow(() -> new VclException("ALERT_EVIDENCE_CHANGED", ""));
            coverageEnd = coverageEnd.plus(
                contract.maxSpanUs(),
                java.time.temporal.ChronoUnit.MICROS
            );
        }
        String expectedProofDigest = proposal.expectedProofDigest();
        if (
            !proof.qualifiesEventTime() ||
            !proposal.uuid("coverageProof").equals(proof.proofId()) ||
            !pin.snapshotId().equals(proof.snapshotId()) ||
            (expectedProofDigest != null && !expectedProofDigest.equals(proof.eventTimeDigest())) ||
            !capture.capture().inputGeneration().equals(proof.inputGeneration()) ||
            proof.evidence().from().isAfter(proposal.start()) ||
            proof.evidence().until().isBefore(coverageEnd) ||
            com.voltcanary.vcl.VclObservationReadiness.checkpoint(proof.requiredCheckpoint()) >
                com.voltcanary.vcl.VclObservationReadiness.checkpoint(
                    capture.capture().headCheckpoint()
                )
        ) {
            throw new VclException("ALERT_EVIDENCE_CHANGED", "");
        }
    }

    /** The source may not change between the first read and the end of the check. */
    private static void requireUnchanged(
        VclSourceCaptureDescription capture,
        VclSourceCaptureDescription renewed
    ) {
        if (
            !capture.source().equals(renewed.source()) ||
            !capture.capture().pin().equals(renewed.capture().pin()) ||
            !renewed.capture().journalReady() ||
            !capture.capture().inputGeneration().equals(renewed.capture().inputGeneration()) ||
            com.voltcanary.vcl.VclObservationReadiness.checkpoint(
                renewed.capture().headCheckpoint()
            ) <
                com.voltcanary.vcl.VclObservationReadiness.checkpoint(
                    capture.capture().headCheckpoint()
                )
        ) {
            throw new VclException("ALERT_EVIDENCE_CHANGED", "");
        }
    }

    private VclSourceCaptureDescription readCapture(
        VclWorkerAssertion.Scope worker,
        UUID binding,
        long revision,
        String path,
        long deadline
    ) {
        return VclSourceCaptureDescription.parse(
            reads.workerSourceCapture(
                sign(
                    worker,
                    binding,
                    VclWorkerOperation.SOURCE_CAPTURE,
                    VclWorkerRequestMethod.GET,
                    path
                ),
                binding,
                revision,
                deadline
            )
        );
    }
}
