package com.voltcanary.device.variable.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.telemetry.SourceRuntimeJson;
import com.voltcanary.device.variable.domain.VariableBinding;
import com.voltcanary.device.variable.domain.VariableDefinition;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.domain.VariableRevisionState;
import com.voltcanary.device.variable.port.VariableBindingAccess;
import com.voltcanary.device.variable.port.VariableStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class VariableBindings {

    public record Edit(
        UUID variableId,
        int revision,
        int expectedVersion,
        Map<String, String> inputPaths,
        boolean enabled
    ) {}

    private final VariableStore variables;
    private final AccountService accounts;
    private final VariableBindingAccess rows;
    private final VariableRetentionGuard retention;
    private final VariableBundles bundles;
    private final com.voltcanary.device.variable.port.VariableDefaultStore defaults;
    private final com.voltcanary.device.variable.port.VariableBundleStore bundleStore;
    private final ObjectMapper mapper;
    private final com.voltcanary.device.config.VariableDefinitionProperties properties;

    public List<VariableBinding> list(AuthenticatedUser user, UUID device, UUID source) {
        rows.source(accounts.currentAccount(user).getId(), device, source, false);
        return rows.bindings(source);
    }

    @Transactional
    public List<VariableBinding> save(AuthenticatedUser user, UUID device, UUID source, Edit edit) {
        UUID account = accounts.currentAccount(user).getId();
        variables.lockAccount(account);
        com.voltcanary.device.variable.port.VariableBindingAccess.Source context = rows.source(
            account,
            device,
            source,
            true
        );
        apply(user.id(), context, edit, false);
        return rows.bindings(source);
    }

    public Map<String, Object> status(AuthenticatedUser user, UUID device, UUID source) {
        rows.source(accounts.currentAccount(user).getId(), device, source, false);
        long generation = bundleStore.desiredGeneration(source);
        return Map.of("desiredGeneration", generation, "bindings", rows.bindings(source));
    }

    @Transactional
    public void inherit(AuthenticatedUser user, UUID device, UUID source, Edit edit) {
        UUID account = accounts.currentAccount(user).getId();
        variables.lockAccount(account);
        var context = rows.source(account, device, source, true);
        var definition = variables.get(account, context.deviceType(), edit.variableId());
        var inheritedDefault = defaults.find(edit.variableId());
        if (
            !java.util.Objects.equals(definition.defaultRevision(), edit.revision()) ||
            inheritedDefault.isEmpty() ||
            context.sourceType() != inheritedDefault.orElseThrow().sourceType() ||
            !edit.inputPaths().equals(inheritedDefault.orElseThrow().inputPaths())
        ) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Default binding changed; retry reconciliation"
            );
        }
        apply(user.id(), context, edit, true);
    }

    public void apply(
        UUID actor,
        com.voltcanary.device.variable.port.VariableBindingAccess.Source source,
        Edit edit,
        boolean inherited
    ) {
        if (edit == null || edit.variableId() == null || edit.inputPaths() == null) {
            throw new IllegalArgumentException("Variable binding is required");
        }
        if (edit.enabled() && !properties.isActivationEnabled()) {
            throw new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Variable processing is not enabled for activation"
            );
        }
        VariableDefinition definition = variables.get(
            source.accountId(),
            source.deviceType(),
            edit.variableId()
        );
        var revision = variables.revision(definition.id(), edit.revision());
        if (
            edit.enabled() &&
            (definition.archived() ||
                revision.state() != VariableRevisionState.PUBLISHED ||
                !source.active())
        ) {
            throw new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Binding needs a published variable and active source"
            );
        }
        VariableBinding previous = rows
            .bindings(source.sourceId())
            .stream()
            .filter(binding -> binding.variableId().equals(edit.variableId()))
            .findFirst()
            .orElse(null);
        int currentVersion =
            previous == null ? VariablePolicy.UNBOUND_BINDING_VERSION : previous.version();
        if (edit.expectedVersion() != currentVersion) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Binding changed; reload");
        }
        if (!revision.contract().inputs().keySet().equals(edit.inputPaths().keySet())) {
            throw new IllegalArgumentException("Input aliases must match the published revision");
        }
        var policy = retention.policy(SourceRuntimeJson.objectMap(mapper, source.mappingJson()));
        for (var entry : edit.inputPaths().entrySet()) {
            if (
                entry.getValue() == null ||
                !entry.getValue().matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*){0,3}")
            ) {
                throw new IllegalArgumentException("Invalid input path");
            }
            if (edit.enabled() && !retention.retained(policy, entry.getValue())) {
                throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Retain numeric input " + entry.getValue() + " before activation"
                );
            }
            if (edit.enabled() && policy != null) {
                var inputUnit = revision.contract().inputs().get(entry.getKey()).unit();
                boolean compatible = policy
                    .fields()
                    .stream()
                    .anyMatch(
                        field ->
                            field.path().equals(entry.getValue()) &&
                            field.unit().equals(inputUnit.symbol())
                    );
                if (!compatible) throw new IllegalArgumentException(
                    "Input unit differs from retained field metadata"
                );
            }
        }
        if (
            edit.enabled() &&
            (previous == null || !previous.enabled()) &&
            rows.bindings(source.sourceId()).stream().filter(VariableBinding::enabled).count() >=
                VariablePolicy.MAX_ENABLED_SOURCE_BINDINGS
        ) {
            throw new IllegalArgumentException("At most 32 enabled variables per source");
        }
        rows.save(
            actor,
            new VariableBinding(
                source.sourceId(),
                definition.id(),
                edit.revision(),
                currentVersion + 1,
                edit.inputPaths(),
                edit.enabled(),
                inherited
            ),
            previous == null
        );
        bundles.rebuild(source);
    }
}
