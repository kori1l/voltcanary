package com.voltcanary.dashboard.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.voltcanary.dashboard.application.DashboardCatalog;
import com.voltcanary.dashboard.application.DashboardDrafts;
import com.voltcanary.dashboard.application.DashboardLifecycle;
import com.voltcanary.dashboard.domain.DashboardCapability;
import com.voltcanary.dashboard.domain.DashboardCatalogLimits;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardPermission;
import com.voltcanary.dashboard.domain.DashboardRecords.Cursor;
import com.voltcanary.dashboard.domain.DashboardRecords.Dashboard;
import com.voltcanary.dashboard.domain.DashboardStatus;
import com.voltcanary.dashboard.domain.DashboardStatusFilter;
import com.voltcanary.dashboard.port.DashboardOwnership;
import java.beans.PropertyEditorSupport;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/dashboards")
@RequiredArgsConstructor
public class DashboardCatalogController {

    private static final String DEFAULT_STATUS_FILTER = "ACTIVE";

    private static final int MAX_CURSOR_LENGTH = 160;
    private static final int CURSOR_COMPONENTS = 2;

    private static final int DEFAULT_CATALOG_PAGE_SIZE = 20;

    public record CatalogPage(List<Dashboard> items, boolean hasNext, String nextCursor) {}

    public record DashboardView(
        Dashboard dashboard,
        DashboardDefinition definition,
        int revision,
        List<DashboardPermission> permissions,
        UUID draftEtag,
        List<String> unsupportedWidgetIds
    ) {}

    private final DashboardOwnership ownership;
    private final DashboardCatalog catalog;
    private final DashboardDrafts drafts;
    private final DashboardLifecycle lifecycle;
    private final DashboardRequestDecoder decoder;
    private final com.voltcanary.dashboard.query.WidgetManifests manifests;
    private final com.voltcanary.dashboard.sharing.DashboardSharing sharing;

    @InitBinder
    public void bindCatalogFilter(WebDataBinder binder) {
        // A property editor prevents Spring's fallback enum conversion from trimming rejected input.
        binder.registerCustomEditor(
            DashboardStatusFilter.class,
            new PropertyEditorSupport() {
                @Override
                public void setAsText(String value) {
                    setValue(DashboardStatusFilter.valueOf(value));
                }
            }
        );
    }

    @GetMapping
    public CatalogPage list(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestParam(
            value = "status",
            defaultValue = DEFAULT_STATUS_FILTER
        ) DashboardStatusFilter status,
        @RequestParam(value = "limit", defaultValue = "" + DEFAULT_CATALOG_PAGE_SIZE) int limit,
        @RequestParam(value = "cursor", required = false) String cursor
    ) {
        var actor = ownership.resolve(authorization);
        List<Dashboard> loaded = catalog.list(actor, status, cursor(cursor), limit);
        boolean hasNext = loaded.size() > limit;
        List<Dashboard> visible = hasNext ? loaded.subList(0, limit) : loaded;
        Dashboard last = visible.isEmpty() ? null : visible.getLast();
        String next =
            hasNext && last != null
                ? Base64.getUrlEncoder()
                      .withoutPadding()
                      .encodeToString(
                          (last.createdAt() + "|" + last.id()).getBytes(StandardCharsets.UTF_8)
                      )
                : null;
        return new CatalogPage(visible, hasNext, next);
    }

    @PostMapping
    public ResponseEntity<Dashboard> create(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestHeader(value = "Idempotency-Key", required = false) String key,
        @RequestBody JsonNode body
    ) {
        var actor = ownership.resolve(authorization);
        return ResponseEntity.status(HttpStatus.CREATED).body(
            catalog.create(actor, authorization, key, body, decoder.definition(body))
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<DashboardView> get(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestParam(value = "revision", required = false) Integer revision
    ) {
        var actor = ownership.resolve(authorization);
        Dashboard dashboard = catalog.get(actor, id);
        int requested = revision == null ? dashboard.publishedRevision() : revision;
        List<DashboardPermission> permissions = catalog
            .permissions(actor, id)
            .stream()
            .map(DashboardCapability::permission)
            .toList();
        if (
            dashboard.ownerUserId().equals(actor.userId()) &&
            dashboard.accountId().equals(actor.accountId())
        ) {
            permissions = java.util.stream.Stream.concat(
                permissions.stream(),
                java.util.stream.Stream.of(DashboardPermission.DELETE)
            )
                .distinct()
                .toList();
        }
        DashboardDefinition definition =
            requested == DashboardCatalogLimits.UNPUBLISHED_REVISION
                ? null
                : catalog.definition(actor, id, requested);
        if (sharing != null && definition != null) definition = sharing.viewerDefinition(
            actor,
            id,
            definition
        );
        UUID draftEtag = permissions.contains(DashboardPermission.EDIT)
            ? drafts.get(actor, id).etag()
            : permissions.contains(DashboardPermission.ARCHIVE)
              ? drafts.lifecycleEtag(actor, id)
              : null;
        if (
            dashboard.status() != DashboardStatus.ACTIVE &&
            permissions.contains(DashboardPermission.ARCHIVE)
        ) permissions = java.util.stream.Stream.concat(
            permissions.stream(),
            java.util.stream.Stream.of(DashboardPermission.RESTORE)
        )
            .distinct()
            .toList();
        return ResponseEntity.ok()
            .eTag(id + "-r" + requested + "-" + dashboard.status())
            .body(
                new DashboardView(
                    dashboard,
                    definition,
                    requested,
                    permissions,
                    draftEtag,
                    definition == null
                        ? List.of()
                        : definition
                              .widgets()
                              .stream()
                              .filter(widget ->
                                  manifests
                                      .find(widget.type(), widget.typeVersion())
                                      .map(manifest -> !manifest.supported())
                                      .orElse(true)
                              )
                              .map(DashboardDefinition.Widget::id)
                              .toList()
                )
            );
    }

    @GetMapping("/creation-receipt")
    public Dashboard receipt(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestHeader(value = "Idempotency-Key", required = false) String key
    ) {
        return catalog.creationReceipt(ownership.resolveReadOnly(authorization), key);
    }

    @PostMapping("/{id}/copy")
    public ResponseEntity<Dashboard> copy(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestHeader(value = "Idempotency-Key", required = false) String key,
        @RequestBody JsonNode body
    ) {
        var actor = ownership.resolve(authorization);
        decoder.validateRequest(body);
        return ResponseEntity.status(HttpStatus.CREATED).body(
            catalog.copy(actor, authorization, id, key, body, body.path("name").asText())
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestHeader(value = "If-Match", required = false) String ifMatch
    ) {
        lifecycle.delete(ownership.resolve(authorization), id, ifMatch);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/archive")
    public Dashboard archive(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestHeader(value = "If-Match", required = false) String ifMatch
    ) {
        return lifecycle.transition(ownership.resolve(authorization), id, ifMatch, true);
    }

    @PostMapping("/{id}/restore")
    public Dashboard restore(
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @PathVariable("id") UUID id,
        @RequestHeader(value = "If-Match", required = false) String ifMatch
    ) {
        return lifecycle.transition(ownership.resolve(authorization), id, ifMatch, false);
    }

    private Cursor cursor(String value) {
        if (value == null) {
            return null;
        }
        try {
            if (value.length() > MAX_CURSOR_LENGTH) {
                throw new IllegalArgumentException();
            }
            String decoded = new String(
                Base64.getUrlDecoder().decode(value),
                StandardCharsets.UTF_8
            );
            String[] parts = decoded.split("\\|", -1);
            if (parts.length != CURSOR_COMPONENTS) {
                throw new IllegalArgumentException();
            }
            return new Cursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
        } catch (RuntimeException exception) {
            throw new DashboardFailure("VALIDATION_ERROR", "Invalid catalog cursor", "cursor");
        }
    }
}
