import {
  maintenanceOutcomeTypeSchema,
  maintenanceOutcomeSeveritySelectionSchema,
  maintenanceOutcomePolicy,
} from "./maintenanceContract";
import { isOneOf } from "../shared/valueMembership";
import { MaintenanceOutcomeSource } from "./maintenanceApi";
import { useTranslation } from "react-i18next";
import { t as translate } from "../i18n";
import { useEffect, useState } from "react";
import {
  createMaintenanceOutcome,
  listMaintenanceOutcomes,
  MaintenanceOperation,
  MaintenanceOutcome,
  MaintenanceOutcomeSeverity,
  MaintenanceOutcomeType,
} from "./maintenanceApi";
import { TimeDisplay, TimezoneNote } from "../components/TimeDisplay";

const outcomes = Object.values(MaintenanceOutcomeType);
const severities = Object.values(MaintenanceOutcomeSeverity);
export function MaintenanceOutcomeEditor({
  operation,
  onSaved,
  onDirtyChange,
  onBusyChange,
}: {
  operation: MaintenanceOperation;
  onSaved: () => void;
  onDirtyChange?: (dirty: boolean) => void;
  onBusyChange?: (busy: boolean) => void;
}) {
  const { t } = useTranslation();
  const [deviceId, setDeviceId] = useState(operation.devices[0]?.deviceId ?? "");
  const [outcomeType, setOutcomeType] = useState<MaintenanceOutcomeType>(
    MaintenanceOutcomeType.INSPECTION_NORMAL,
  );
  const localNow = () => {
    const date = new Date();
    return new Date(
      date.getTime() - date.getTimezoneOffset() * maintenanceOutcomePolicy.millisecondsPerMinute,
    )
      .toISOString()
      .slice(0, maintenanceOutcomePolicy.localDateTimeLength);
  };
  const [observed, setObserved] = useState(localNow);
  const [resolved, setResolved] = useState("");
  const [component, setComponent] = useState("");
  const [failureMode, setFailureMode] = useState("");
  const [severity, setSeverity] = useState<MaintenanceOutcomeSeverity | "">("");
  const [downtime, setDowntime] = useState("");
  const [notes, setNotes] = useState("");
  const [history, setHistory] = useState<MaintenanceOutcome[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const draftKey = JSON.stringify([
    deviceId,
    outcomeType,
    observed,
    resolved,
    component,
    failureMode,
    severity,
    downtime,
    notes,
  ]);
  const [savedDraft, setSavedDraft] = useState(draftKey);
  useEffect(() => {
    onDirtyChange?.(draftKey !== savedDraft);
  }, [draftKey, savedDraft, onDirtyChange]);
  useEffect(() => {
    onBusyChange?.(busy);
  }, [busy, onBusyChange]);
  const failureFields = isOneOf(outcomeType, [
    MaintenanceOutcomeType.CONFIRMED_FAILURE,
    MaintenanceOutcomeType.CORRECTIVE_MAINTENANCE,
    MaintenanceOutcomeType.SENSOR_FAULT,
    MaintenanceOutcomeType.UNRESOLVED_ANOMALY,
  ]);
  const validTime =
    Number.isFinite(Date.parse(observed)) &&
    (!resolved ||
      (Number.isFinite(Date.parse(resolved)) && Date.parse(resolved) >= Date.parse(observed)));
  useEffect(() => {
    let live = true;
    listMaintenanceOutcomes(operation.id)
      .then((items) => {
        if (live) setHistory(items);
      })
      .catch((error) => {
        if (live)
          setError(
            error instanceof Error
              ? error.message
              : translate("maintenance.outcomeHistoryUnavailable"),
          );
      });
    return () => {
      live = false;
    };
  }, [operation.id]);
  return (
    <section className="form-stack">
      <form
        onSubmit={async (event) => {
          event.preventDefault();
          if (!validTime || busy || !deviceId) return;
          setBusy(true);
          setError(null);
          try {
            const saved = await createMaintenanceOutcome(operation.id, {
              deviceId,
              maintenanceWindowId: operation.devices.find((device) => device.deviceId === deviceId)
                ?.windowId,
              outcomeType,
              observedAt: new Date(observed).toISOString(),
              resolvedAt: resolved ? new Date(resolved).toISOString() : null,
              component: failureFields ? component.trim() || null : null,
              failureMode: failureFields ? failureMode.trim() || null : null,
              severity: failureFields && severity ? severity : null,
              downtimeMinutes: downtime ? Number(downtime) : null,
              technicianNotes: notes.trim() || null,
              source: MaintenanceOutcomeSource.OPERATOR,
              confidence: maintenanceOutcomePolicy.defaultConfidence,
            });
            setHistory((current) => [saved, ...(current ?? [])]);
            setSavedDraft(draftKey);
            onSaved();
          } catch (error) {
            setError(error instanceof Error ? error.message : t("maintenance.outcomeSaveFailed"));
          } finally {
            setBusy(false);
          }
        }}
      >
        <h3>{t("maintenance.recordOutcome")}</h3>
        <p>{t("maintenance.operatorEvidenceCanBecomeAnMlTrainingLabelChooseThe")}</p>
        <TimezoneNote />
        <fieldset>
          <legend>{t("maintenance.result")}</legend>
          <div className="form-grid-two">
            <label>
              {t("maintenance.outcomeDevice")}{" "}
              <select value={deviceId} onChange={(event) => setDeviceId(event.target.value)}>
                {operation.devices.map((device) => (
                  <option value={device.deviceId} key={device.windowId}>
                    {device.deviceName}
                  </option>
                ))}
              </select>
            </label>
            <label>
              {t("maintenance.outcome")}{" "}
              <select
                value={outcomeType}
                onChange={(event) =>
                  setOutcomeType(maintenanceOutcomeTypeSchema.parse(event.target.value))
                }
              >
                {outcomes.map((value) => (
                  <option key={value} value={value}>
                    {t(`maintenance.outcomeType.${value}`)}
                  </option>
                ))}
              </select>
            </label>
          </div>
        </fieldset>
        <fieldset>
          <legend>{t("maintenance.observationAndRecoveryTime")}</legend>
          <div className="form-grid-two">
            <label>
              {t("features.observed")}{" "}
              <input
                required
                type="datetime-local"
                step="1"
                value={observed}
                onChange={(event) => setObserved(event.target.value)}
              />
            </label>
            <label>
              {t("devices.resolved")}{" "}
              <input
                type="datetime-local"
                step="1"
                value={resolved}
                aria-invalid={!validTime}
                onChange={(event) => setResolved(event.target.value)}
              />
            </label>
            <label>
              {t("maintenance.downtimeMinutes")}{" "}
              <input
                min="0"
                type="number"
                step="1"
                value={downtime}
                onChange={(event) => setDowntime(event.target.value)}
              />
            </label>
          </div>
          {!validTime ? (
            <p className="error-message">
              {t("maintenance.resolutionTimeMustNotPrecedeObservation")}
            </p>
          ) : null}
        </fieldset>
        {failureFields ? (
          <fieldset>
            <legend>{t("maintenance.failureDetails")}</legend>
            <div className="form-grid-two">
              <label>
                {t("maintenance.component")}{" "}
                <input value={component} onChange={(event) => setComponent(event.target.value)} />
              </label>
              <label>
                {t("maintenance.failureMode")}{" "}
                <input
                  value={failureMode}
                  onChange={(event) => setFailureMode(event.target.value)}
                />
              </label>
              <label>
                {t("maintenance.outcomeSeverity")}{" "}
                <select
                  value={severity}
                  onChange={(event) =>
                    setSeverity(maintenanceOutcomeSeveritySelectionSchema.parse(event.target.value))
                  }
                >
                  <option value="">{t("maintenance.unset")}</option>
                  {severities.map((value) => (
                    <option key={value} value={value}>
                      {t(`maintenance.outcomeSeverity.${value}`)}
                    </option>
                  ))}
                </select>
              </label>
            </div>
          </fieldset>
        ) : null}
        <label>
          {t("maintenance.technicianNotes")}{" "}
          <textarea value={notes} onChange={(event) => setNotes(event.target.value)} />
        </label>
        <button className="primary-button" disabled={busy || !validTime || !deviceId}>
          {busy ? t("maintenance.recording") : t("maintenance.recordOutcome")}
        </button>
      </form>
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
      <h3>{t("maintenance.savedOutcomes")}</h3>
      {history === null ? (
        <p>{t("maintenance.historyUnavailableOrLoading")}</p>
      ) : !history.length ? (
        <p>{t("maintenance.noRecordedOutcomes")}</p>
      ) : (
        history.map((outcome) => (
          <article className="registry-row" key={outcome.id}>
            <div>
              <strong>{t(`maintenance.outcomeType.${outcome.outcomeType}`)}</strong>
              <TimeDisplay value={outcome.observedAt} />
              <p>
                {operation.devices.find((device) => device.deviceId === outcome.deviceId)
                  ?.deviceName ?? t("features.deviceContextUnavailable")}
              </p>
              <p>{outcome.technicianNotes}</p>
            </div>
          </article>
        ))
      )}
    </section>
  );
}
