package com.voltcanary.alert.configurable.port;

import com.voltcanary.alert.configurable.domain.WindowAlertReceipt;
import com.voltcanary.alert.configurable.domain.WindowAlertSettlement;
import com.voltcanary.common.security.VclWorkerAssertion;
import java.util.UUID;

/** Effects of a finished rule window. The bytes are the exact proposal that the worker signed. */
public interface WindowAlertEffects {
    WindowAlertReceipt apply(VclWorkerAssertion.Scope worker, UUID proposalId, byte[] proposal);
    WindowAlertReceipt reconcile(VclWorkerAssertion.Scope worker, UUID proposalId, byte[] proposal);
    WindowAlertSettlement settle(VclWorkerAssertion.Scope worker, UUID proposalId, byte[] proposal);
}
