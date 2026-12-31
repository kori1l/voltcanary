package com.voltcanary.device.variable.application;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.common.events.device.DataSourceType;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.variable.domain.VariableDefaultStatus;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.domain.VariableRevisionState;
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
public class VariableDefaults {

    public record Edit(
        int expectedVersion,
        int revision,
        DataSourceType sourceType,
        Map<String, String> inputPaths
    ) {}

    public record Outcome(UUID deviceId, VariableDefaultStatus status, String diagnostic) {}

    private final VariableStore variables;
    private final AccountService accounts;
    private final VariableBindings bindings;
    private final VariableDefaultStore defaults;

    @Transactional
    public void configure(AuthenticatedUser user, String type, UUID variable, Edit edit) {
        UUID account = accounts.currentAccount(user).getId();
        variables.lockAccount(account);
        var definition = variables.get(account, type, variable);
        if (definition.archived() || definition.version() != edit.expectedVersion()) {
            throw DeviceFailure.VARIABLE_CHANGED.because("Variable changed or archived");
        }
        Objects.requireNonNull(edit.sourceType(), "Source type is required");
        var revision = variables.revision(variable, edit.revision());
        if (
            revision.state() != VariableRevisionState.PUBLISHED ||
            edit.inputPaths() == null ||
            !revision.contract().inputs().keySet().equals(edit.inputPaths().keySet())
        ) {
            throw new InvalidRequestException(DeviceMessages.DEFAULT_REQUIRES_PUBLISHED_REVISION);
        }
        variables.advance(variable, definition.version(), user.id(), false, edit.revision());
        defaults.configure(variable, edit.sourceType(), edit.inputPaths(), user.id());
    }

    /** Each inherited source is independently transactional; failures cannot partially activate it. */
    public List<Outcome> reconcile(AuthenticatedUser user, String type, UUID variable) {
        UUID account = accounts.currentAccount(user).getId();
        var definition = variables.get(account, type, variable);
        if (definition.archived()) {
            return List.of();
        }
        var configured = defaults.find(variable);
        if (configured.isEmpty() || definition.defaultRevision() == null) {
            return List.of();
        }
        var binding = configured.orElseThrow();
        DataSourceType sourceType = binding.sourceType();
        Map<String, String> paths = binding.inputPaths();
        List<UUID> devices = defaults.pendingDevices(
            account,
            type,
            variable,
            binding.deviceCursor()
        );
        var outcomes = devices
            .stream()
            .map(device ->
                inherit(
                    user,
                    account,
                    device,
                    variable,
                    definition.defaultRevision(),
                    sourceType,
                    paths
                )
            )
            .toList();
        defaults.advanceCursor(
            variable,
            devices.isEmpty()
                ? VariablePolicy.BEFORE_FIRST_DEVICE_CURSOR
                : devices.getLast().toString()
        );
        return outcomes;
    }

    private Outcome inherit(
        AuthenticatedUser actor,
        UUID account,
        UUID device,
        UUID variable,
        int revision,
        DataSourceType sourceType,
        Map<String, String> paths
    ) {
        List<UUID> candidates = defaults.activeSources(device, sourceType);
        if (candidates.size() != VariablePolicy.UNAMBIGUOUS_SOURCE_COUNT) {
            return new Outcome(
                device,
                VariableDefaultStatus.UNBOUND,
                "Select exactly one source of the configured role"
            );
        }
        // Validate before mutation; a policy mismatch is a visible unbound outcome.
        try {
            bindings.inherit(
                actor,
                device,
                candidates.getFirst(),
                new VariableBindings.Edit(
                    variable,
                    revision,
                    VariablePolicy.UNBOUND_BINDING_VERSION,
                    paths,
                    true
                )
            );
            return new Outcome(device, VariableDefaultStatus.PROPAGATING, null);
        } catch (IllegalArgumentException | ApplicationFailure failure) {
            // apply validates before writing; unexpected persistence failures are not swallowed.
            return new Outcome(device, VariableDefaultStatus.UNBOUND, failure.getMessage());
        }
    }
}
