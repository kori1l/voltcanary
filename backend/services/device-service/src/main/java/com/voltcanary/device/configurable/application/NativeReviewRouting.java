package com.voltcanary.device.configurable.application;

import com.voltcanary.device.configurable.domain.NativeReviewKind;
import com.voltcanary.device.configurable.port.NativeReviewKinds;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.vcl.VclException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Review kind is resolved from owned durable records, never a client-selected execution route. */
@Service
@RequiredArgsConstructor
public class NativeReviewRouting {

    private final NativeReviewKinds reviews;
    private final NativeRowWorkflows accounts;

    public boolean row(AuthenticatedUser actor, UUID id) {
        UUID account = accounts.account(actor);
        var kinds = reviews.kinds(account, actor.id(), id);
        if (kinds.isEmpty()) {
            throw new VclException("REVIEW_UNAVAILABLE", "");
        }
        if (kinds.size() != 1) {
            throw new VclException("REVIEW_INTEGRITY", "");
        }
        return kinds.getFirst() == NativeReviewKind.ROW;
    }
}
