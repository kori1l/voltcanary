package com.voltcanary.device.configurable.application;

import com.voltcanary.device.configurable.port.CircleFeatureStore;
import com.voltcanary.vcl.VclCircleRevision;
import com.voltcanary.vcl.VclException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Authoritative WGS84 circle revisions scoped to a current account owner. */
@Service
@RequiredArgsConstructor
public class CircleFeatures {

    public record Page(List<VclCircleRevision> items, UUID nextAfter) {}

    private final CircleFeatureStore store;

    @Transactional(readOnly = true)
    public Page list(UUID actor, UUID after, int limit) {
        if (limit < 1 || limit > 100) throw new VclException("SPATIAL_PAGE_INVALID", "");
        UUID account = account(actor, false);
        var revisions = store.page(account, after, limit + 1);
        if (!account.equals(account(actor, false))) throw new VclException(
            "OWNER_ACCESS_REVOKED",
            ""
        );
        if (revisions.size() <= limit) return new Page(List.copyOf(revisions), null);
        return new Page(List.copyOf(revisions.subList(0, limit)), revisions.get(limit - 1).id());
    }

    @Transactional
    public VclCircleRevision revise(
        UUID actor,
        UUID id,
        long expectedRevision,
        VclCircleRevision.Definition geometry
    ) {
        if (expectedRevision < 0 || expectedRevision >= 128 || geometry == null) {
            throw new VclException("SPATIAL_REVISION_INVALID", "");
        }
        UUID account = account(actor, true);
        long head = store.head(account, id).orElse(0L);
        long next = expectedRevision + 1;
        if (head >= next) {
            var previous = revision(account, id, next);
            if (previous.geometry().equals(geometry)) return previous;
            throw new VclException("SPATIAL_REVISION_CHANGED", "");
        }
        if (head != expectedRevision) throw new VclException("SPATIAL_REVISION_CHANGED", "");
        if (head == 0) {
            if (store.count(account) >= 1024) throw new VclException("SPATIAL_FEATURE_LIMIT", "");
        }
        store.advanceHead(account, id, head, next);
        var result = VclCircleRevision.create(id, account, next, geometry);
        store.insertRevision(result);
        return result;
    }

    @Transactional(readOnly = true)
    public VclCircleRevision describe(UUID actor, UUID expectedAccount, UUID id, long revision) {
        return describe(actor, expectedAccount, id, revision, false);
    }

    @Transactional(readOnly = true)
    public VclCircleRevision describe(
        UUID actor,
        UUID expectedAccount,
        UUID id,
        long revision,
        boolean requireCurrent
    ) {
        if (revision < 1) throw new VclException("SPATIAL_REVISION_INVALID", "");
        UUID account = account(actor, false);
        if (expectedAccount != null && !expectedAccount.equals(account)) throw new VclException(
            "OWNER_ACCESS_REVOKED",
            ""
        );
        var result = revision(account, id, revision);
        if (requireCurrent) {
            if (store.head(account, id).orElse(0L) != revision) throw new VclException(
                "SPATIAL_REVISION_CHANGED",
                ""
            );
        }
        if (!account.equals(account(actor, false))) throw new VclException(
            "OWNER_ACCESS_REVOKED",
            ""
        );
        return result;
    }

    private VclCircleRevision revision(UUID account, UUID id, long revision) {
        return store.revision(account, id, revision);
    }

    private UUID account(UUID actor, boolean lock) {
        return store.account(actor, lock);
    }
}
