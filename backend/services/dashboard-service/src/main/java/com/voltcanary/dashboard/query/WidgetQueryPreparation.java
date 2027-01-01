package com.voltcanary.dashboard.query;

import com.voltcanary.dashboard.contract.QueryTypes;
import com.voltcanary.dashboard.contract.QueryTypes.Config;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.contract.QueryTypes.Manifest;
import com.voltcanary.dashboard.contract.QueryTypes.RuntimeContext;
import com.voltcanary.dashboard.domain.DashboardActor;
import com.voltcanary.dashboard.domain.DashboardDefinition;
import com.voltcanary.dashboard.domain.DashboardDefinition.Widget;
import com.voltcanary.dashboard.domain.DashboardFailure;
import com.voltcanary.dashboard.domain.DashboardFailureCode;
import com.voltcanary.dashboard.domain.WidgetType;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ScopeSnapshot;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Validates widgets and renews source/account authority before any cache lookup. */
@Component
@RequiredArgsConstructor
public class WidgetQueryPreparation {

    private static final int NO_DEVICES = 0;

    private final WidgetManifests manifests;
    private final WidgetQueryDecoder decoder;
    private final WidgetScopeResolver scopes;
    private final QueryTimeResolver time;
    private final WidgetOwnerChecks owners;

    record Prepared(
        Widget widget,
        Config config,
        ScopeSnapshot scope,
        Frame frame,
        DashboardFailure failure
    ) {
        private static Prepared failed(Widget widget, DashboardFailure failure) {
            return new Prepared(widget, null, null, null, failure);
        }
    }

    /** What the widgets of one request share. The checks are null when the evidence is read. */
    private record Context(
        String authorization,
        DashboardActor actor,
        RuntimeContext runtime,
        RuntimeContext defaults,
        boolean runtimeTime,
        Instant asOf,
        Map<QueryTypes.Scope, ScopeSnapshot> scopeMemo,
        WidgetOwnerChecks.Session checks
    ) {}

    RuntimeContext runtime(DashboardWidgetQueries.Request request) {
        return decoder.runtime(request.runtimeContext());
    }

    List<Prepared> prepare(
        String authorization,
        DashboardActor actor,
        UUID id,
        DashboardWidgetQueries.Request request,
        DashboardDefinition definition,
        Instant asOf,
        boolean validateOnly
    ) {
        var context = new Context(
            authorization,
            actor,
            decoder.runtime(request.runtimeContext()),
            decoder.runtime(definition.defaultContext()),
            request.runtimeContext() != null && request.runtimeContext().hasNonNull("time"),
            asOf,
            new HashMap<>(),
            validateOnly ? owners.open(authorization, actor) : null
        );
        List<Prepared> prepared = new ArrayList<>();
        for (Widget widget : definition.widgets()) {
            if (request.widgetIds() != null && !request.widgetIds().contains(widget.id())) {
                continue;
            }
            prepared.add(prepareOrFail(context, id, widget));
        }
        return List.copyOf(prepared);
    }

    /** One broken widget does not hide the others, but an oversized request is refused as a whole. */
    private Prepared prepareOrFail(Context context, UUID dashboardId, Widget widget) {
        var manifest = manifests
            .find(widget.type(), widget.typeVersion())
            .filter(Manifest::supported);
        if (manifest.isEmpty()) {
            return Prepared.failed(
                widget,
                new DashboardFailure(
                    DashboardFailureCode.UNSUPPORTED_WIDGET,
                    "Widget version or dependency is unavailable"
                )
            );
        }
        try {
            return widget.kind().showsConfiguredEvidence()
                ? configured(context, widget)
                : bound(context, widget, manifest.get());
        } catch (DashboardFailure failure) {
            if (
                failure.code() == DashboardFailureCode.LIMIT_EXCEEDED &&
                !widget.kind().showsPositions()
            ) {
                throw failure;
            }
            return Prepared.failed(widget, failure);
        } catch (InterruptedException interrupted) {
            throw QueryFailureDiagnostics.interrupted();
        } catch (RuntimeException | ExecutionException | TimeoutException failure) {
            QueryFailureDiagnostics.unexpected(dashboardId, widget.id(), "prepare", failure);
            return Prepared.failed(
                widget,
                new DashboardFailure(
                    DashboardFailureCode.DEPENDENCY_UNAVAILABLE,
                    "Capability owner is unavailable"
                )
            );
        }
    }

    /** A table or a saved rule result brings its own selection, so there is no device scope. */
    private Prepared configured(Context context, Widget widget)
        throws InterruptedException, ExecutionException, TimeoutException
    {
        if (widget.kind() == WidgetType.CONFIGURED_RECORDS) {
            NativeDashboardRows.validate(widget.query());
        } else {
            DashboardRuleMeasure.parse(widget.query());
        }
        if (
            context.defaults().scope().workspaceId() != null ||
            context.runtime().scope().workspaceId() != null ||
            decoder.scope(widget.binding()).workspaceId() != null
        ) {
            throw new DashboardFailure(
                DashboardFailureCode.NO_ACCESS,
                "Configured evidence requires a private dashboard"
            );
        }
        if (context.checks() != null) {
            context.checks().configured(widget);
        }
        var scope = new ScopeSnapshot(
            context.actor().userId(),
            context.actor().accountId(),
            NO_DEVICES,
            NO_DEVICES,
            NO_DEVICES,
            List.of(),
            List.of(),
            false,
            context.asOf()
        );
        return new Prepared(widget, null, scope, null, null);
    }

    private Prepared bound(Context context, Widget widget, Manifest manifest)
        throws InterruptedException, ExecutionException, TimeoutException
    {
        Config config = decoder.config(widget, manifest);
        var binding = decoder.scope(widget.binding());
        ScopeSnapshot scope = scopes.capabilities(
            context.authorization(),
            context.actor(),
            scopes.resolve(
                context.authorization(),
                context.actor(),
                context.defaults().scope(),
                context.runtime().scope(),
                binding,
                context.scopeMemo(),
                widget.kind().showsPositions()
            ),
            widget.kind()
        );
        WidgetQueryRules.requireScope(widget, manifest, binding, scope);
        WidgetQueryRules.requireContent(widget, config, scope);
        Frame frame = time.resolve(
            context.runtimeTime() ? context.runtime().time() : context.defaults().time(),
            config.time(),
            config.compare(),
            context.asOf()
        );
        WidgetQueryRules.requirePeriod(widget.kind(), frame, context.asOf());
        Config authorized = WidgetQueryRules.authorizedSeries(widget.kind(), config, scope);
        if (context.checks() != null) {
            context.checks().evidence(widget, authorized, scope, frame);
        }
        return new Prepared(widget, authorized, scope, frame, null);
    }
}
