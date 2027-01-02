import { codeLabel } from "../../shared/codeLabel";
import { DeviceStatus, listDataSources, listDevices } from "../../devices/devicesApi";
import { VariableRolloutStatus } from "./variableContract";
import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import * as api from "./variablesApi";

interface Target {
  deviceId: string;
  sourceId: string;
  label: string;
}
export function VariableRollout({
  type,
  variableId,
  revision,
  inputPaths,
}: {
  type: string;
  variableId: string;
  revision: number;
  inputPaths: Record<string, string>;
}) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false),
    [busy, setBusy] = useState(false);
  const [targets, setTargets] = useState<Target[]>([]),
    [selected, setSelected] = useState<string[]>([]);
  const [results, setResults] = useState<api.RolloutResult[]>([]),
    [message, setMessage] = useState("");
  async function act(action: () => Promise<void>) {
    setBusy(true);
    setMessage("");
    try {
      await action();
    } catch (error) {
      setMessage(String(error));
    } finally {
      setBusy(false);
    }
  }
  return (
    <section aria-label={t("features.variableRollout")}>
      <button
        className="ghost-button"
        type="button"
        disabled={busy}
        onClick={() =>
          void act(async () => {
            if (open) {
              setOpen(false);
              return;
            }
            const devices = await listDevices({ type, status: DeviceStatus.ACTIVE, limit: 50 });
            const groups = await Promise.all(
              devices.map(async (device) =>
                (await listDataSources(device.id)).map((source) => ({
                  deviceId: device.id,
                  sourceId: source.id,
                  label: `${device.name} · ${source.externalId}`,
                })),
              ),
            );
            setTargets(groups.flat());
            setSelected([]);
            setResults(await api.variableRollouts(type, variableId));
            setOpen(true);
          })
        }
      >
        {open ? t("features.closeRollout") : t("features.rollOutToSelectedSources")}
      </button>
      {open ? (
        <fieldset disabled={busy}>
          <legend>
            {t("features.publishedRevision")} {revision}
            {t("features.selectUpTo50Sources")}
          </legend>
          <p>
            <Trans
              i18nKey="features.usesTheCurrentInputMappingEachSourceIsValidated"
              values={{
                value0: Object.entries(inputPaths)
                  .map(([alias, path]) => `${alias} → ${path}`)
                  .join(", "),
              }}
            />
          </p>
          {targets.length ? (
            targets.map((target) => (
              <label key={target.sourceId} className="checkbox-label">
                <input
                  type="checkbox"
                  checked={selected.includes(target.sourceId)}
                  disabled={!selected.includes(target.sourceId) && selected.length >= 50}
                  onChange={(event) =>
                    setSelected((prior) =>
                      event.target.checked
                        ? [...prior, target.sourceId]
                        : prior.filter((id) => id !== target.sourceId),
                    )
                  }
                />
                {target.label}
              </label>
            ))
          ) : (
            <p>{t("features.noSourcesInTheFirst50ActiveDevicesOfThis")}</p>
          )}
          <div className="action-row">
            <button
              className="ghost-button"
              type="button"
              disabled={!selected.length}
              onClick={() =>
                void act(async () => {
                  const chosen = targets
                    .filter((target) => selected.includes(target.sourceId))
                    .map(({ deviceId, sourceId }) => ({ deviceId, sourceId }));
                  await api.createVariableRollout(type, variableId, revision, chosen, inputPaths);
                  setResults(await api.variableRollouts(type, variableId));
                  setSelected([]);
                  setMessage(t("features.rolloutQueuedRefreshToInspectPerSourceOutcomes"));
                })
              }
            >
              <Trans i18nKey="features.applyToSources" values={{ value0: selected.length }} />
            </button>
            <button
              className="ghost-button"
              type="button"
              onClick={() =>
                void act(async () => setResults(await api.variableRollouts(type, variableId)))
              }
            >
              {t("features.refreshProgress")}
            </button>
          </div>
          <ul>
            {results.map((result) => (
              <li key={result.id}>
                {targets.find((target) => target.sourceId === result.sourceId)?.label ??
                  result.sourceId}
                : {codeLabel(result.status)}
                {result.diagnostic ? ` · ${result.diagnostic}` : ""}
                {result.status === VariableRolloutStatus.FAILED ||
                result.status === VariableRolloutStatus.PENDING ? (
                  <button
                    className="ghost-button"
                    type="button"
                    onClick={() =>
                      void act(async () => {
                        await api.resumeVariableRollout(type, variableId, result.id);
                        setResults(await api.variableRollouts(type, variableId));
                      })
                    }
                  >
                    {t("features.resumeTarget")}
                  </button>
                ) : null}
              </li>
            ))}
          </ul>
        </fieldset>
      ) : null}
      {message ? <p role="status">{message}</p> : null}
    </section>
  );
}
