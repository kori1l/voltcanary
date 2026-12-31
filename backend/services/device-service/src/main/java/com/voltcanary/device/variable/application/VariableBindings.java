package com.voltcanary.device.variable.application;

import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.variable.domain.VariableBinding;
import com.voltcanary.device.variable.domain.VariableDefinition;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.domain.VariableRevisionState;
import com.voltcanary.device.variable.port.VariableBindingAccess;
import com.voltcanary.device.variable.port.VariableBundleStore;
import com.voltcanary.device.variable.port.VariableDefaultStore;
import com.voltcanary.device.variable.port.VariableStore;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final BindingInputChecks inputs;
    private final VariableBundles bundles;
    private final VariableDefaultStore defaults;
    private final VariableBundleStore bundleStore;

    public List<VariableBinding> list(AuthenticatedUser user, UUID device, UUID source) {
        rows.source(accounts.currentAccount(user).getId(), device, source, false);
        return rows.bindings(source);
    }

    @Transactional
    public List<VariableBinding> save(AuthenticatedUser user, UUID device, UUID source, Edit edit) {
        UUID account = accounts.currentAccount(user).getId();
        variables.lockAccount(account);
        VariableBindingAccess.Source context = rows.source(account, device, source, true);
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
            !Objects.equals(definition.defaultRevision(), edit.revision()) ||
            inheritedDefault.isEmpty() ||
            context.sourceType() != inheritedDefault.orElseThrow().sourceType() ||
            !edit.inputPaths().equals(inheritedDefault.orElseThrow().inputPaths())
        ) {
            throw DeviceFailure.VARIABLE_BINDING_CHANGED.because(
                "Default binding changed; retry reconciliation"
            );
        }
        apply(user.id(), context, edit, true);
    }

    public void apply(
        UUID actor,
        VariableBindingAccess.Source source,
        Edit edit,
        boolean inherited
    ) {
        if (edit == null || edit.variableId() == null || edit.inputPaths() == null) {
            throw new InvalidRequestException(DeviceMessages.VARIABLE_BINDING_REQUIRED);
        }
        if (edit.enabled()) {
            inputs.requireProcessing();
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
            throw DeviceFailure.VARIABLE_BINDING_NOT_READY.because(
                "Binding needs a published variable and active source"
            );
        }
        List<VariableBinding> bound = rows.bindings(source.sourceId());
        VariableBinding previous = bound
            .stream()
            .filter(binding -> binding.variableId().equals(edit.variableId()))
            .findFirst()
            .orElse(null);
        int currentVersion =
            previous == null ? VariablePolicy.UNBOUND_BINDING_VERSION : previous.version();
        if (edit.expectedVersion() != currentVersion) {
            throw DeviceFailure.VARIABLE_BINDING_CHANGED.because("Binding changed; reload");
        }
        inputs.requireRetained(source.mappingJson(), revision.contract(), edit);
        if (edit.enabled() && (previous == null || !previous.enabled())) {
            requireCapacity(bound);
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

    private static void requireCapacity(List<VariableBinding> bound) {
        if (
            bound.stream().filter(VariableBinding::enabled).count() >=
            VariablePolicy.MAX_ENABLED_SOURCE_BINDINGS
        ) {
            throw new InvalidRequestException(
                DeviceMessages.SOURCE_VARIABLE_LIMIT_REACHED,
                VariablePolicy.MAX_ENABLED_SOURCE_BINDINGS
            );
        }
    }
}
