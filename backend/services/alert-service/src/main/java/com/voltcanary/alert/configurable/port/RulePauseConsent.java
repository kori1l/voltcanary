package com.voltcanary.alert.configurable.port;

import com.voltcanary.alert.configurable.domain.RulePauseReview;
import com.voltcanary.vcl.VclRulePauseIntent;
import java.util.UUID;

public interface RulePauseConsent {
    RulePauseReview prepare(UUID actor, VclRulePauseIntent intent);
    RulePauseReview confirm(UUID actor, UUID id, String reviewDigest);
    RulePauseReview confirmed(UUID actor, UUID id);
}
