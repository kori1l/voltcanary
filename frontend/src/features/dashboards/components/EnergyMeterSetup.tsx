import { MeterEventKind, EnergyMethod } from "../../../dashboards/energyMeterContract";
import { Trans, useTranslation } from "react-i18next";
import { t as translate } from "../../../i18n";
import { useRef, useState } from "react";
import { Link } from "react-router-dom";
import { ApiError, sessionIdentityRevision } from "../../../api/client";
import { EntitySelector } from "../../../components/EntitySelector";
import { listDataSources, type DataSource } from "../../../devices/devicesApi";
import { commandKey } from "../../../dashboards/dashboardsApi";
import { dashboardDeviceOptions } from "../model/dashboardEntityOptions";
import {
  getEnergyMeter,
  saveEnergyMeter,
  type EnergyMeterDefinition,
  type EnergyMeterRequest,
} from "../model/energyMetersApi";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";

export function EnergyMeterSetup({ deviceId }: { deviceId: string }) {
  const { t } = useTranslation();
  const [history, setHistory] = useState<EnergyMeterDefinition[]>([]),
    [sources, setSources] = useState<DataSource[]>([]);
  const [source, setSource] = useState(""),
    [method, setMethod] = useState<EnergyMeterRequest["authoritativeMethod"]>(
      EnergyMethod.COUNTER_DELTA,
    ),
    [gap, setGap] = useState(900);
  const [effective, setEffective] = useState(
    new Date(Date.now() - 86400000).toISOString().slice(0, 16),
  );
  const [fromNow, setFromNow] = useState(false);
  const [replace, setReplace] = useState(false),
    [sharedDevice, setSharedDevice] = useState(""),
    [parentDevice, setParentDevice] = useState("");
  const [error, setError] = useState<string | null>(null),
    [message, setMessage] = useState(""),
    [loading, setLoading] = useState(true),
    [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);
  const [resetAt, setResetAt] = useState(""),
    [resetKind, setResetKind] = useState<MeterEventKind>(MeterEventKind.RESET),
    [rollover, setRollover] = useState("");
  const physical = useRef(commandKey()),
    lock = useRef(false),
    activeDevice = useRef(deviceId);
  activeDevice.current = deviceId;
  const latest = history[history.length - 1];
  useTriggeredEffect([reload], [deviceId], () => {
    const controller = new AbortController();
    setLoading(true);
    setHistory([]);
    setSources([]);
    setSource("");
    setMethod(EnergyMethod.COUNTER_DELTA);
    setGap(900);
    setFromNow(false);
    setEffective(new Date(Date.now() - 86400000).toISOString().slice(0, 16));
    setError(null);
    setMessage("");
    setReplace(false);
    setSharedDevice("");
    setParentDevice("");
    setResetAt("");
    physical.current = commandKey();
    void Promise.all([getEnergyMeter(deviceId, controller.signal), listDataSources(deviceId)])
      .then(([epochs, options]) => {
        if (controller.signal.aborted) return;
        setHistory(epochs);
        setSources(options);
        const current = epochs[epochs.length - 1];
        setSource(current?.sourceId ?? options[0]?.id ?? "");
        setMethod(current?.authoritativeMethod ?? EnergyMethod.COUNTER_DELTA);
        setGap(current?.maxGapSeconds ?? 900);
        if (current) setFromNow(true);
      })
      .catch((error) => {
        if (!controller.signal.aborted)
          setError(
            error instanceof Error ? error.message : translate("features.meterMetadataUnavailable"),
          );
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  });
  async function save() {
    if (lock.current || !source || !effective) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    setMessage("");
    const identity = sessionIdentityRevision();
    const expected = deviceId;
    try {
      const shared = sharedDevice ? (await getEnergyMeter(sharedDevice)).slice(-1)[0] : null;
      const parent = parentDevice ? (await getEnergyMeter(parentDevice)).slice(-1)[0] : null;
      if (identity !== sessionIdentityRevision() || activeDevice.current !== expected) return;
      if (sharedDevice && !shared)
        throw new Error(t("features.configureTheSharedPhysicalMeterFirst"));
      if (parentDevice && !parent) throw new Error(t("features.configureTheUpstreamMeterFirst"));
      const events = [
        ...(replace || (shared && shared.physicalMeterId !== latest?.physicalMeterId)
          ? []
          : (latest?.counterEvents ?? [])),
      ];
      if (resetAt)
        events.push({
          at: new Date(`${resetAt}Z`).toISOString(),
          kind: resetKind,
          rolloverWh: resetKind === MeterEventKind.ROLLOVER ? Number(rollover) : null,
        });
      const body: EnergyMeterRequest = {
        expectedRevision: latest?.revision ?? 0,
        physicalMeterId:
          shared?.physicalMeterId ??
          (latest && !replace ? latest.physicalMeterId : physical.current),
        parentPhysicalMeterId:
          parent?.physicalMeterId ??
          shared?.parentPhysicalMeterId ??
          (!replace ? (latest?.parentPhysicalMeterId ?? null) : null),
        sourceId: source,
        authoritativeMethod: method,
        maxGapSeconds: gap,
        effectiveFrom: fromNow ? new Date().toISOString() : new Date(`${effective}Z`).toISOString(),
        counterEvents: events,
      };
      const saved = await saveEnergyMeter(deviceId, body);
      if (identity !== sessionIdentityRevision() || activeDevice.current !== expected) return;
      const renewed = await getEnergyMeter(deviceId);
      if (identity !== sessionIdentityRevision() || activeDevice.current !== expected) return;
      setHistory(renewed);
      physical.current = commandKey();
      setResetAt("");
      setReplace(false);
      setFromNow(true);
      setMessage(
        t("features.meterRevisionValueSavedApplyTheWidgetConfigurationAnd", {
          value0: saved.revision,
        }),
      );
    } catch (error) {
      if (identity === sessionIdentityRevision() && activeDevice.current === expected)
        setError(
          error instanceof ApiError && error.status === 0
            ? t("features.theSaveMayHaveReachedTheServerReloadMeter")
            : error instanceof Error
              ? error.message
              : t("features.meterSaveFailed"),
        );
    } finally {
      lock.current = false;
      if (activeDevice.current === expected) setBusy(false);
    }
  }
  return (
    <details className="dashboard-editor-settings">
      <summary>{t("features.physicalMeterAndCalculation")}</summary>
      <p>{t("features.chooseThePhysicalMeterBehindThisEquipmentItsSavedCalculation")}</p>
      {loading ? (
        <p role="status">{t("features.loadingOwnedMeterAndSourceChoices")}</p>
      ) : (
        <fieldset disabled={busy}>
          {latest ? (
            <p>
              <Trans
                i18nKey="features.savedRevisionMaximumGapS"
                values={{
                  value0: latest.revision,
                  value1:
                    latest.authoritativeMethod === EnergyMethod.COUNTER_DELTA
                      ? t("features.cumulativeCounter")
                      : t("features.powerIntegrationEstimate"),
                  value2: latest.maxGapSeconds,
                }}
              />
            </p>
          ) : (
            <p>{t("features.noPhysicalMeterIsRegisteredConsumptionIsUnavailableUntilThis")}</p>
          )}
          <label>
            {t("features.recordedSource")}{" "}
            <select value={source} onChange={(event) => setSource(event.target.value)}>
              <option value="">{t("features.chooseARegisteredSource")}</option>
              {sources.map((option) => (
                <option key={option.id} value={option.id}>
                  {option.externalId} · {option.protocol}
                </option>
              ))}
              {source && !sources.some((option) => option.id === source) ? (
                <option value={source}>{t("features.previouslyRecordedSource")}</option>
              ) : null}
            </select>
          </label>
          {!sources.length ? (
            <p>
              <Trans
                i18nKey="features.addAnEquipmentSourceInDeviceSettingsBeforeConfiguring"
                components={{ part0: <Link to={`/devices/${deviceId}`} /> }}
              />
            </p>
          ) : null}
          <label>
            {t("features.energyCalculation")}{" "}
            <select
              value={method}
              onChange={(event) =>
                setMethod(event.target.value as EnergyMeterRequest["authoritativeMethod"])
              }
            >
              <option value={EnergyMethod.COUNTER_DELTA}>
                {t("features.cumulativeCounterDifferenceWhKwh")}
              </option>
              <option value={EnergyMethod.POWER_INTEGRAL}>
                {t("features.powerOverTimeWKwEstimate")}
              </option>
            </select>
          </label>
          <label>
            {t("features.maximumAcceptedGapSeconds")}
            <input
              type="number"
              min={1}
              max={86400}
              required
              value={gap}
              onChange={(event) => setGap(Number(event.target.value))}
            />
          </label>
          <label>
            <input
              type="checkbox"
              checked={fromNow}
              onChange={(event) => setFromNow(event.target.checked)}
            />{" "}
            {t("features.applyThisRevisionFromNowUtc")}
          </label>
          {!fromNow ? (
            <label>
              {t("features.effectiveFromUtc")}
              <input
                type="datetime-local"
                required
                value={effective}
                onChange={(event) => setEffective(event.target.value)}
              />
            </label>
          ) : (
            <p>{t("features.theNewEpochStartsAtThisSaveEarlierMeasurementEpochs")}</p>
          )}
          <p>{t("features.longerGapsAreExcludedBoundaryInterpolationIsDeclaredPartialCoverage")}</p>
          {latest ? (
            <label>
              <input
                type="checkbox"
                checked={replace}
                onChange={(event) => setReplace(event.target.checked)}
              />{" "}
              {t("features.thePhysicalMeterHasBeenReplaced")}
            </label>
          ) : null}
          <EntitySelector
            label={t("features.samePhysicalMeterAsEquipmentOptional")}
            options={[]}
            loadOptions={dashboardDeviceOptions}
            value={sharedDevice}
            onChange={setSharedDevice}
          />
          <EntitySelector
            label={t("features.upstreamMeterEquipmentOptional")}
            options={[]}
            loadOptions={dashboardDeviceOptions}
            value={parentDevice}
            onChange={setParentDevice}
          />
          <p>{t("features.reuseIdentityForTheSamePhysicalMeterDeclareUpstreamRelationships")}</p>
          {method === EnergyMethod.COUNTER_DELTA ? (
            <details>
              <summary>{t("features.recordACounterResetOrRollover")}</summary>
              <label>
                {t("features.eventTimeUtc")}
                <input
                  type="datetime-local"
                  value={resetAt}
                  onChange={(event) => setResetAt(event.target.value)}
                />
              </label>
              <label>
                {t("features.counterEvent")}{" "}
                <select
                  value={resetKind}
                  onChange={(event) => setResetKind(event.target.value as typeof resetKind)}
                >
                  <option value={MeterEventKind.RESET}>
                    {t("features.resetUnknownDiscontinuity")}
                  </option>
                  <option value={MeterEventKind.ROLLOVER}>{t("features.knownRollover")}</option>
                </select>
              </label>
              {resetKind === MeterEventKind.ROLLOVER ? (
                <label>
                  {t("features.rolloverModulusWh")}
                  <input
                    type="number"
                    min={0.000001}
                    value={rollover}
                    onChange={(event) => setRollover(event.target.value)}
                  />
                </label>
              ) : null}
              <p>{t("features.aResetIntervalIsExcludedOnlyAnExplicitRolloverModulus")}</p>
            </details>
          ) : null}
          <button
            type="button"
            className="primary-button"
            disabled={
              !source ||
              !effective ||
              !Number.isInteger(gap) ||
              gap < 1 ||
              gap > 86400 ||
              (!!resetAt && resetKind === MeterEventKind.ROLLOVER && !(Number(rollover) > 0))
            }
            onClick={() => void save()}
          >
            {busy ? t("features.savingMeter") : t("features.saveMeterRevision")}
          </button>
        </fieldset>
      )}
      {error ? <p role="alert">{error}</p> : null}
      {message ? <p role="status">{message}</p> : null}
      <button
        type="button"
        className="ghost-button"
        disabled={busy}
        onClick={() => setReload((value) => value + 1)}
      >
        {t("features.reloadMeterMetadata")}
      </button>
    </details>
  );
}
