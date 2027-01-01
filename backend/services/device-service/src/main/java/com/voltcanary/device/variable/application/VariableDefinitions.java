package com.voltcanary.device.variable.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.voltcanary.common.events.telemetry.VariableContract;
import com.voltcanary.common.events.telemetry.VariableExpression;
import com.voltcanary.common.events.telemetry.VariableLanguage;
import com.voltcanary.common.events.telemetry.VariableOrigin;
import com.voltcanary.common.events.telemetry.VariableUnit;
import com.voltcanary.device.domain.DeviceFailure;
import com.voltcanary.device.domain.InvalidRequestException;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.device.variable.domain.VariableDefinition;
import com.voltcanary.device.variable.domain.VariablePolicy;
import com.voltcanary.device.variable.domain.VariableRevision;
import com.voltcanary.device.variable.domain.VariableRevisionState;
import com.voltcanary.device.variable.domain.VariableValidation;
import com.voltcanary.device.variable.port.VariableStore;
import com.voltcanary.device.variable.port.VariableTypeCatalog;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class VariableDefinitions {

    public record Draft(
        String key,
        String label,
        VariableOrigin origin,
        VariableUnit unit,
        Map<String, VariableContract.Input> inputs,
        VariableExpression expression,
        Double minimum,
        Double maximum,
        Integer expectedVersion
    ) {}

    public record Publication(int expectedVersion, int revision, boolean makeDefault) {}

    public record Detail(VariableDefinition definition, List<VariableRevision> revisions) {}

    private static final String CONTRACT_DIGEST_ALGORITHM = "SHA-256";

    private final VariableStore store;
    private final AccountService accounts;
    private final VariableTypeCatalog types;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher events;

    public List<VariableDefinition> list(AuthenticatedUser user, String type) {
        requireType(type);
        return store.list(accounts.currentAccount(user).getId(), type);
    }

    public Detail detail(AuthenticatedUser user, String type, UUID id) {
        VariableDefinition definition = owned(user, type, id);
        return new Detail(definition, store.revisions(id));
    }

    public VariableDefinition owned(AuthenticatedUser user, String type, UUID id) {
        return store.get(accounts.currentAccount(user).getId(), type, id);
    }

    @Transactional
    public Detail create(AuthenticatedUser user, String type, Draft draft) {
        requireType(type);
        UUID account = accounts.currentAccount(user).getId();
        store.lockAccount(account);
        if (store.list(account, type).size() >= VariablePolicy.MAX_VARIABLES_PER_TYPE) {
            throw DeviceFailure.VARIABLE_LIMIT_REACHED.because("At most 100 variables per type");
        }
        UUID id = UUID.randomUUID();
        VariableContract contract = contract(id, VariablePolicy.INITIAL_REVISION, draft);
        VariableValidation.contract(contract);
        VariableDefinition definition = new VariableDefinition(
            id,
            account,
            type,
            contract.key(),
            contract.label(),
            contract.origin(),
            contract.unit(),
            VariablePolicy.INITIAL_DEFINITION_VERSION,
            false,
            null
        );
        try {
            store.insert(definition, user.id());
        } catch (DuplicateKeyException failure) {
            throw DeviceFailure.VARIABLE_KEY_EXISTS.because("Variable key already exists");
        }
        store.insertRevision(
            id,
            new VariableRevision(
                VariablePolicy.INITIAL_REVISION,
                VariableRevisionState.DRAFT,
                digest(contract),
                contract
            ),
            user.id()
        );
        return detail(user, type, id);
    }

    @Transactional
    public Detail revise(AuthenticatedUser user, String type, UUID id, Draft draft) {
        VariableDefinition definition = locked(user, type, id);
        requireMutable(definition);
        requireVersion(definition, draft.expectedVersion());
        if (
            !definition.key().equals(draft.key()) ||
            definition.origin() != draft.origin() ||
            !definition.unit().equals(draft.unit())
        ) {
            throw DeviceFailure.VARIABLE_IDENTITY_FIXED.because(
                "Key, origin and unit require a new definition"
            );
        }
        int revision = store.revisions(id).size() + 1;
        if (revision > VariablePolicy.MAX_REVISIONS) {
            throw DeviceFailure.VARIABLE_REVISION_LIMIT_REACHED.because("Revision limit exceeded");
        }
        VariableContract contract = contract(id, revision, draft);
        VariableValidation.contract(contract);
        store.advance(id, definition.version(), user.id(), false, definition.defaultRevision());
        store.insertRevision(
            id,
            new VariableRevision(revision, VariableRevisionState.DRAFT, digest(contract), contract),
            user.id()
        );
        store.rename(id, contract.label());
        return detail(user, type, id);
    }

    @Transactional
    public Detail publish(AuthenticatedUser user, String type, UUID id, Publication request) {
        VariableDefinition definition = locked(user, type, id);
        requireMutable(definition);
        requireVersion(definition, request.expectedVersion());
        VariableRevision revision = store.revision(id, request.revision());
        VariableValidation.contract(revision.contract());
        store.publish(id, request.revision(), user.id());
        store.advance(
            id,
            definition.version(),
            user.id(),
            false,
            request.makeDefault()
                ? Integer.valueOf(request.revision())
                : definition.defaultRevision()
        );
        return detail(user, type, id);
    }

    @Transactional
    public VariableDefinition archive(
        AuthenticatedUser user,
        String type,
        UUID id,
        int expectedVersion
    ) {
        VariableDefinition definition = locked(user, type, id);
        requireMutable(definition);
        requireVersion(definition, expectedVersion);
        store.advance(id, expectedVersion, user.id(), true, null);
        events.publishEvent(new Archived(id, user.id()));
        return owned(user, type, id);
    }

    private VariableDefinition locked(AuthenticatedUser user, String type, UUID id) {
        UUID account = accounts.currentAccount(user).getId();
        store.lockAccount(account);
        return store.get(account, type, id);
    }

    public record Archived(UUID variableId, UUID actor) {}

    private void requireType(String type) {
        if (type == null || !types.exists(type)) {
            throw DeviceFailure.DEVICE_TYPE_NOT_FOUND.because("Device type not found");
        }
    }

    private void requireMutable(VariableDefinition definition) {
        if (definition.archived()) {
            throw DeviceFailure.VARIABLE_ARCHIVED.because("Variable archived");
        }
    }

    private void requireVersion(VariableDefinition definition, Integer expected) {
        if (expected == null || expected != definition.version()) {
            throw DeviceFailure.VARIABLE_CHANGED.because("Variable changed; reload");
        }
    }

    private VariableContract contract(UUID id, int revision, Draft draft) {
        if (draft == null) {
            throw new InvalidRequestException(DeviceMessages.VARIABLE_DRAFT_REQUIRED);
        }
        return new VariableContract(
            id,
            revision,
            draft.key(),
            draft.label(),
            draft.origin(),
            draft.unit(),
            VariableLanguage.VERSION,
            draft.inputs(),
            draft.expression(),
            draft.minimum(),
            draft.maximum()
        );
    }

    private String digest(Object value) {
        try {
            byte[] bytes = mapper
                .writer()
                .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsString(value)
                .getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(
                MessageDigest.getInstance(CONTRACT_DIGEST_ALGORITHM).digest(bytes)
            );
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Cannot hash variable contract", failure);
        }
    }
}
