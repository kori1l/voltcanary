package com.voltcanary.device.variable.application;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.domain.VariableRevisionState;
import com.voltcanary.device.variable.domain.VariableRolloutStatus;
import com.voltcanary.device.variable.port.VariableBindingAccess;
import com.voltcanary.device.variable.port.VariableRolloutStore;
import com.voltcanary.device.variable.port.VariableStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class VariableRollouts {

    public record Target(UUID deviceId, UUID sourceId) {}

    public record Request(
        int revision,
        List<Target> targets,
        Map<String, String> inputPaths,
        boolean enabled
    ) {}

    public record Result(UUID id, UUID sourceId, VariableRolloutStatus status, String diagnostic) {}

    private final VariableStore variables;
    private final AccountService accounts;
    private final VariableBindings bindings;
    private final VariableBindingAccess rows;
    private final VariableRolloutStore store;
    private final TransactionTemplate transactions;

    public VariableRollouts(
        VariableStore variables,
        AccountService accounts,
        VariableBindings bindings,
        VariableBindingAccess rows,
        VariableRolloutStore store,
        PlatformTransactionManager transactionManager
    ) {
        this.variables = variables;
        this.accounts = accounts;
        this.bindings = bindings;
        this.rows = rows;
        this.store = store;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public List<Result> create(
        AuthenticatedUser user,
        String type,
        UUID variable,
        Request request
    ) {
        return transactions.execute(status -> {
            UUID account = accounts.currentAccount(user).getId();
            variables.lockAccount(account);
            var definition = variables.get(account, type, variable);
            if (
                definition.archived() && request.enabled()
            ) throw DeviceFailure.VARIABLE_ARCHIVED.because("Variable archived");
            if (
                request.targets() == null ||
                request.targets().isEmpty() ||
                request.targets().size() > VariablePolicy.MAX_ROLLOUT_TARGETS ||
                request.targets().stream().distinct().count() != request.targets().size()
            ) {
                throw new InvalidRequestException(DeviceMessages.ROLLOUT_SOURCES_INVALID);
            }
            var revision = variables.revision(variable, request.revision());
            if (
                revision.state() != VariableRevisionState.PUBLISHED ||
                request.inputPaths() == null ||
                !revision.contract().inputs().keySet().equals(request.inputPaths().keySet())
            ) {
                throw new InvalidRequestException(
                    DeviceMessages.ROLLOUT_REQUIRES_PUBLISHED_REVISION
                );
            }
            // Authorize the complete batch before creating any intent.
            request.targets().forEach(target -> {
                var source = rows.source(account, target.deviceId(), target.sourceId(), false);
                if (!source.deviceType().equals(type)) throw new InvalidRequestException(
                    DeviceMessages.ROLLOUT_DEVICE_TYPE_MISMATCH
                );
            });
            return request
                .targets()
                .stream()
                .map(target -> {
                    UUID id = UUID.randomUUID();
                    int expected = rows
                        .bindings(target.sourceId())
                        .stream()
                        .filter(binding -> binding.variableId().equals(variable))
                        .mapToInt(binding -> binding.version())
                        .findFirst()
                        .orElse(VariablePolicy.UNBOUND_BINDING_VERSION);
                    store.insert(
                        new VariableRolloutStore.Intent(
                            id,
                            variable,
                            target.deviceId(),
                            target.sourceId(),
                            request.revision(),
                            expected,
                            request.inputPaths(),
                            request.enabled(),
                            VariableRolloutStatus.PENDING,
                            null
                        ),
                        user.id()
                    );
                    return new Result(id, target.sourceId(), VariableRolloutStatus.PENDING, null);
                })
                .toList();
        });
    }

    public Result resume(AuthenticatedUser user, String type, UUID variable, UUID targetId) {
        UUID account = accounts.currentAccount(user).getId();
        variables.get(account, type, variable);
        var target = store.find(variable, targetId);
        UUID source = target.sourceId();
        UUID device = target.deviceId();
        try {
            return transactions.execute(status -> {
                VariableRolloutStatus state = store.lockStatus(targetId);
                if (state == VariableRolloutStatus.APPLIED) return new Result(
                    targetId,
                    source,
                    state,
                    null
                );
                int version = target.expectedVersion();
                bindings.save(
                    user,
                    device,
                    source,
                    new VariableBindings.Edit(
                        variable,
                        target.revision(),
                        version,
                        target.inputPaths(),
                        target.enabled()
                    )
                );
                store.update(targetId, VariableRolloutStatus.APPLIED, null);
                return new Result(targetId, source, VariableRolloutStatus.APPLIED, null);
            });
        } catch (IllegalArgumentException | ApplicationFailure failure) {
            String diagnostic = failure.getMessage();
            diagnostic =
                diagnostic == null
                    ? "Binding rejected"
                    : diagnostic.substring(
                          0,
                          Math.min(
                              VariablePolicy.MAX_ROLLOUT_DIAGNOSTIC_CHARACTERS,
                              diagnostic.length()
                          )
                      );
            String savedDiagnostic = diagnostic;
            transactions.executeWithoutResult(status ->
                store.update(targetId, VariableRolloutStatus.FAILED, savedDiagnostic)
            );
            return new Result(targetId, source, VariableRolloutStatus.FAILED, diagnostic);
        }
    }

    public List<Result> list(AuthenticatedUser user, String type, UUID variable) {
        variables.get(accounts.currentAccount(user).getId(), type, variable);
        return store
            .list(variable)
            .stream()
            .map(target ->
                new Result(target.id(), target.sourceId(), target.status(), target.diagnostic())
            )
            .toList();
    }
}
