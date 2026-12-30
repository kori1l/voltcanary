import { useState, useEffect } from "react";
import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";
import {
  getSimulationConfig,
  getSimulationStatus,
  getSimulationRuns,
  listSimulationPresets,
  getSimulationTemplate,
  type SimulationConfig,
  type SimulationRun,
  type SimulationPreset,
} from "./src/simulation/simulationApi";
import { SimulationSettingsForm } from "./src/devices/details/SimulationSettingsForm";
import { readSimulationSettings, updateSimulationYaml } from "./src/devices/details/simulationYaml";
import { VehicleRouteEditor } from "./src/vehicles/VehicleRouteEditor";
import { date, vehicleCode, type Snapshot } from "./device-card-model";
import t from "./device-card-tabs.ru.json";
import r from "./device-card.ru.json";

enum Profile {
  Gps = "VEHICLE_GPS",
  Fridge = "FRIDGE",
  Generic = "GENERIC_APPLIANCE",
}
enum Pane {
  Template = "templates",
  History = "runs",
}
const templateSource = "preview-device";
function localized<T>(labels: Record<string, T>, key: string): T | undefined {
  return Object.prototype.hasOwnProperty.call(labels, key) ? labels[key] : undefined;
}
const presetTitle = (preset: SimulationPreset) =>
  localized(t.presetLabels, preset.id)?.[0] ?? preset.name;
function Draft({ profile, preset }: { profile: string; preset: SimulationPreset }) {
  const [yaml, setYaml] = useState<string | null>(),
    [initial, setInitial] = useState("");
  useEffect(() => {
    let live = true;
    getSimulationTemplate(profile, templateSource, preset.id)
      .then((res) => {
        if (live) {
          setInitial(res.yamlConfig);
          setYaml(res.yamlConfig);
        }
      })
      .catch(() => {
        if (live) setYaml(null);
      });
    return () => {
      live = false;
    };
  }, [profile, preset.id]);
  return (
    <section className="dc-panel">
      <div className="dc-inline">
        <h3>{presetTitle(preset)}</h3>
        <i />
        <button disabled={!initial || initial === yaml} onClick={() => setYaml(initial)}>
          {t.reset}
        </button>
      </div>
      <p>{localized(t.presetLabels, preset.id)?.[1] ?? preset.description}</p>
      <small>
        {t.expected} ·{" "}
        {preset.expectedAlerts?.map((key) => localized(t.alertLabels, key) ?? key).join(", ") ||
          "—"}
      </small>
      {yaml === undefined ? (
        <p>{r.loading}</p>
      ) : yaml === null ? (
        <p>{r.unavailable}</p>
      ) : (
        <>
          <details open>
            <summary>{t.parameters}</summary>
            {profile === Profile.Gps && <VehicleRouteEditor yaml={yaml} onChange={setYaml} />}
            <SimulationSettingsForm
              settings={readSimulationSettings(yaml)}
              profile={profile}
              onChange={(k, v) => setYaml(updateSimulationYaml(yaml, k, v))}
            />
          </details>
          <details>
            <summary>{t.advanced}</summary>
            <textarea
              aria-label={t.advanced}
              className="yaml-editor"
              value={yaml}
              onChange={(e) => setYaml(e.target.value)}
              spellCheck={false}
            />
          </details>
        </>
      )}
    </section>
  );
}
function History({ id }: { id: string }) {
  const [page, setPage] = useState(0),
    [result, setResult] = useState<Awaited<ReturnType<typeof getSimulationRuns>> | null>();
  useEffect(() => {
    const ctrl = new AbortController();
    setResult(undefined);
    getSimulationRuns(id, page, ctrl.signal)
      .then((v) => {
        if (!ctrl.signal.aborted) setResult(v);
      })
      .catch((e) => {
        if (!ctrl.signal.aborted)
          setResult(
            e instanceof ApiError && e.status === HttpStatus.NOT_FOUND
              ? { content: [], page, size: 0, totalPages: 0, totalElements: 0 }
              : null,
          );
      });
    return () => ctrl.abort();
  }, [id, page]);
  return (
    <section className="dc-panel">
      <h3>{t.runs}</h3>
      {result?.content.length ? (
        <>
          <div className="dc-scroll">
            <table>
              <thead>
                <tr>
                  <th>{t.state}</th>
                  <th>{t.model}</th>
                  <th>{t.started}</th>
                  <th>{t.ended}</th>
                  <th>{t.samples}</th>
                </tr>
              </thead>
              <tbody>
                {result.content.map((v, i) => (
                  <tr key={v.runId ?? i}>
                    <td>{t.runStates[v.status]}</td>
                    <td>{v.profile}</td>
                    <td>{v.startedAt ? date(v.startedAt) : "—"}</td>
                    <td>{v.stoppedAt ? date(v.stoppedAt) : "—"}</td>
                    <td>{v.generatedPoints}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="dc-inline">
            <button disabled={!page} onClick={() => setPage(page - 1)}>
              {t.previous}
            </button>
            {page + 1} / {result.totalPages}
            <button disabled={page + 1 >= result.totalPages} onClick={() => setPage(page + 1)}>
              {t.next}
            </button>
          </div>
        </>
      ) : (
        <p>{result === undefined ? r.loading : result === null ? r.unavailable : t.noRuns}</p>
      )}
    </section>
  );
}
export function Simulation({ data }: { data: Snapshot }) {
  const id = data.device.id;
  const [config, setConfig] = useState<SimulationConfig | null>(),
    [run, setRun] = useState<SimulationRun | null>(),
    [presets, setPresets] = useState<SimulationPreset[] | null>();
  const [pane, setPane] = useState(Pane.Template),
    [runtimeFailed, setRuntimeFailed] = useState(false),
    [selected, setSelected] = useState(""),
    [failed, setFailed] = useState(false);
  useEffect(() => {
    let live = true;
    getSimulationConfig(id)
      .then((c) => {
        if (live) setConfig(c);
      })
      .catch((e) => {
        if (live) {
          setFailed(!(e instanceof ApiError && e.status === HttpStatus.NOT_FOUND));
          setConfig(null);
        }
      });
    getSimulationStatus(id)
      .then((v) => {
        if (live) setRun(v);
      })
      .catch((error) => {
        if (live) {
          setRuntimeFailed(!(error instanceof ApiError && error.status === HttpStatus.NOT_FOUND));
          setRun(null);
        }
      });
    listSimulationPresets()
      .then((v) => {
        if (live) setPresets(v);
      })
      .catch(() => {
        if (live) setPresets(null);
      });
    return () => {
      live = false;
    };
  }, [id]);
  const profile =
    config?.profile ??
    (data.device.type === vehicleCode
      ? Profile.Gps
      : data.device.type === Profile.Fridge
        ? Profile.Fridge
        : Profile.Generic);
  const available = presets?.filter(
    (p) => p.compatibleProfiles?.includes(profile) ?? profile !== Profile.Gps,
  );
  const preset = available?.find((v) => v.id === selected) ?? available?.[0];
  return (
    <>
      <div className="dc-facts">
        <div>
          <small>{t.config}</small>
          <b>
            {config
              ? t.configStates[config.status]
              : config === undefined
                ? r.loading
                : failed
                  ? r.unavailable
                  : t.noConfig}
          </b>
          <small>
            {config
              ? t.version + " " + config.yamlVersion + " · " + date(config.updatedAt)
              : config === null && !failed
                ? t.noConfigHelp
                : ""}
          </small>
        </div>
        <div>
          <small>{config ? t.model : t.simulationPreview}</small>
          <b>{localized(t.profileLabels, profile) ?? profile}</b>
          <small>{config?.protocol}</small>
        </div>
        <div>
          <small>{t.runtime}</small>
          <b>
            {run
              ? t.runStates[run.status]
              : run === undefined
                ? r.loading
                : runtimeFailed
                  ? r.unavailable
                  : t.noRun}
          </b>
          <small>{run?.startedAt ? date(run.startedAt) : t.refresh}</small>
        </div>
        <div>
          <small>{t.samples}</small>
          <b>{run?.generatedPoints?.toLocaleString("ru") ?? "—"}</b>
        </div>
      </div>
      <div className="dc-inline">
        <div className="dc-seg">
          {Object.values(Pane).map((x) => (
            <button key={x} aria-pressed={pane === x} onClick={() => setPane(x)}>
              {t[x]}
            </button>
          ))}
        </div>
        <small>{t.local}</small>
      </div>
      <div hidden={pane !== Pane.Template}>
        <div className="dc-scope">
          <section className="dc-panel">
            <h3>{t.templates}</h3>
            <div className="dc-picker">
              {available?.map((p) => (
                <button
                  key={p.id}
                  aria-pressed={preset?.id === p.id}
                  onClick={() => setSelected(p.id)}
                >
                  {presetTitle(p)}
                </button>
              ))}
            </div>
          </section>
          {preset && config !== undefined ? (
            <Draft key={JSON.stringify([profile, preset.id])} preset={preset} profile={profile} />
          ) : (
            <section className="dc-panel">
              {config === undefined || presets === undefined
                ? r.loading
                : presets === null
                  ? r.unavailable
                  : t.noPresets}
            </section>
          )}
        </div>
      </div>
      {pane === Pane.History && <History id={id} />}
    </>
  );
}
