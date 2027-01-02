import { codeLabel } from "../../../shared/codeLabel";
import { ResourceStatus, useSectionResource } from "../../../components/useSectionResource";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";
import i18n, { t as translate } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState, useSyncExternalStore } from "react";
import { sessionIdentityRevision, subscribeSession } from "../../../api/client";
import { SectionFeedback } from "../../../components/SectionFeedback";
import { getTelemetryExportPage, type TelemetryExportPage } from "../../../telemetry/telemetryApi";
import { formatMetricValue } from "../model/telemetry.utils";
interface Cursor {
  timestamp?: string;
  sourceId?: string;
}
export function TelemetryValuesTable({
  deviceId,
  metric,
  unit,
  range,
}: {
  deviceId: string;
  metric: string;
  unit: string;
  range: { from: string; to: string };
}) {
  const { t } = useTranslation();
  const actor = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  const scope = JSON.stringify([actor, deviceId, metric, range.from, range.to]);
  const [position, setPosition] = useState({
    scope,
    index: 0,
    cursors: [{}] as Cursor[],
    open: false,
  });
  const current =
    position.scope === scope
      ? position
      : { scope, index: 0, cursors: [{}] as Cursor[], open: false };
  const cursor = current.cursors[current.index];
  const resource = useSectionResource<TelemetryExportPage>(
    `${scope}:${cursor.timestamp ?? "first"}:${cursor.sourceId ?? ""}`,
  );
  const [attempt, setAttempt] = useState(0);
  useTriggeredEffect(
    [attempt],
    [
      deviceId,
      metric,
      range.from,
      range.to,
      cursor.timestamp,
      cursor.sourceId,
      current.open,
      resource.load,
    ],
    () => {
      if (!current.open) return;
      const controller = new AbortController();
      void resource.load(
        async () => {
          const page = await getTelemetryExportPage(
            deviceId,
            metric,
            range.from,
            range.to,
            cursor.timestamp,
            controller.signal,
            cursor.sourceId,
          );
          if (
            page.deviceId !== deviceId ||
            page.metric !== metric ||
            !Array.isArray(page.points) ||
            page.points.length > 50 ||
            page.points.some(
              (point) =>
                !Number.isFinite(point.value) ||
                !Number.isFinite(Date.parse(point.timestamp)) ||
                Date.parse(point.timestamp) < Date.parse(range.from) ||
                Date.parse(point.timestamp) > Date.parse(range.to),
            )
          )
            throw new Error(translate("features.rawValuesUnavailableInvalidResponse"));
          if (
            page.nextCursor &&
            (!Number.isFinite(Date.parse(page.nextCursor)) ||
              Date.parse(page.nextCursor) < Date.parse(cursor.timestamp ?? range.from) ||
              Date.parse(page.nextCursor) > Date.parse(range.to) ||
              (cursor.timestamp === page.nextCursor && cursor.sourceId === page.nextCursorSourceId))
          )
            throw new Error(translate("features.rawValuesContinuationDidNotAdvance"));
          return page;
        },
        (page) => !page.points.length,
      );
      return () => controller.abort();
    },
  );
  const page = resource.data;
  function next() {
    if (!page?.nextCursor) return;
    setPosition({
      ...current,
      index: current.index + 1,
      cursors: [
        ...current.cursors.slice(0, current.index + 1),
        { timestamp: page.nextCursor, sourceId: page.nextCursorSourceId ?? undefined },
      ],
    });
  }
  return (
    <section aria-label={t("features.rawMeasurementValues")}>
      <h3>{t("features.rawMeasurementValues")}</h3>
      {!current.open ? (
        <button
          className="ghost-button"
          type="button"
          onClick={() => setPosition({ ...current, open: true })}
        >
          {t("features.inspectRawValues")}
        </button>
      ) : (
        <>
          <p>
            <Trans
              i18nKey="features.pageLoadedTotalUnknownValuesRetainTimestampsAreUtc"
              values={{
                value0: current.index + 1,
                value1: page?.points.length ?? 0,
                value2: unit || t("features.unspecifiedUnit"),
                value3: Intl.DateTimeFormat().resolvedOptions().timeZone,
              }}
            />
          </p>
          <SectionFeedback
            resource={resource}
            label={t("features.rawMeasurementValues2")}
            emptyMessage={t("features.noRawMeasurementsInThisInterval")}
            onRetry={() => setAttempt((value) => value + 1)}
          />
          {page ? (
            <>
              <div
                className="telemetry-values-table"
                tabIndex={0}
                role="region"
                aria-label={t("features.recordedMeasurementTable")}
              >
                <table>
                  <caption>
                    {metric} {t("features.recordedMeasurements")}
                  </caption>
                  <thead>
                    <tr>
                      <th scope="col">{t("features.utcTimestamp")}</th>
                      <th scope="col">{t("features.localTimestamp")}</th>
                      <th scope="col">
                        <Trans i18nKey="features.value4" values={{ value0: unit }} />
                      </th>
                      <th scope="col">{t("devices.source")}</th>
                      <th scope="col">{t("features.quality3")}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {page.points.map((point, index) => (
                      <tr key={`${point.timestamp}:${point.sourceId ?? index}`}>
                        <td>
                          <time dateTime={point.timestamp}>{point.timestamp}</time>
                        </td>
                        <td>{new Date(point.timestamp).toLocaleString(i18n.resolvedLanguage)}</td>
                        <td>{formatMetricValue(point.value, unit)}</td>
                        <td>{point.sourceId ?? t("aiAgent.unknown")}</td>
                        <td>{point.quality ? codeLabel(point.quality) : t("aiAgent.unknown")}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <button
                type="button"
                className="ghost-button"
                onClick={() => {
                  const data = JSON.stringify(page, null, 2);
                  const url = URL.createObjectURL(new Blob([data], { type: "application/json" }));
                  const anchor = document.createElement("a");
                  anchor.href = url;
                  anchor.download = "telemetry-values-page.json";
                  anchor.click();
                  URL.revokeObjectURL(url);
                }}
              >
                {t("features.downloadThisValuesPage")}
              </button>
            </>
          ) : null}
          <div className="action-row">
            <button
              type="button"
              className="ghost-button"
              disabled={!current.index || resource.refreshing}
              onClick={() => setPosition({ ...current, index: current.index - 1 })}
            >
              {t("features.previousValuesPage")}
            </button>
            <button
              type="button"
              className="ghost-button"
              disabled={
                !page?.nextCursor || resource.refreshing || resource.status === ResourceStatus.STALE
              }
              onClick={next}
            >
              {t("features.nextValuesPage")}
            </button>
          </div>
        </>
      )}
    </section>
  );
}
