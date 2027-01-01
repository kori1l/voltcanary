package com.voltcanary.aiagent.domain.outcome;

import com.fasterxml.jackson.databind.node.IntNode;
import com.voltcanary.aiagent.domain.DashboardCompositionLimits;
import java.util.List;
import java.util.function.Consumer;

/** Valid grid geometry and only the reflow that a requested inventory, order or size change causes. */
final class LayoutChecks {

    private LayoutChecks() {}

    static void geometry(DashboardLayouts layouts, Consumer<VerificationFailure> failures) {
        for (var breakpoint : layouts.breakpoints()) {
            var placements = layouts.at(breakpoint);
            long filledRows = 0;
            for (int index = 0; index < placements.size(); index++) {
                var placement = placements.get(index);
                if (!inBounds(placement, breakpoint)) {
                    failures.accept(
                        failure(VerificationCheck.LAYOUT_BOUNDS, breakpoint, placement)
                    );
                }
                if (placements.subList(0, index).stream().anyMatch(placement::overlaps)) {
                    failures.accept(
                        failure(VerificationCheck.LAYOUT_OVERLAP, breakpoint, placement)
                    );
                }
                // Reading order visits rows from the top, so an uncovered row is a real gap.
                if (placement.y() > filledRows) {
                    failures.accept(failure(VerificationCheck.LAYOUT_GAP, breakpoint, placement));
                }
                filledRows = Math.max(filledRows, placement.bottom());
            }
        }
    }

    static void preservation(
        DashboardChangeMask mask,
        DefinitionView base,
        DefinitionView candidate,
        Consumer<VerificationFailure> failures
    ) {
        for (var breakpoint : DashboardBreakpoint.values()) {
            if (!mask.permitsReflow()) {
                if (
                    !JsonDifferences.same(
                        base.rawLayout(breakpoint),
                        candidate.rawLayout(breakpoint)
                    )
                ) {
                    failures.accept(
                        VerificationFailure.layout(
                            VerificationCheck.LAYOUT_PRESERVED,
                            breakpoint,
                            null
                        )
                    );
                }
                continue;
            }
            sizes(mask, breakpoint, base.layouts(), candidate.layouts(), failures);
            if (
                !untouchedOrder(mask, breakpoint, base, candidate).equals(
                    untouchedOrder(mask, breakpoint, candidate, base)
                )
            ) {
                failures.accept(
                    VerificationFailure.layout(
                        VerificationCheck.LAYOUT_ORDER_PRESERVED,
                        breakpoint,
                        null
                    )
                );
            }
            unaffectedPrefix(mask, breakpoint, base.layouts(), candidate.layouts(), failures);
        }
    }

    static void differences(
        DashboardLayouts base,
        DashboardLayouts candidate,
        Consumer<DashboardDifference> differences
    ) {
        for (var breakpoint : DashboardBreakpoint.values()) {
            for (var before : base.at(breakpoint)) {
                var after = candidate.find(breakpoint, before.widgetId());
                if (after == null) {
                    continue;
                }
                difference(
                    breakpoint,
                    before.widgetId(),
                    DashboardLayouts.X,
                    before.x(),
                    after.x(),
                    differences
                );
                difference(
                    breakpoint,
                    before.widgetId(),
                    DashboardLayouts.Y,
                    before.y(),
                    after.y(),
                    differences
                );
                difference(
                    breakpoint,
                    before.widgetId(),
                    DashboardLayouts.COLUMNS,
                    before.columns(),
                    after.columns(),
                    differences
                );
                difference(
                    breakpoint,
                    before.widgetId(),
                    DashboardLayouts.ROWS,
                    before.rows(),
                    after.rows(),
                    differences
                );
            }
        }
    }

    private static boolean inBounds(
        DashboardLayouts.Placement placement,
        DashboardBreakpoint breakpoint
    ) {
        return (
            placement.x() >= 0 &&
            placement.y() >= 0 &&
            placement.columns() > 0 &&
            placement.right() <= breakpoint.columns() &&
            placement.rows() >= DashboardCompositionLimits.MIN_HEIGHT_ROWS &&
            placement.rows() <= DashboardCompositionLimits.MAX_HEIGHT_ROWS
        );
    }

    private static void sizes(
        DashboardChangeMask mask,
        DashboardBreakpoint breakpoint,
        DashboardLayouts base,
        DashboardLayouts candidate,
        Consumer<VerificationFailure> failures
    ) {
        for (var before : base.at(breakpoint)) {
            var after = candidate.find(breakpoint, before.widgetId());
            if (after == null) {
                continue;
            }
            boolean width =
                before.columns() == after.columns() ||
                mask.permits(before.widgetId(), WidgetField.WIDTH);
            boolean height =
                before.rows() == after.rows() ||
                mask.permits(before.widgetId(), WidgetField.HEIGHT);
            if (!width || !height) {
                failures.accept(
                    failure(VerificationCheck.LAYOUT_SIZE_PRESERVED, breakpoint, before)
                );
            }
        }
    }

    /** Resizing never reorders. Only created or explicitly placed widgets may change their rank. */
    private static List<String> untouchedOrder(
        DashboardChangeMask mask,
        DashboardBreakpoint breakpoint,
        DefinitionView view,
        DefinitionView other
    ) {
        return view
            .layouts()
            .order(breakpoint)
            .stream()
            .filter(id -> other.widgets().containsKey(id) && !mask.movable(id))
            .toList();
    }

    /** Row packing depends only on earlier widgets, so nothing before the first change may move. */
    private static void unaffectedPrefix(
        DashboardChangeMask mask,
        DashboardBreakpoint breakpoint,
        DashboardLayouts base,
        DashboardLayouts candidate,
        Consumer<VerificationFailure> failures
    ) {
        var before = base.at(breakpoint);
        var after = candidate.at(breakpoint);
        for (int index = 0; index < Math.min(before.size(), after.size()); index++) {
            var old = before.get(index);
            var next = after.get(index);
            if (
                !old.widgetId().equals(next.widgetId()) ||
                mask.permits(old.widgetId(), WidgetField.WIDTH)
            ) {
                return;
            }
            if (old.x() != next.x() || old.y() != next.y()) {
                failures.accept(
                    failure(VerificationCheck.LAYOUT_POSITION_PRESERVED, breakpoint, old)
                );
            }
            if (mask.permits(old.widgetId(), WidgetField.HEIGHT)) {
                return;
            }
        }
    }

    private static void difference(
        DashboardBreakpoint breakpoint,
        String widgetId,
        String coordinate,
        int before,
        int after,
        Consumer<DashboardDifference> differences
    ) {
        if (before != after) {
            differences.accept(
                new DashboardDifference(
                    DashboardDifference.Kind.LAYOUT_PLACEMENT,
                    widgetId,
                    breakpoint,
                    List.of(coordinate),
                    IntNode.valueOf(before),
                    IntNode.valueOf(after)
                )
            );
        }
    }

    private static VerificationFailure failure(
        VerificationCheck check,
        DashboardBreakpoint breakpoint,
        DashboardLayouts.Placement placement
    ) {
        return VerificationFailure.layout(check, breakpoint, placement.widgetId());
    }
}
