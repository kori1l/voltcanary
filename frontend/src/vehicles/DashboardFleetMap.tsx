import { positionFreshnessLabel } from "./positionFreshnessPresentation";
import i18n, { activeLanguage } from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState, useId } from "react";
import { ChevronDown, ChevronUp } from "lucide-react";
import { FleetMap } from "./FleetMap";
import { PositionFieldDetails } from "./PositionFieldDetails";
import type { LatestPosition, PositionHistory } from "./positionApi";
import "./vehicle.css";

export function DashboardFleetMap({
  positions,
  devices,
  attribution,
  tracks = [],
  visibleFields,
  showDetails = true,
}: {
  positions: LatestPosition[];
  devices: { id: string; name: string }[];
  attribution?: string;
  tracks?: PositionHistory[];
  visibleFields?: string[];
  showDetails?: boolean;
}) {
  const { t } = useTranslation();
  const [selected, setSelected] = useState("");
  const [tableOpen, setTableOpen] = useState(false);
  const tableId = useId();
  const names = new Map(devices.map((device) => [device.id, device.name]));
  const items = positions.map((latest) => ({
    deviceId: latest.deviceId,
    name: names.get(latest.deviceId) ?? t("vehicles.vehicle"),
    latest,
  }));
  const showSpeed =
    visibleFields === undefined
      ? positions.some((item) => item.position?.fields?.speedKmh?.display !== false)
      : visibleFields.includes("speedKmh");
  const active = positions.find((point) => point.deviceId === selected);
  return (
    <div className="dashboard-fleet-map">
      <FleetMap
        items={items}
        selected={selected}
        onSelect={setSelected}
        initialFollow={false}
        initialFit
        tracks={tracks}
      />
      {showDetails ? (
        <>
          <button
            type="button"
            className="fleet-table-toggle"
            aria-expanded={tableOpen}
            aria-controls={tableId}
            onClick={() => setTableOpen((value) => !value)}
          >
            <span>
              <Trans
                i18nKey="vehicles.vehicles"
                values={{ value0: items.length }}
                components={{ part0: <span className="fleet-table-count" /> }}
              />
            </span>
            {tableOpen ? <ChevronUp size={15} /> : <ChevronDown size={15} />}
          </button>
          <div id={tableId} className="dashboard-fleet-table" hidden={!tableOpen}>
            <table aria-label={t("vehicles.vehicleMeasurements")}>
              <thead>
                <tr>
                  <th>{t("vehicles.vehicle")}</th>
                  <th>{t("devices.status")}</th>
                  {showSpeed ? <th className="fleet-speed">{t("vehicles.kmH")}</th> : null}
                  <th>{t("maintenance.updated")}</th>
                </tr>
              </thead>
              <tbody>
                {items.map((item) => (
                  <tr
                    key={item.deviceId}
                    className={selected === item.deviceId ? "selected" : ""}
                    onClick={() => setSelected(item.deviceId)}
                  >
                    <td>
                      <button
                        type="button"
                        className="fleet-table-name"
                        aria-pressed={selected === item.deviceId}
                        onClick={() => setSelected(item.deviceId)}
                      >
                        {item.name}
                      </button>
                    </td>
                    <td>
                      <span className={`fleet-table-status ${item.latest.freshness.toLowerCase()}`}>
                        <span aria-hidden="true" />
                        {positionFreshnessLabel(item.latest.freshness)}
                      </span>
                    </td>
                    {showSpeed ? (
                      <td className="fleet-speed">
                        {item.latest.position?.speedKmh == null ||
                        (visibleFields === undefined &&
                          item.latest.position?.fields?.speedKmh?.display === false)
                          ? "—"
                          : item.latest.position.speedKmh.toFixed(1)}
                      </td>
                    ) : null}
                    <td className="fleet-time">
                      {item.latest.position
                        ? new Date(item.latest.position.recordedAt).toLocaleTimeString(
                            activeLanguage(),
                            {
                              hour: "2-digit",
                              minute: "2-digit",
                              second: "2-digit",
                              hour12: false,
                            },
                          )
                        : "—"}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {active?.position ? (
            <small>
              {names.get(active.deviceId)} ·{" "}
              {visibleFields === undefined && !Object.keys(active.position.fields ?? {}).length ? (
                <>
                  {active.position.latitude.toFixed(5)}, {active.position.longitude.toFixed(5)}{" "}
                  ·{" "}
                </>
              ) : null}
              {new Date(active.position.recordedAt).toLocaleTimeString(i18n.resolvedLanguage)}
            </small>
          ) : (
            <small>
              <Trans
                i18nKey="vehicles.selectAVehicleMarkerOrNameRecordedPositions2"
                values={{
                  value0: attribution ? ` · ${t("devices.source3", { value0: attribution })}` : "",
                }}
              />
            </small>
          )}
          {active?.position ? (
            <PositionFieldDetails point={active.position} visibleFields={visibleFields} />
          ) : null}
        </>
      ) : null}
    </div>
  );
}
