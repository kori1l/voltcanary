import { codeLabel } from "../shared/codeLabel";
import { MlModelFamily } from "../analytics/mlModelContract";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { Device, getDevice } from "../devices/devicesApi";
import { TimeDisplay } from "../components/TimeDisplay";
import { buildAssistantContext } from "./assistantContext";
export function AssistantContextSummary({
  context,
}: {
  context: ReturnType<typeof buildAssistantContext>;
}) {
  const { t } = useTranslation();
  const [device, setDevice] = useState<Device | null>(null);
  useEffect(() => {
    let live = true;
    setDevice(null);
    if (context.deviceId && !context.names.device)
      getDevice(context.deviceId)
        .then((device) => {
          if (live) setDevice(device);
        })
        .catch(() => {
          // The summary already says that device details are unavailable.
        });
    return () => {
      live = false;
    };
  }, [context.deviceId, context.names.device]);
  return (
    <section className="status-note" aria-label={t("aiAgent.assistantContext")}>
      <strong>
        <Trans i18nKey="aiAgent.context2" values={{ value0: context.pageLabel }} />
      </strong>
      <p>
        {context.deviceId
          ? t("aiAgent.deviceValue", {
              value0: context.names.device ?? device?.name ?? t("aiAgent.deviceDetailsUnavailable"),
            })
          : t("aiAgent.fleetCurrentPage")}
        {context.searchParams.metric
          ? t("aiAgent.metricValue", { value0: context.searchParams.metric })
          : ""}
      </p>
      {context.searchParams.datasetVersionId ? (
        <p>
          <Trans
            i18nKey="aiAgent.dataset2"
            values={{
              value0: context.names.dataset ?? t("aiAgent.datasetDetailsUnavailable"),
              value1: context.searchParams.tab ?? t("app.settings"),
              value2: context.searchParams.scope
                ? codeLabel(context.searchParams.scope)
                : t("aiAgent.account"),
              value3: codeLabel(context.searchParams.family ?? MlModelFamily.ANOMALY_DETECTION),
              value4: context.searchParams.horizonDays
                ? ` · ${t("common.dayCount", { count: Number(context.searchParams.horizonDays) })}`
                : "",
            }}
          />
        </p>
      ) : null}
      {context.searchParams.operationId ? (
        <p>
          <Trans
            i18nKey="aiAgent.operation2"
            values={{ value0: context.names.operation ?? t("aiAgent.operationDetailsUnavailable") }}
          />
        </p>
      ) : null}
      {context.searchParams.alertId ? (
        <p>
          <Trans
            i18nKey="aiAgent.incident2"
            values={{ value0: context.names.incident ?? t("aiAgent.incidentDetailsUnavailable") }}
          />
        </p>
      ) : null}
      {context.searchParams.q || context.searchParams.locationId || context.searchParams.status ? (
        <p>
          <Trans
            i18nKey="aiAgent.filters2"
            values={{
              value0: context.searchParams.q ?? t("aiAgent.allNames"),
              value1:
                context.names.location ??
                context.searchParams.locationId ??
                t("aiAgent.allLocations"),
              value2: context.searchParams.status
                ? codeLabel(context.searchParams.status)
                : t("aiAgent.allStatuses"),
            }}
          />
        </p>
      ) : null}
      {context.searchParams.from || context.searchParams.to ? (
        <p>
          {t("aiAgent.interval")} <TimeDisplay value={context.searchParams.from} /> –{" "}
          <TimeDisplay value={context.searchParams.to} />
        </p>
      ) : null}
      {context.deviceId ||
      context.searchParams.alertId ||
      context.searchParams.datasetVersionId ||
      context.searchParams.operationId ? (
        <details>
          <summary>{t("aiAgent.contextIdentifiers")}</summary>
          <p>{context.deviceId}</p>
          <p>{context.searchParams.alertId}</p>
          <p>{context.searchParams.datasetVersionId}</p>
          <p>{context.searchParams.operationId}</p>
        </details>
      ) : null}
    </section>
  );
}
