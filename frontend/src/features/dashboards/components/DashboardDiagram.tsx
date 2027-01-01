import { Visualization, diagramEvidence } from "../model/dashboardVisualization";
import { WidgetType, type WidgetQueryPanel } from "../../../dashboards/dashboardQueriesApi";
import i18n from "../../../i18n";
import { useTranslation } from "react-i18next";
import { useChartViewport } from "../hooks/useChartViewport";
import { useState } from "react";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";

const colors = ["#3b82f6", "#f59e0b", "#94a3b8", "#8b5cf6", "#14b8a6"];
/** SVG follows the existing telemetry renderer; no separate chart dependency or query. */
export function DashboardDiagram({
  widget,
  panel,
  kind,
}: {
  widget: DashboardWidget;
  panel: WidgetQueryPanel;
  kind: Visualization;
}) {
  const { t } = useTranslation();
  const { ref, width, height } = useChartViewport();
  const left = 52,
    right = width - 16,
    top = 20,
    bottom = height - 30,
    plotWidth = right - left,
    plotHeight = bottom - top;
  const evidence = diagramEvidence(widget, panel);
  const [focused, setFocused] = useState<number | null>(null);
  if (evidence.reason)
    return (
      <span className="dashboard-state-badge" role="status">
        {evidence.reason}
      </span>
    );
  const { values, total } = evidence,
    circular = kind === Visualization.PIE || kind === Visualization.DONUT;
  const min = Math.min(0, ...values.map((item) => item.value)),
    max = Math.max(1, ...values.map((item) => item.value));
  const y = (value: number) => bottom - ((value - min) / (max - min)) * plotHeight;
  const x = (index: number) => {
    const at = values[index].at;
    return at && panel.time
      ? left +
          ((Date.parse(at) - Date.parse(panel.time.from)) /
            Math.max(1, Date.parse(panel.time.to) - Date.parse(panel.time.from))) *
            plotWidth
      : left + (index / Math.max(1, values.length - 1)) * plotWidth;
  };
  /** Milliseconds between two neighbouring samples, or null when either has no time. */
  const interval = (index: number) => {
    const from = values[index - 1].at,
      to = values[index].at;
    return from && to ? Date.parse(to) - Date.parse(from) : null;
  };
  const intervals = values
    .slice(1)
    .map((_, index) => interval(index + 1))
    .filter((v) => v !== null)
    .filter((v) => v > 0)
    .sort((a, b) => a - b);
  const device = Array.isArray(panel.data?.devices)
    ? (panel.data.devices as Record<string, unknown>[])[0]
    : undefined;
  const cadence =
    typeof device?.cadenceSeconds === "number"
      ? device.cadenceSeconds * 1000
      : (intervals[Math.floor(intervals.length / 2)] ?? 0);
  const gapThreshold = Math.max(900000, cadence * 3);
  const recordedGaps = values.some((v) => v.gap) || intervals.some((v) => v > gapThreshold);
  const disconnected = (index: number) =>
    index === 0 ||
    values[index].gap ||
    values[index - 1].gap ||
    (interval(index) ?? 0) > gapThreshold;
  let offset = 0;
  const accessible = (index: number) =>
    `${values[index].label}: ${values[index].value.toLocaleString(i18n.resolvedLanguage)} ${values[index].unit}${circular ? ` (${((values[index].value / (total ?? 1)) * 100).toFixed(1)}%)` : ""}`;
  return (
    <div
      className={`dashboard-diagram ${circular && widget.presentation.showLegend === true ? "dashboard-diagram-circular" : ""}`}
    >
      {evidence.partial ? (
        <span className="dashboard-state-badge">{t("features.partialAuthorizedScope")}</span>
      ) : null}
      {recordedGaps ? (
        <span className="dashboard-state-badge">{t("features.recordedGaps")}</span>
      ) : null}
      <svg
        ref={ref}
        viewBox={circular ? "45 0 110 100" : `0 0 ${width} ${height}`}
        preserveAspectRatio={circular ? "xMidYMid meet" : "none"}
        role="group"
        aria-label={t("features.valueRecordedEvidence", { value0: kind })}
      >
        {!circular &&
        kind !== Visualization.STACKED_BAR &&
        kind !== Visualization.HORIZONTAL_BAR &&
        widget.presentation.showAxes !== false ? (
          <g className="dashboard-diagram-axis" aria-hidden="true">
            {[0, 0.5, 1].map((fraction) => {
              const value = min + (max - min) * fraction;
              return (
                <g key={fraction}>
                  <line x1={left} x2={right} y1={y(value)} y2={y(value)} />
                  <text x={left - 8} y={y(value) + 4} textAnchor="end">
                    {value.toLocaleString(i18n.resolvedLanguage, {
                      maximumFractionDigits: 1,
                      notation: "compact",
                    })}
                  </text>
                </g>
              );
            })}
            <text x={left} y={height - 8}>
              {panel.time
                ? new Date(panel.time.from).toLocaleTimeString(i18n.resolvedLanguage, {
                    hour: "2-digit",
                    minute: "2-digit",
                  })
                : ""}
            </text>
            <text x={right} y={height - 8} textAnchor="end">
              {panel.time
                ? new Date(panel.time.to).toLocaleTimeString(i18n.resolvedLanguage, {
                    hour: "2-digit",
                    minute: "2-digit",
                  })
                : ""}
            </text>
            <text x={left} y="12">
              {values[0]?.unit}
            </text>
          </g>
        ) : null}
        {circular ? (
          values.map((item, index) => {
            const fraction = item.value / (total ?? 1),
              start = offset;
            offset += fraction;
            const polar = (v: number) => [
              100 + 44 * Math.sin(v * 2 * Math.PI),
              50 - 44 * Math.cos(v * 2 * Math.PI),
            ];
            const a = polar(start),
              b = polar(offset);
            return (
              <g
                key={item.label}
                tabIndex={0}
                role="img"
                aria-label={accessible(index)}
                onFocus={() => setFocused(index)}
                onBlur={() => setFocused(null)}
                onMouseEnter={() => setFocused(index)}
                onMouseLeave={() => setFocused(null)}
              >
                {fraction === 1 ? (
                  <circle cx="100" cy="50" r="44" fill={colors[index % colors.length]} />
                ) : fraction > 0 ? (
                  <path
                    d={`M100 50 L${a.join(" ")} A44 44 0 ${fraction > 0.5 ? 1 : 0} 1 ${b.join(" ")} Z`}
                    fill={colors[index % colors.length]}
                  />
                ) : null}
                <title>{accessible(index)}</title>
              </g>
            );
          })
        ) : kind === Visualization.STACKED_BAR ? (
          values.map((item, index) => {
            const start = offset;
            offset += item.value / (total ?? 1);
            return (
              <rect
                key={item.label}
                x={left + start * plotWidth}
                y={top}
                width={(item.value / (total ?? 1)) * plotWidth}
                height={plotHeight}
                fill={colors[index % colors.length]}
                tabIndex={0}
                role="img"
                aria-label={accessible(index)}
                onFocus={() => setFocused(index)}
                onBlur={() => setFocused(null)}
                onMouseEnter={() => setFocused(index)}
                onMouseLeave={() => setFocused(null)}
              />
            );
          })
        ) : (
          <>
            {kind === Visualization.AREA &&
              values.map((item, index) =>
                disconnected(index) ? null : (
                  <path
                    key={index}
                    d={`M${x(index - 1)} ${y(0)} L${x(index - 1)} ${y(values[index - 1].value)} L${x(index)} ${y(item.value)} L${x(index)} ${y(0)} Z`}
                    fill="currentColor"
                    opacity="0.18"
                  />
                ),
              )}
            {(kind === Visualization.LINE || kind === Visualization.AREA) &&
              values.map((item, index) =>
                disconnected(index) ? null : (
                  <line
                    key={index}
                    x1={x(index - 1)}
                    y1={y(values[index - 1].value)}
                    x2={x(index)}
                    y2={y(item.value)}
                    stroke="currentColor"
                    strokeWidth="2"
                    vectorEffect="non-scaling-stroke"
                  />
                ),
              )}
            {values.map((item, index) => (
              <g
                key={index}
                tabIndex={0}
                role="img"
                aria-label={accessible(index)}
                onFocus={() => setFocused(index)}
                onBlur={() => setFocused(null)}
                onMouseEnter={() => setFocused(index)}
                onMouseLeave={() => setFocused(null)}
              >
                {kind === Visualization.HORIZONTAL_BAR ? (
                  <rect
                    x={left + ((Math.min(0, item.value) - min) / (max - min)) * plotWidth}
                    y={top + (index / values.length) * plotHeight}
                    width={(Math.abs(item.value) / (max - min)) * plotWidth}
                    height={Math.max(1, (plotHeight * 0.8) / values.length)}
                    fill={colors[index % colors.length]}
                  />
                ) : kind === Visualization.BAR ? (
                  <rect
                    x={left + (index / values.length) * plotWidth}
                    y={Math.min(y(item.value), y(0))}
                    width={Math.max(1, (plotWidth * 0.8) / values.length)}
                    height={Math.abs(y(item.value) - y(0))}
                    fill={colors[index % colors.length]}
                  />
                ) : (
                  <circle cx={x(index)} cy={y(item.value)} r="3" fill="currentColor" />
                )}
                <title>{accessible(index)}</title>
              </g>
            ))}
          </>
        )}
        {kind === Visualization.DONUT ? (
          <circle cx="100" cy="50" r="27" fill="var(--panel-bg, #fff)" pointerEvents="none" />
        ) : null}
      </svg>
      {focused !== null ? <output>{accessible(focused)}</output> : null}
      {circular && total !== undefined ? (
        <p className="dashboard-diagram-total">
          <strong>
            {total.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 1 })}
          </strong>{" "}
          {widget.type === WidgetType.ENERGY_PERIOD
            ? t("features.kwhCoveredConsumption")
            : t("features.equipmentInThisScope")}
        </p>
      ) : null}
      {widget.presentation.showLegend === true ? (
        <ul className="dashboard-diagram-legend">
          {values.map((item, index) => (
            <li key={index} title={accessible(index)}>
              <span
                className="dashboard-diagram-swatch"
                style={{ background: colors[index % colors.length] }}
                aria-hidden="true"
              />
              {widget.type === WidgetType.TIME_SERIES && item.at
                ? new Date(item.at).toLocaleTimeString(i18n.resolvedLanguage, {
                    hour: "2-digit",
                    minute: "2-digit",
                  })
                : item.label.replace(/^DEMO /, "")}
              : {item.value.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 1 })}{" "}
              {item.unit}
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}
