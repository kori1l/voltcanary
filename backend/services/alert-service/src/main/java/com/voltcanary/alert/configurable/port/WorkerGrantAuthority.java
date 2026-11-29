package com.voltcanary.alert.configurable.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.alert.configurable.domain.AutomationGrantScope;
import com.voltcanary.common.security.VclWorkerAssertion;

public interface WorkerGrantAuthority {
    JsonNode validate(VclWorkerAssertion.Scope worker, AutomationGrantScope scope);
}
