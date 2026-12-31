package com.voltcanary.alert.configurable.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.alert.config.AlertAuthorizationProperties;
import com.voltcanary.alert.configurable.domain.AutomationGrantScope;
import com.voltcanary.alert.configurable.port.GrantScopeAuthority;
import com.voltcanary.common.web.ConfigurableOwnerReads;
import com.voltcanary.vcl.VclDatasetDescriptions;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclSourceBindingDescription;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Authorizes exact resource/field scopes; capture readiness is deliberately a separate gate. */
@Component
public class HttpGrantScopeAuthority implements GrantScopeAuthority {

    private final ConfigurableOwnerReads reads;

    public HttpGrantScopeAuthority(
        RestClient.Builder builder,
        AlertAuthorizationProperties properties
    ) {
        reads = new ConfigurableOwnerReads(
            builder,
            properties.getDeviceServiceBaseUrl(),
            properties.getTimeout()
        );
    }

    @Override
    public JsonNode validate(
        String authorization,
        UUID actor,
        UUID account,
        AutomationGrantScope scope
    ) {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        var pins = new GrantScopePins(actor, account);
        try {
            for (var target : scope.sourceBindings()) {
                var value = VclSourceBindingDescription.parse(
                    reads.sourceBinding(
                        authorization,
                        target.id(),
                        target.schemaRevision(),
                        deadline
                    )
                );
                pins.addSource(target, value);
            }
            for (var target : scope.datasets()) {
                var value = VclDatasetDescriptions.parse(
                    reads.dataset(authorization, target.id(), target.schemaRevision(), deadline)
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
}
