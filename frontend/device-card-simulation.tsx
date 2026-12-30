import { parseDocument, isMap } from "yaml";
import { Download, RotateCcw, Check, FileCode2 } from "lucide-react";
import { z } from "zod";

import { download, Clear, Csv } from "./device-card-tools";
import { useState, useEffect } from "react";
import { ApiError } from "./src/api/client";
import { HttpStatus } from "./src/api/httpStatus";
import {
  SimulationRunStatus,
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
enum Editor {
  Settings = "settings",
  Faults = "faults",
  Route = "route",
  Yaml = "yaml",
  Diff = "showDiff",
}
function Draft({
  profile,
  preset,
  drafts,
}: {
  profile: string;
  preset: SimulationPreset;
  drafts: Map<string, string>;
}) {
  const gps = profile === Profile.Gps;
  const [editor, setEditor] = useState(
    gps ? Editor.Route : preset.expectedAlerts?.length ? Editor.Faults : Editor.Settings,
  );
  const [validation, validate] = useState("");
  const [edited, edit] = useState(drafts.get(preset.id));
  function setYaml(value: string) {
    validate("");
    edit(value);
    drafts.set(preset.id, value);
  }
  function check(value: string) {
    const doc = parseDocument(value, { prettyErrors: false });
    const error = doc.errors[0];
    validate(
      error || !isMap(doc.contents)
        ? t.badYaml +
            (error ? " " + t.line + " " + value.slice(0, error.pos[0]).split("\n").length : "")
        : t.validYaml,
    );
  }

  const [loaded, setLoaded] = useState<string | null>(),
    [initial, setInitial] = useState("");
  useEffect(() => {
    let live = true;
    getSimulationTemplate(profile, templateSource, preset.id)
      .then((res) => {
        if (live) {
          setInitial(res.yamlConfig);
          setLoaded(res.yamlConfig);
        }
      })
      .catch(() => {
        if (live) setLoaded(null);
      });
    return () => {
      live = false;
    };
  }, [profile, preset.id]);
  const yaml = edited ?? loaded;
  const before = initial.split("\n"),
    after = (yaml ?? "").split("\n");
  const changes = Array.from({ length: Math.max(before.length, after.length) }, (_, i) => i).filter(
    (i) => before[i] !== after[i],
  );
  const settings = yaml ? readSimulationSettings(yaml) : undefined;
  return (
    <section className="dc-panel dc-draft" data-mode={editor}>
      <div className="dc-inline">
        <h2>{presetTitle(preset)}</h2>
        <span className="dc-chip">{loaded && changes.length ? t.draft : t.sample}</span>
        <i />
        {yaml && (
          <button onClick={() => download(yaml, "simulation.yaml")}>
            <Download />
            {t.saveYaml}
          </button>
        )}
        <button disabled={!initial || initial === yaml} onClick={() => setYaml(initial)}>
          <RotateCcw />
          {t.reset}
        </button>
      </div>
      <p>{localized(t.presetLabels, preset.id)?.[1] ?? preset.description}</p>
      <div className="dc-inline dc-summary">
        {settings && (
          <>
            <span>
              {t.interval} <b>{settings.interval || "—"}</b>
            </span>
            <span>
              {t.duration} <b>{settings.duration || "—"}</b>
            </span>
          </>
        )}
        <span>
          {t.expected}
          <b>
            {" "}
            ·{" "}
            {preset.expectedAlerts?.map((key) => localized(t.alertLabels, key) ?? key).join(", ") ||
              "—"}
          </b>
        </span>
      </div>
      {yaml === undefined ? (
        <p>{r.loading}</p>
      ) : yaml === null ? (
        <p>{r.unavailable}</p>
      ) : (
        <>
          <div className="dc-inline">
            <div className="dc-seg">
              {Object.values(Editor)
                .filter((v) => v !== (gps ? Editor.Faults : Editor.Route))
                .map((v) => (
                  <button key={v} aria-pressed={editor === v} onClick={() => setEditor(v)}>
                    {v === Editor.Yaml && <FileCode2 />}
                    {t[v]} {v === Editor.Diff ? changes.length : ""}
                  </button>
                ))}
            </div>
            <i />
            <button onClick={() => check(yaml)}>
              <Check />
              {t.checkYaml}
            </button>
          </div>
          {validation && (
            <p role="status" className={validation === t.validYaml ? "dc-success" : "dc-red"}>
              {validation}
            </p>
          )}
          {editor === Editor.Route && <VehicleRouteEditor yaml={yaml} onChange={setYaml} />}
          {(editor === Editor.Settings || editor === Editor.Faults) && (
            <SimulationSettingsForm
              settings={readSimulationSettings(yaml)}
              profile={profile}
              onChange={(k, v) => setYaml(updateSimulationYaml(yaml, k, v))}
            />
          )}
          {editor === Editor.Yaml && (
            <textarea
              className="yaml-editor"
              aria-label={t.advanced}
              value={yaml}
              onChange={(e) => setYaml(e.target.value)}
              spellCheck={false}
            />
          )}
          {editor === Editor.Diff &&
            (changes.length ? (
              <div className="dc-scroll">
                <table>
                  <thead>
                    <tr>
                      <th>{t.line}</th>
                      <th>{t.sample}</th>
                      <th>{t.draft}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {changes.map((i) => (
                      <tr key={i}>
                        <td>{i + 1}</td>
                        <td>
                          <code>{before[i]}</code>
                        </td>
                        <td>
                          <code>{after[i]}</code>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <p>{t.noDiff}</p>
            ))}
        </>
      )}
    </section>
  );
}
function History({ id }: { id: string }) {
  const [state, setState] = useState<SimulationRunStatus>();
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
  const visible = result?.content.filter((v) => !state || v.status === state) ?? [];
  return (
    <section className="dc-panel">
      <div className="dc-inline">
        <h3>
          {t.runs} · {result?.totalElements ?? "—"}
        </h3>
        <i />
        {result?.content.length ? (
          <>
            <small>{t.limit}</small>
            <select
              aria-label={t.state}
              value={state ?? ""}
              onChange={(e) =>
                setState(z.nativeEnum(SimulationRunStatus).safeParse(e.target.value).data)
              }
            >
              <option value="">{t.allStates}</option>
              {Object.values(SimulationRunStatus).map((v) => (
                <option key={v} value={v}>
                  {t.runStates[v]}
                </option>
              ))}
            </select>
            <Csv
              head={[t.state, t.model, t.started, t.ended, t.samples]}
              name="runs"
              rows={visible.map((v) => [
                t.runStates[v.status],
                v.profile,
                v.startedAt,
                v.stoppedAt,
                v.generatedPoints,
              ])}
            />
          </>
        ) : null}
      </div>
      {result?.content.length ? (
        <>
          {!visible.length && <p>{r.noMatches}</p>}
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
                {visible.map((v, i) => (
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
  const [drafts] = useState(() => new Map<string, string>());
  const [filter, setFilter] = useState(""),
    [alarms, setAlarms] = useState(false);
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
  const filtered = available?.filter(
    (p) =>
      (!alarms || p.expectedAlerts?.length) &&
      [presetTitle(p), p.name, p.description, ...(p.metrics ?? [])]
        .join(" ")
        .toLowerCase()
        .includes(filter.trim().toLowerCase()),
  );
  const preset = filtered?.find((v) => v.id === selected) ?? filtered?.[0];
  return (
    <>
      {config === null && !failed && !run && !runtimeFailed ? (
        <div className="dc-inline dc-sim-status">
          <b>{t.noConfig}</b>
          <span>{localized(t.profileLabels, profile) ?? profile}</span>
          <i />
          <strong>{t.localOnly}</strong>
        </div>
      ) : (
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
      )}
      <div className="dc-inline">
        <div className="dc-seg">
          {Object.values(Pane).map((x) => (
            <button key={x} aria-pressed={pane === x} onClick={() => setPane(x)}>
              {t[x]}
            </button>
          ))}
        </div>
        {pane === Pane.Template && <small>{t.localHint}</small>}
      </div>
      <div hidden={pane !== Pane.Template}>
        <div className="dc-scope">
          <section className="dc-panel">
            <div className="dc-inline">
              <h3>
                {t.templates} · {filtered?.length ?? "—"}
              </h3>
              <i />
              <Clear
                enabled={!!filter || alarms}
                onClick={() => {
                  setFilter("");
                  setAlarms(false);
                }}
              />
            </div>
            <input
              type="search"
              aria-label={t.presetSearch}
              placeholder={t.presetSearch}
              value={filter}
              onChange={(e) => setFilter(e.target.value)}
            />
            {available?.some((v) => v.expectedAlerts?.length) && (
              <button aria-pressed={alarms} onClick={() => setAlarms(!alarms)}>
                {t.alertsOnly}
              </button>
            )}
            {filtered?.length === 0 && <p>{r.noMatches}</p>}
            <div className="dc-picker">
              {filtered?.map((p) => (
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
            <Draft
              drafts={drafts}
              key={JSON.stringify([profile, preset.id])}
              preset={preset}
              profile={profile}
            />
          ) : (
            <section className="dc-panel">
              {config === undefined || presets === undefined
                ? r.loading
                : presets === null
                  ? r.unavailable
                  : available?.length
                    ? r.noMatches
                    : t.noPresets}
            </section>
          )}
        </div>
      </div>
      {pane === Pane.History && <History id={id} />}
    </>
  );
}
