package com.voltcanary.device.configurable.application;

import com.voltcanary.common.events.identity.AccountStatus;
import com.voltcanary.device.configurable.domain.NativeDatasetAction;
import com.voltcanary.device.configurable.port.NativeDatasetCatalog;
import com.voltcanary.device.configurable.port.NativeOwnerMetadata;
import com.voltcanary.device.i18n.DeviceMessages;
import com.voltcanary.device.security.AuthenticatedUser;
import com.voltcanary.device.service.AccountService;
import com.voltcanary.vcl.VclDatasetDescription;
import com.voltcanary.vcl.VclException;
import com.voltcanary.vcl.VclStorageMode;
import com.voltcanary.vcl.VclType;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DatasetDescriptions {

    private static final String DATASET_ACTIONS_PROFILE = "dataset-actions-1";
    private static final long CURRENT_SCHEMA_REVISION = 0L;
    private static final int MAX_LISTED_DATASETS = 100;

    public record Summary(UUID id, long schemaRevision, String label) {}

    public record Capabilities(
        String profile,
        UUID datasetId,
        long schemaRevision,
        UUID generation,
        VclStorageMode sourceMode,
        Set<NativeDatasetAction> actions,
        Map<NativeDatasetAction, String> unavailableReasons
    ) {}

    private final AccountService accounts;
    private final NativeDatasetCatalog catalog;
    private final NativeOwnerMetadata ownerMetadata;

    public VclDatasetDescription describe(AuthenticatedUser user, UUID id, long revision) {
        return describe(user.id(), id, revision);
    }

    public Capabilities capabilities(AuthenticatedUser user, UUID id) {
        var dataset = describe(user, id, CURRENT_SCHEMA_REVISION);
        var actions = EnumSet.of(
            NativeDatasetAction.QUERY,
            NativeDatasetAction.INSERT,
            NativeDatasetAction.UPDATE,
            NativeDatasetAction.DELETE,
            NativeDatasetAction.MIGRATE,
            NativeDatasetAction.SHARE,
            NativeDatasetAction.DASHBOARD
        );
        var reasons = new EnumMap<NativeDatasetAction, String>(NativeDatasetAction.class);
        if (!dataset.definition().path("keyFieldIds").isEmpty()) {
            actions.add(NativeDatasetAction.IMPORT);
        } else {
            reasons.put(
                NativeDatasetAction.IMPORT,
                DeviceMessages.NATIVE_IMPORT_REQUIRES_BUSINESS_KEYS.text()
            );
        }
        if (dataset.historyReady()) {
            actions.add(NativeDatasetAction.HISTORY);
        } else {
            reasons.put(
                NativeDatasetAction.HISTORY,
                DeviceMessages.NATIVE_HISTORY_UNAVAILABLE.text()
            );
        }
        if (
            StreamSupport.stream(dataset.definition().path("fields").spliterator(), false).anyMatch(
                field -> VclType.from(field).kind() == VclType.Kind.INTERVAL
            )
        ) {
            actions.add(NativeDatasetAction.TEMPORAL_QUERY);
        } else {
            reasons.put(
                NativeDatasetAction.TEMPORAL_QUERY,
                DeviceMessages.NATIVE_TEMPORAL_QUERY_REQUIRES_INTERVAL.text()
            );
        }
        return new Capabilities(
            DATASET_ACTIONS_PROFILE,
            id,
            dataset.schemaRevision(),
            dataset.generation(),
            VclStorageMode.NATIVE,
            Set.copyOf(actions),
            Map.copyOf(reasons)
        );
    }

    public VclDatasetDescription describeForAccount(
        UUID actor,
        UUID expectedAccount,
        UUID id,
        long revision
    ) {
        requireAccount(actor, expectedAccount);
        var result = describe(actor, id, revision);
        requireAccount(actor, expectedAccount);
        return result;
    }

    private void requireAccount(UUID actor, UUID expectedAccount) {
        var account = accounts
            .findByUserId(actor)
            .orElseThrow(() -> new VclException("ACCOUNT_SETUP_REQUIRED", ""));
        if (
            !account.getId().equals(expectedAccount) || account.getStatus() != AccountStatus.ACTIVE
        ) {
            throw new VclException("ACCOUNT_ACCESS_REVOKED", "");
        }
    }

    public List<Summary> list(AuthenticatedUser actor) {
        var account = accounts
            .findByUserId(actor.id())
            .orElseThrow(() -> new VclException("ACCOUNT_SETUP_REQUIRED", ""));
        var metadata = ownerMetadata.forActor(account.getId(), actor.id());
        String scope = metadata.accessScopeDigest();
        var result = catalog
            .list(account.getId(), MAX_LISTED_DATASETS)
            .stream()
            .map(dataset ->
                new Summary(
                    dataset.schema().id(),
                    dataset.schema().revision(),
                    dataset.schema().definition().path("label").asText()
                )
            )
            .toList();
        if (!scope.equals(metadata.accessScopeDigest())) {
            throw new VclException("ACCESS_SCOPE_CHANGED", "");
        }
        return result;
    }

    public List<NativeDatasetCatalog.ArchivedTable> archived(AuthenticatedUser actor) {
        var account = accounts
            .findByUserId(actor.id())
            .orElseThrow(() -> new VclException("ACCOUNT_SETUP_REQUIRED", ""));
        return catalog.archived(account.getId(), actor.id());
    }

    public VclDatasetDescription describe(UUID actor, UUID id, long revision) {
        var account = accounts
            .findByUserId(actor)
            .orElseThrow(() -> new VclException("ACCOUNT_SETUP_REQUIRED", ""));
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new VclException("ACCOUNT_ACCESS_REVOKED", "");
        }
        var metadata = ownerMetadata.forActor(account.getId(), actor);
        String before = metadata.accessScopeDigest();
        var dataset = (
            revision == CURRENT_SCHEMA_REVISION
                ? catalog.current(account.getId(), id)
                : catalog.ready(account.getId(), id, revision)
        ).orElseThrow(() -> new VclException("DATASET_UNAVAILABLE", ""));
        boolean historyReady = ownerMetadata.historyReady(dataset);
        if (!before.equals(metadata.accessScopeDigest())) {
            throw new VclException("ACCESS_SCOPE_CHANGED", "");
        }
        return new VclDatasetDescription(
            id,
            dataset.schema().revision(),
            dataset.metadata(),
            dataset.schema().digest(),
            before,
            dataset.generation(),
            dataset.dataVersion(),
            Set.copyOf(dataset.schema().indexes()),
            "native-dense-1",
            true,
            historyReady,
            ownerMetadata.queryCapabilities()
        );
    }
}
