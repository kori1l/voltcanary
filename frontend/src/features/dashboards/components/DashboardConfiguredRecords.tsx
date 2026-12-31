import { NativeFieldKind } from "../../native-data/nativeFieldKind";
import { QueryCompleteness } from "../../native-data/nativeQueryContract";
import { t } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useMemo, useState } from "react";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import type { Literal } from "../../native-data/nativeDataApi";
import { displayLiteral } from "../../native-data/nativeDocuments";
import { DashboardRecordMap, type RecordPoint } from "./DashboardRecordMap";

type Records = {
  columns: string[];
  rows: { recordId: string; values: Record<string, Literal> }[];
  completeness: string;
  hasMore: boolean;
};

export function DashboardConfiguredRecords({
  widget,
  value,
}: {
  widget: DashboardWidget;
  value: unknown;
}) {
  const { t } = useTranslation();
  const data = value as Records | undefined;
  const labels = widget.payload?.columnLabels as Record<string, unknown> | undefined;
  const points = useMemo(() => collectPoints(data, labels), [data, labels]);
  const [showMap, setShowMap] = useState(false);
  if (!data || !Array.isArray(data.columns) || !Array.isArray(data.rows))
    return <p role="status">{t("features.tableEvidenceUnavailable")}</p>;
  return (
    <>
      {data.completeness !== QueryCompleteness.COMPLETE ? (
        <p role="status">{t("features.theResultMayBeIncomplete")}</p>
      ) : null}
      {points.length ? (
        <button
          className="ghost-button"
          type="button"
          aria-expanded={showMap}
          onClick={() => setShowMap((value) => !value)}
        >
          {showMap ? t("features.hideRecordedLocations") : t("features.showRecordedLocations")}
        </button>
      ) : null}
      {showMap && points.length ? <DashboardRecordMap points={points} /> : null}
      {data.rows.length ? (
        <div className="dashboard-configured-records">
          <table>
            <thead>
              <tr>
                {data.columns.map((id, index) => (
                  <th key={id} scope="col">
                    {typeof labels?.[id] === "string"
                      ? (labels[id] as string)
                      : t("features.fieldValue", { value0: index + 1 })}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.rows.map((row) => (
                <tr key={row.recordId}>
                  {data.columns.map((id) => (
                    <td key={id}>{displayLiteral(row.values[id])}</td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p role="status">{t("features.noRecordsOnThisPage")}</p>
      )}
      {data.hasMore ? (
        <p>
          <Trans i18nKey="features.showingTheFirstRecords" values={{ value0: data.rows.length }} />
        </p>
      ) : null}
    </>
  );
}

function collectPoints(
  data: Records | undefined,
  labels: Record<string, unknown> | undefined,
): RecordPoint[] {
  if (!Array.isArray(data?.rows) || !Array.isArray(data.columns)) return [];
  return data.rows.flatMap((row, index) =>
    data.columns.flatMap((column) => {
      const literal = row.values?.[column];
      if (
        literal?.type !== NativeFieldKind.POINT ||
        !literal.value ||
        typeof literal.value !== "object"
      )
        return [];
      const { longitude, latitude } = literal.value as { longitude?: unknown; latitude?: unknown };
      if (
        typeof longitude !== "number" ||
        typeof latitude !== "number" ||
        !Number.isFinite(longitude) ||
        !Number.isFinite(latitude) ||
        Math.abs(longitude) > 180 ||
        Math.abs(latitude) > 90
      )
        return [];
      const name = typeof labels?.[column] === "string" ? labels[column] : t("devices.location");
      return [
        {
          label: t("features.valueRowValue", { value0: name, value1: index + 1 }),
          longitude,
          latitude,
        },
      ];
    }),
  );
}
