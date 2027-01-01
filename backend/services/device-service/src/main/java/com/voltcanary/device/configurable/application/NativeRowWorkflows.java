package com.voltcanary.device.configurable.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.common.business.nativeops.NativeReviewStatus;
import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.configurable.domain.NativeFailureCodes;
import com.voltcanary.device.configurable.domain.NativeRowOutcome;
import com.voltcanary.device.configurable.domain.NativeRowReview;
import com.voltcanary.device.configurable.domain.PlainJson;
import com.voltcanary.device.configurable.port.NativeRowMutations;
import com.voltcanary.device.configurable.port.NativeRowReviews;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclParser;
import java.io.IOException;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class NativeRowWorkflows {

    private static final int RESERVATION_TARGET_FIELD_COUNT = 2;
    private static final long MIN_TARGET_SCHEMA_REVISION = 1L;

    public record View(
        UUID reviewId,
        long revision,
        NativeReviewStatus status,
        Instant expiresAt,
        UUID resourceId,
        UUID mutationId,
        UUID createdRecordId,
        UUID receiptId,
        String semanticDigest,
        String reviewDigest,
        JsonNode typedDiff,
        String outcomeCode,
        JsonNode result
    ) {}

    private static final VclParser PARSER = new VclParser();
    private final AccountService accounts;
    private final NativeRowReviews reviews;
    private final NativeRowMutations mutations;

    public View reserve(AuthenticatedUser actor, byte[] body) {
        var json = NativeReviewRequests.closed(body, Set.of("kind", "target", "idempotencyKey"));
        if (!json.path("kind").asText().equals("MUTATION")) {
            throw new VclException("RESERVATION_KIND_UNSUPPORTED", "");
        }
        var target = json.path("target");
        if (
            !target.isObject() ||
            target.size() != RESERVATION_TARGET_FIELD_COUNT ||
            !target.path("datasetId").isTextual() ||
            !target.path("datasetId").asText().matches("[0-9a-fA-F-]{36}") ||
            !target.path("schemaRevision").isIntegralNumber() ||
            target.path("schemaRevision").asLong() < MIN_TARGET_SCHEMA_REVISION
        ) {
            throw new VclException("TARGET_INVALID", "");
        }
        UUID id;
        try {
            id = UUID.fromString(target.path("datasetId").asText());
        } catch (IllegalArgumentException invalid) {
            throw new VclException("TARGET_INVALID", "");
        }
        return view(
            reviews.reserve(
                account(actor),
                actor.id(),
                id,
                target.path("schemaRevision").asLong(),
                NativeReviewRequests.key(json.path("idempotencyKey"))
            )
        );
    }

    public View prepare(
        AuthenticatedUser actor,
        UUID dataset,
        NativeReviewRequests.Preparation request
    ) {
        var document = PARSER.parse(request.document());
        if (!document.spec().at("/target/datasetId").asText().equals(dataset.toString())) {
            throw new VclException("TARGET_CONFLICT", "");
        }
        return view(reviews.prepare(account(actor), actor.id(), request.reservationId(), document));
    }

    public View inspect(AuthenticatedUser actor, UUID id) {
        return view(reviews.inspect(account(actor), actor.id(), id));
    }

    public View apply(AuthenticatedUser actor, UUID id, NativeReviewRequests.Application request) {
        UUID account = account(actor);
        var review = reviews.begin(
            account,
            actor.id(),
            id,
            request.reviewRevision(),
            request.reviewDigest(),
            request.idempotencyKey()
        );
        if (
            review.status() == NativeReviewStatus.SUCCEEDED ||
            review.status() == NativeReviewStatus.FAILED
        ) {
            return view(review);
        }
        try {
            return view(mutations.apply(account, actor.id(), id));
        } catch (VclException failure) {
            if (failure.code().equals(NativeFailureCodes.ACCOUNT_ACCESS_REVOKED)) {
                throw failure;
            }
            NativeRowOutcome outcome = failure
                .code()
                .equals(NativeFailureCodes.ROW_COMMIT_UNCERTAIN)
                ? NativeRowOutcome.UNKNOWN
                : NativeRowOutcome.FAILED;
            return view(reviews.outcome(account, actor.id(), id, outcome, failure.code()));
        }
    }

    public View reconcile(AuthenticatedUser actor, UUID id) {
        var review = reviews.inspect(account(actor), actor.id(), id);
        if (
            !Set.of(
                NativeReviewStatus.APPLYING,
                NativeReviewStatus.UNKNOWN,
                NativeReviewStatus.SUCCEEDED,
                NativeReviewStatus.FAILED
            ).contains(review.status())
        ) {
            throw new VclException("REVIEW_STATE_CONFLICT", "");
        }
        return view(review); // Read-only reconciliation: no unconfirmed redispatch.
    }

    public UUID account(AuthenticatedUser actor) {
        var account = accounts
            .findByUserId(actor.id())
            .orElseThrow(() -> new VclException("ACCOUNT_SETUP_REQUIRED", ""));
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new VclException(NativeFailureCodes.ACCOUNT_ACCESS_REVOKED, "");
        }
        return account.getId();
    }

    static View view(NativeRowReview review) {
        JsonNode result = null;
        if (review.resultJson() != null) {
            try {
                result = PlainJson.MAPPER.readTree(review.resultJson());
            } catch (IOException invalid) {
                throw new VclException("RECEIPT_INTEGRITY", "");
            }
        }
        return new View(
            review.id(),
            review.revision(),
            review.status(),
            review.expiresAt(),
            review.datasetId(),
            review.mutationId(),
            review.createdRecordId(),
            review.receiptId(),
            review.semanticDigest(),
            review.reviewDigest(),
            review.canonicalDocument() == null
                ? null
                : PARSER.parse(review.canonicalDocument()).spec(),
            review.outcomeCode(),
            result
        );
    }
}
