package com.voltcanary.dashboard.application;

import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardCatalogLimits;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardPermission;
import com.voltcanary.dashboard.domain.DashboardRecords.Dashboard;
import com.voltcanary.dashboard.domain.DashboardStatus;
import com.voltcanary.dashboard.query.WidgetManifests;
import com.voltcanary.dashboard.sharing.DashboardSharing;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** One dashboard as its viewer may see it: the definition, the permissions and the draft version. */
@Service
@RequiredArgsConstructor
public class DashboardViews {

    public record DashboardView(
        Dashboard dashboard,
        DashboardDefinition definition,
        int revision,
        List<DashboardPermission> permissions,
        UUID draftEtag,
        List<String> unsupportedWidgetIds
    ) {}

    private final DashboardCatalog catalog;
    private final DashboardDrafts drafts;
    private final DashboardSharing sharing;
    private final WidgetManifests manifests;

    /** @param revision the revision to show, or null for the published one */
    public DashboardView read(DashboardActor actor, UUID id, Integer revision) {
        Dashboard dashboard = catalog.get(actor, id);
        int shown = revision == null ? dashboard.publishedRevision() : revision;
        List<DashboardPermission> granted = granted(actor, dashboard);
        DashboardDefinition definition = definition(actor, id, shown);
        return new DashboardView(
            dashboard,
            definition,
            shown,
            withRestore(granted, dashboard),
            draftEtag(actor, id, granted),
            definition == null ? List.of() : unsupportedWidgets(definition)
        );
    }

    private List<DashboardPermission> granted(DashboardActor actor, Dashboard dashboard) {
        boolean owner =
            dashboard.ownerUserId().equals(actor.userId()) &&
            dashboard.accountId().equals(actor.accountId());
        return Stream.concat(
            catalog
                .permissions(actor, dashboard.id())
                .stream()
                .map(DashboardCapability::permission),
            owner ? Stream.of(DashboardPermission.DELETE) : Stream.empty()
        )
            .distinct()
            .toList();
    }

    private static List<DashboardPermission> withRestore(
        List<DashboardPermission> granted,
        Dashboard dashboard
    ) {
        if (
            dashboard.status() == DashboardStatus.ACTIVE ||
            !granted.contains(DashboardPermission.ARCHIVE)
        ) {
            return granted;
        }
        return Stream.concat(granted.stream(), Stream.of(DashboardPermission.RESTORE))
            .distinct()
            .toList();
    }

    private DashboardDefinition definition(DashboardActor actor, UUID id, int revision) {
        if (revision == DashboardCatalogLimits.UNPUBLISHED_REVISION) {
            return null;
        }
        return sharing.viewerDefinition(actor, id, catalog.definition(actor, id, revision));
    }

    private UUID draftEtag(DashboardActor actor, UUID id, List<DashboardPermission> granted) {
        if (granted.contains(DashboardPermission.EDIT)) {
            return drafts.get(actor, id).etag();
        }
        if (granted.contains(DashboardPermission.ARCHIVE)) {
            return drafts.lifecycleEtag(actor, id);
        }
        return null;
    }

    private List<String> unsupportedWidgets(DashboardDefinition definition) {
        return definition
            .widgets()
            .stream()
            .filter(widget ->
                manifests
                    .find(widget.type(), widget.typeVersion())
                    .map(manifest -> !manifest.supported())
                    .orElse(true)
            )
            .map(DashboardDefinition.Widget::id)
            .toList();
    }
}
