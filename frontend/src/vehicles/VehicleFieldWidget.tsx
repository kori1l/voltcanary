import { WidgetType } from "../dashboards/dashboardQueriesApi";
import { PositionFreshness } from "./positionFreshnessContract";
import i18n from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { VehicleFieldChart } from "./VehicleFieldChart";
import type { DashboardWidget } from "../dashboards/dashboardsApi";
import type { PositionEvidence, PositionPoint } from "./positionApi";
import "./vehicle.css";

type Observed = { value: string | number | boolean; unit: string; label: string };
export function observedVehicleField(point: PositionPoint, key: string): Observed | null {
  const field = point.fields?.[key];
  if (
    field &&
    typeof field.value !== "object" &&
    (typeof field.value !== "number" || Number.isFinite(field.value))
  )
    return { value: field.value, label: field.label, unit: field.unit };
  const value = key.startsWith("transport.")
    ? point.transport?.[key.slice(10) as keyof NonNullable<PositionPoint["transport"]>]
    : point[key as keyof PositionPoint];
  if (
    typeof value !== "string" &&
    typeof value !== "boolean" &&
    !(typeof value === "number" && Number.isFinite(value))
  )
    return null;
  return { value, unit: key === "speedKmh" ? "km/h" : "", label: key };
}
export function VehicleFieldWidget({
  widget,
  evidence,
}: {
  widget: DashboardWidget;
  evidence: PositionEvidence | null;
}) {
  const { t } = useTranslation();
  const key = String(widget.presentation.vehicleField ?? ""),
    latest = evidence?.latest;
  const format = (field: Observed) =>
    typeof field.value === "boolean"
      ? String(
          field.value
            ? (widget.presentation.trueLabel ??
                (key.endsWith("doorsOpen") ? t("vehicles.open") : t("vehicles.yes")))
            : (widget.presentation.falseLabel ??
                (key.endsWith("doorsOpen") ? t("vehicles.closed") : t("vehicles.no"))),
        )
      : typeof field.value === "number"
        ? field.value.toLocaleString(i18n.resolvedLanguage, { maximumFractionDigits: 1 })
        : field.value;
  if (!key) return <p role="status">{t("vehicles.selectAVehicleFieldInPanelSettings")}</p>;
  if (widget.type === WidgetType.VEHICLE_TIMELINE) {
    const samples = (evidence?.history.points ?? [])
      .map((point) => ({ point, field: observedVehicleField(point, key) }))
      .filter((sample): sample is { point: PositionPoint; field: Observed } => !!sample.field)
      .sort((a, b) => Date.parse(b.point.recordedAt) - Date.parse(a.point.recordedAt));
    if (widget.presentation.visualization === "line")
      return (
        <VehicleFieldChart
          title={widget.title}
          from={evidence?.history.from}
          to={evidence?.history.to}
          samples={(evidence?.history.points ?? []).map((point) => {
            const field = observedVehicleField(point, key);
            return { at: point.recordedAt, value: field?.value ?? null };
          })}
          falseLabel={String(
            widget.presentation.falseLabel ??
              (key.endsWith("doorsOpen") ? t("vehicles.closed") : t("vehicles.no")),
          )}
          trueLabel={String(
            widget.presentation.trueLabel ??
              (key.endsWith("doorsOpen") ? t("vehicles.open") : t("vehicles.yes")),
          )}
          truncated={evidence?.history.truncated === true}
        />
      );
    return (
      <div className="vehicle-field-history">
        {!samples.length ? (
          <p role="status">{t("vehicles.noRecordedStatesForTheSelectedInterval")}</p>
        ) : (
          <ol aria-label={widget.title}>
            {samples.map(({ point, field }, index) => (
              <li key={`${point.recordedAt}:${index}`}>
                <time dateTime={point.recordedAt}>
                  {new Date(point.recordedAt).toLocaleString(i18n.resolvedLanguage)}
                </time>
                <strong
                  className={
                    typeof field.value === "boolean"
                      ? field.value
                        ? "state-on"
                        : "state-off"
                      : undefined
                  }
                >
                  {format(field)} {field.unit}
                </strong>
              </li>
            ))}
          </ol>
        )}
        <small>{t("vehicles.recordedObservationsStateBetweenMeasurementsIsUnknown")}</small>
        {evidence?.history.truncated ? (
          <p role="status">
            {t("vehicles.showingTheLatest1000ObservationsNarrowTheIntervalForThe")}
          </p>
        ) : null}
      </div>
    );
  }
  const position = latest?.position,
    field = position ? observedVehicleField(position, key) : null;
  const stale = latest?.freshness !== PositionFreshness.FRESH;
  if (widget.presentation.compact === true)
    return (
      <div className="vehicle-field-compact">
        <strong
          className="dashboard-primary-value"
          title={field ? `${format(field)} ${field.unit}` : undefined}
        >
          {field ? format(field) : "—"} {field?.unit ? <span>{field.unit}</span> : null}
        </strong>
        {!field ? (
          <span role="status" className="vehicle-field-age">
            {t("vehicles.noData")}
          </span>
        ) : stale ? (
          <span
            role="status"
            className="vehicle-field-age"
            title={
              position
                ? t("vehicles.lastObservationValue", {
                    value0: new Date(position.recordedAt).toLocaleString(i18n.resolvedLanguage),
                  })
                : undefined
            }
          >
            {t("vehicles.stale")}
          </span>
        ) : null}
      </div>
    );
  return (
    <div className="vehicle-field-value">
      {field && !stale ? (
        <p className="dashboard-primary-value">
          {format(field)} <span>{field.unit}</span>
        </p>
      ) : (
        <p role="status">{t("vehicles.currentValueUnavailable")}</p>
      )}
      {field && stale ? (
        <p>
          <Trans
            i18nKey="vehicles.lastObservation2"
            values={{ value0: format(field), value1: field.unit }}
            components={{ part0: <strong /> }}
          />
        </p>
      ) : null}
      {widget.presentation.showLegend === true && field ? <small>{field.label}</small> : null}
      {position ? (
        <time dateTime={position.recordedAt}>
          {stale ? t("vehicles.staleData") : t("vehicles.measured")}
          {new Date(position.recordedAt).toLocaleString(i18n.resolvedLanguage)}
        </time>
      ) : null}
    </div>
  );
}
