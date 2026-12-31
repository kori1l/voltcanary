package com.voltcanary.alert.configurable.port;

import com.voltcanary.alert.configurable.domain.RuleCutoverReview;
import com.voltcanary.vcl.VclRuleCutoverIntent;
import java.util.UUID;

public interface RuleCutoverConsent {
    RuleCutoverReview prepare(UUID actor, String authorization, VclRuleCutoverIntent intent);
    RuleCutoverReview confirm(UUID actor, String authorization, UUID id, String reviewDigest);
    RuleCutoverReview confirmed(UUID actor, String authorization, UUID id);
}
