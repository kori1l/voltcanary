import { codeLabel } from "../../shared/codeLabel";
import {
  AlertRuleConditionType,
  AlertRuleScopeType,
  AlertRuleType,
} from "../../alerts/alertRuleContract";
import { VariableEvaluationStatus } from "./variableContract";
import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import { apiRequest } from "../../api/client";
import * as api from "./variablesApi";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";

export function VariableHistory({
  deviceId,
  sourceId,
  desiredGeneration,
  bindings,
  refreshKey,
}: {
  deviceId: string;
  sourceId: string;
  desiredGeneration: number;
  bindings: api.VariableBinding[];
  refreshKey: number;
}) {
  const { t } = useTranslation();
  const [descriptors, setDescriptors] = useState<api.VariableDescriptor[]>([]);
  const [variableId, setVariableId] = useState("");
  const [series, setSeries] = useState<api.VariableSeries | null>(null);
  const [latest, setLatest] = useState<api.VariableSeries | null>(null);
  const [outcomes, setOutcomes] = useState<Awaited<ReturnType<typeof api.variableOutcomes>>>([]);
  const [error, setError] = useState(""),
    [busy, setBusy] = useState(false),
    [refresh, setRefresh] = useState(0);
  const [threshold, setThreshold] = useState(8),
    [condition, setCondition] = useState<AlertRuleConditionType>(
      AlertRuleConditionType.ABOVE_THRESHOLD,
    );
  const [from, setFrom] = useState(() =>
    new Date(Date.now() - 86400000).toISOString().slice(0, 16),
  );
  const [to, setTo] = useState(() => new Date().toISOString().slice(0, 16));
  useTriggeredEffect([refreshKey, refresh], [deviceId, sourceId], () => {
    const controller = new AbortController();
    setDescriptors([]);
    setSeries(null);
    setLatest(null);
    setOutcomes([]);
    setError("");
    if (sourceId)
      void api
        .variableDescriptors(deviceId, controller.signal)
        .then((records) => {
          if (!controller.signal.aborted)
            setDescriptors(records.filter((item) => item.dataSourceId === sourceId));
        })
        .catch((failure) => {
          if (!controller.signal.aborted) setError(String(failure));
        });
    return () => controller.abort();
  });
  const selected = descriptors.find((item) => item.variableId === variableId) ?? descriptors[0];
  const selectedVariableId = selected?.variableId;
  useTriggeredEffect(
    [refreshKey, refresh, descriptors],
    [selectedVariableId, deviceId, sourceId, from, to],
    () => {
      let active = true;
      setSeries(null);
      setLatest(null);
      setOutcomes([]);
      if (!selectedVariableId || !sourceId) return;
      if (!Number.isFinite(Date.parse(from + "Z")) || !Number.isFinite(Date.parse(to + "Z")))
        return;
      const start = new Date(from + "Z").toISOString(),
        end = new Date(to + "Z").toISOString();
      const bucketSeconds = Math.max(
        1,
        Math.ceil((Date.parse(end) - Date.parse(start)) / 1000 / 1000),
      );
      void Promise.all([
        api.readVariable(deviceId, selectedVariableId, sourceId, start, end, { bucketSeconds }),
        api.latestVariable(deviceId, selectedVariableId, sourceId),
        api.variableOutcomes(deviceId, sourceId),
      ])
        .then(([history, last, status]) => {
          if (active) {
            setSeries(history);
            setLatest(last);
            setOutcomes(status);
          }
        })
        .catch((failure) => {
          if (active) setError(String(failure));
        });
      return () => {
        active = false;
      };
    },
  );
  const binding = bindings.find((item) => item.variableId === selected?.variableId);
  const outcome = outcomes.find((item) => item.variableId === selected?.variableId);
  const point = latest?.points[0];
  const state = !binding
    ? "UNBOUND"
    : !binding.enabled
      ? "DISABLED"
      : outcome &&
          outcome.status !== VariableEvaluationStatus.OK &&
          outcome.generation === desiredGeneration
        ? "ERROR"
        : selected &&
            selected.generation >= desiredGeneration &&
            point?.generation === desiredGeneration
          ? "ACTIVE"
          : "PROPAGATING";
  async function act(work: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await work();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : String(failure));
    } finally {
      setBusy(false);
    }
  }
  function rule() {
    if (!selected || !Number.isFinite(threshold))
      throw new Error(t("features.chooseAVariableAndFiniteThreshold"));
    return {
      name: t("features.valueThreshold", { value0: selected.label }),
      ruleType: AlertRuleType.THRESHOLD,
      enabled: true,
      scopeType: AlertRuleScopeType.DEVICE,
      scopeId: deviceId,
      metric: selected.metricToken,
      conditionType: condition,
      threshold,
      thresholdUnit: selected.unit,
      severity: "WARNING",
      cooldownSeconds: 900,
      deduplicationWindowSeconds: 900,
      notificationChannelIds: [],
      config: {
        variable: {
          variableId: selected.variableId,
          dataSourceId: sourceId,
          unit: selected.unit,
          maxLiveAgeSeconds: 600,
        },
      },
    };
  }
  return (
    <section className="panel form-stack">
      <h2>{t("features.variableTelemetry")}</h2>
      {error ? <p role="status">{error}</p> : null}
      <div className="form-grid">
        <label>
          {t("features.storedVariable")}{" "}
          <select
            value={selected?.variableId ?? ""}
            onChange={(event) => setVariableId(event.target.value)}
          >
            {!descriptors.length ? (
              <option value="">{t("features.noAppliedVariableDefinitions")}</option>
            ) : null}
            {descriptors.map((item) => (
              <option key={item.variableId} value={item.variableId}>
                {item.label} · {item.unit}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.fromUtc")}
          <input
            type="datetime-local"
            value={from}
            onChange={(event) => setFrom(event.target.value)}
          />
        </label>
        <label>
          {t("features.toUtc")}
          <input type="datetime-local" value={to} onChange={(event) => setTo(event.target.value)} />
        </label>
      </div>
      <button
        className="ghost-button"
        type="button"
        disabled={busy || !sourceId}
        onClick={() => setRefresh((value) => value + 1)}
      >
        {t("features.refreshActivationAndTelemetry")}
      </button>
      <p role="status">
        <Trans
          i18nKey="features.requestedGenerationApplied"
          values={{
            value0: sourceId ? state : t("features.unboundChooseASource"),
            value1: desiredGeneration,
            value2: selected?.generation ?? t("devices.unknown"),
          }}
        />
      </p>
      {outcome?.status && outcome.status !== VariableEvaluationStatus.OK ? (
        <p>
          <Trans
            i18nKey="features.latestCalculation2"
            values={{ value0: codeLabel(outcome.status) }}
          />
        </p>
      ) : null}
      <p>
        <Trans
          i18nKey="features.latestStoredValue2"
          values={{
            value0: point
              ? `${point.value} ${selected?.unit ?? ""}`
              : t("features.noValidMeasurement"),
            value1: point ? ` · ${point.timestamp} · v${point.revision}` : "",
          }}
          components={{ part0: <strong /> }}
        />
      </p>
      {series?.points.length ? (
        <VariableChart points={series.points} unit={series.unit} />
      ) : (
        <p>{t("features.noMeasurementsInThisPeriod")}</p>
      )}
      {series?.hasMore ? (
        <p>{t("features.theGraphReachedItsResultLimitNarrowTheTimeRange")}</p>
      ) : null}
      <button
        className="ghost-button"
        type="button"
        disabled={busy || !selected}
        onClick={() =>
          void act(async () => {
            if (!selected) return;
            const records: api.VariablePoint[] = [];
            let cursor: string | undefined;
            for (let page = 0; page < 20; page++) {
              const batch = await api.readVariable(
                deviceId,
                selected.variableId,
                sourceId,
                new Date(from + "Z").toISOString(),
                new Date(to + "Z").toISOString(),
                { limit: 1000, cursor },
              );
              records.push(...batch.points);
              if (!batch.hasMore) {
                const csv = [
                  "timestamp,value,unit,revision,generation",
                  ...records.map(
                    (item) =>
                      `${item.timestamp},${item.value},${selected.unit},${item.revision},${item.generation}`,
                  ),
                ].join("\n");
                const url = URL.createObjectURL(new Blob([csv], { type: "text/csv" }));
                const link = document.createElement("a");
                link.href = url;
                link.download = selected.key + ".csv";
                link.click();
                URL.revokeObjectURL(url);
                return;
              }
              if (!batch.nextCursor || batch.nextCursor === cursor)
                throw new Error(t("features.exportCursorDidNotAdvance"));
              cursor = batch.nextCursor;
            }
            throw new Error(t("features.exportExceeds20000MeasurementsNarrowThePeriod"));
          })
        }
      >
        {t("features.exportRawCsv")}
      </button>
      <fieldset disabled={busy || !selected?.enabled}>
        <legend>{t("features.thresholdAlertForThisSource")}</legend>
        <div className="form-grid">
          <label>
            {t("features.condition")}{" "}
            <select
              value={condition}
              onChange={(event) => setCondition(event.target.value as AlertRuleConditionType)}
            >
              <option value={AlertRuleConditionType.ABOVE_THRESHOLD}>
                {t("features.aboveThreshold")}
              </option>
              <option value={AlertRuleConditionType.BELOW_THRESHOLD}>
                {t("features.belowThreshold")}
              </option>
            </select>
          </label>
          <label>
            {t("features.threshold")}
            {selected?.unit ?? ""})
            <input
              type="number"
              step="any"
              value={threshold}
              onChange={(event) => setThreshold(Number(event.target.value))}
            />
          </label>
        </div>
        <div className="action-row">
          <button
            className="ghost-button"
            type="button"
            onClick={() =>
              void act(async () => {
                const result = await apiRequest<{ evaluationStatus: string; matchCount: number }>(
                  "/alert-rules/test",
                  {
                    method: "POST",
                    body: JSON.stringify({
                      deviceId,
                      from: new Date(from + "Z").toISOString(),
                      to: new Date(to + "Z").toISOString(),
                      rule: rule(),
                    }),
                  },
                );
                setError(
                  t("features.thresholdTestValueValueMatchingObservationsNoAlertWas", {
                    value0: result.evaluationStatus,
                    value1: result.matchCount,
                  }),
                );
              })
            }
          >
            {t("features.testAgainstRawHistory")}
          </button>
          <button
            className="ghost-button"
            type="button"
            onClick={() =>
              void act(async () => {
                await apiRequest("/alert-rules", { method: "POST", body: JSON.stringify(rule()) });
                setError(t("features.thresholdRuleCreatedEligibleNewObservationsCanCreateAlerts"));
              })
            }
          >
            {t("features.createThresholdRule")}
          </button>
        </div>
        <small>
          {t("features.liveRulesUseFreshValidObservationsHistoricalTestingComparesThresholds")}
        </small>
      </fieldset>
    </section>
  );
}

function VariableChart({ points, unit }: { points: api.VariablePoint[]; unit: string }) {
  const { t } = useTranslation();
  const start = Math.min(...points.map((point) => Date.parse(point.timestamp))),
    end = Math.max(...points.map((point) => Date.parse(point.timestamp)));
  const minimum = Math.min(...points.map((point) => point.minimum)),
    maximum = Math.max(...points.map((point) => point.maximum));
  const x = (point: api.VariablePoint) =>
    30 + (440 * (Date.parse(point.timestamp) - start)) / Math.max(1, end - start);
  const y = (value: number) => 150 - (130 * (value - minimum)) / Math.max(1, maximum - minimum);
  return (
    <div>
      <svg
        viewBox="0 0 500 180"
        role="img"
        aria-label={t("features.recordedVariableValuesInValue", { value0: unit })}
      >
        <text x="0" y="14">
          {maximum.toFixed(2)}
        </text>
        <text x="0" y="165">
          {minimum.toFixed(2)}
        </text>
        {points.map((point, index) => (
          <g key={index}>
            <title>
              {point.timestamp}: {point.value} {unit}
              {t("features.min")} {point.minimum}
              {t("features.max")} {point.maximum}
              {t("features.v2")}
              {point.revision}
              {t("features.generation")} {point.generation}
            </title>
            <line
              x1={x(point)}
              x2={x(point)}
              y1={y(point.minimum)}
              y2={y(point.maximum)}
              stroke="currentColor"
            />
            <circle cx={x(point)} cy={y(point.value)} r="2.5" fill="currentColor" />
          </g>
        ))}
      </svg>
      <small>{t("features.sampleAveragesWithRecordedMinimumMaximumRangesPointsAreNot")}</small>
    </div>
  );
}
