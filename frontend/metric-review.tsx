import r from "./metric-review.ru.json";
import React, { useState, useEffect } from "react";
import {
  ArrowLeft,
  ArrowRight,
  Check,
  CheckCircle2,
  Database,
  Eye,
  FileJson,
  Layers,
  ListFilter,
  Radio,
  RotateCcw,
  Search,
  SlidersHorizontal,
  TriangleAlert,
  Save,
  BookOpen,
  Settings2,
} from "lucide-react";
import { BrandLogo } from "./src/components/BrandLogo";
import {
  TelemetryFieldType as Kind,
  MAX_TELEMETRY_FIELDS as limit,
} from "./src/telemetry/telemetryFieldContract";
import "./metric-review.css";
enum Variant {
  Quick = "quick",
  Guide = "guide",
  Table = "table",
  Match = "match",
}
enum Step {
  Sample,
  Fields,
  Review,
  Saved,
  Applied,
  Confirmed,
}
enum Filter {
  All,
  Selected,
  Excluded,
  Uncertain,
  Errors,
}
enum Sample {
  Plug,
  Pump,
  Transport,
  Probe,
  Server,
  Plant,
}
enum Problem {
  None,
  Denied,
  Conflict,
  Missing,
  Wrong,
}
const variants = Object.values(Variant);
const variantNames = [r.quick, r.ui_b1_rekomendatsii, r.ui_b2_tablitsa, r.ui_b3_po_shablonu];
const samples = [
  r.ui_holodil_nik_7_poley,
  r.ui_nasos_50_poley,
  r.ui_tramvay_gps,
  r.ui_datchik_mqtt,
  r.ui_server_http,
  r.ui_stanok_opc_ua,
];
const scenes = ["fridge", "pump", "tram", "extra", "http", "opc"];
const conditions = [
  r.ui_bez_sboev,
  r.ui_net_prava_naznachit_,
  r.ui_shablon_izmenyon,
  r.ui_net_vybrannyh_poley,
  r.ui_drugoy_istochnik,
];
const steps = [
  r.ui_soobschenie,
  r.ui_pokazateli,
  r.ui_shablon,
  r.ui_naznachenie,
  r.ui_proverka,
  r.ui_gotovo,
];
const filters = [r.ui_vse, r.ui_v_shablone, r.ui_isklyucheny, r.ui_utochnit_, r.ui_oshibki];
const maxName = 80,
  maxUnit = 24,
  maxKey = 64,
  maxTemplates = 50,
  deviceFieldCount = 50;
const kinds = [Kind.NUMBER, Kind.BOOLEAN, Kind.STRING],
  kindNames = [r.ui_chislo, r.ui_da_net, r.ui_tekst];
const canonical = new Set([
  "latitude",
  "longitude",
  "speedKmh",
  "headingDeg",
  "ignition",
  "fuelPercent",
  "odometerKm",
  "activePowerW",
  "voltageV",
  "currentA",
  "energyWh",
  "rssi",
  "temperatureC",
  "vibrationMmS",
  "runtimeHours",
  "powerFactor",
  "frequencyHz",
]);
const reserved = new Set(["configuredFields", "transport", "processingContext"]);
type Value = number | string | boolean;
function row(
  path: string,
  label: string,
  value: Value,
  unit = "",
  store = true,
  display = store,
  uncertain = false,
) {
  const type =
    typeof value === "number"
      ? Kind.NUMBER
      : typeof value === "boolean"
        ? Kind.BOOLEAN
        : Kind.STRING;
  return { path, key: path, label, value, unit, type, store, display, uncertain };
}
type Row = ReturnType<typeof row>;
type Rule = Omit<Row, "value" | "uncertain">;
type Template = { name: string; rules: Rule[] };
const presets = [
  r.ui_energiya_i_rele,
  r.ui_nasosnaya_stantsiya,
  r.ui_polozhenie_i_skorost_,
  r.ui_usloviya_v_kamere,
  r.ui_nagruzka_servera,
  r.ui_rabota_privoda,
];
const defaults = [
  r.ui_rozetka_holodil_nika,
  r.ui_kontrol_nasosa,
  r.ui_transport_hsl,
  r.ui_klimat_kamery,
  r.ui_sostoyanie_servera,
  r.ui_privod_stanka,
];
const data: Row[][] = [
  [
    row("activePowerW", r.ui_aktivnaya_moschnost_, 152.4, "W"),
    row("voltageV", r.ui_napryazhenie, 231.2, "V"),
    row("currentA", r.ui_sila_toka, 0.68, "A"),
    row("energyWh", r.ui_nakoplennaya_energiya, 12450.7, "Wh", true, false),
    row("temperature", r.ui_temperatura, 38.5, "°C", false, false, true),
    row("output", r.ui_rele_vklyucheno, true),
    row("rssi", r.ui_signal_wi_fi, -61, "dBm", false),
  ],
  [
    row("pressureBar", r.ui_davlenie_na_vyhode, 4.8, "bar"),
    row("inletBar", r.ui_davlenie_na_vhode, 1.2, "bar"),
    row("temperatureC", r.ui_temperatura_dvigatelya, 64.2, "°C"),
    row("vibrationMmS", r.ui_vibratsiya, 2.5, "mm/s"),
    row("flowRate", r.ui_rashod, 125, "l/min"),
    row("motorRPM", r.ui_chastota_vrascheniya, 1450, "rpm"),
    row("activePowerW", r.ui_aktivnaya_moschnost_, 1450, "W"),
    row("runtimeHours", r.ui_narabotka, 612, "h", true, false),
    row("running", r.ui_dvigatel_zapuschen, true),
    row("temperature", r.ui_temperatura, 42, "°C", false, false, true),
    row("alarmCode", r.ui_kod_oshibki, 0, "", true, false),
    row("firmware", r.ui_proshivka, "3.4.1", "", false),
  ],
  [
    row("latitude", r.ui_shirota, 60.17, "deg"),
    row("longitude", r.ui_dolgota, 24.94, "deg"),
    row("speedKmh", r.ui_skorost_, 27, "km/h"),
    row("headingDeg", r.ui_kurs, 90, "deg"),
    row("transport.destination", r.ui_naznachenie, "Pasila"),
    row("transport.doorsOpen", r.ui_dveri_otkryty, false),
    row("transport.routeId", r.ui_marshrut, "4", "", true, false),
  ],
  [
    row("temperatureC", r.ui_temperatura_kamery, 4.2, "°C"),
    row("humidity", r.ui_vlazhnost_, 74, "%"),
    row("battery", r.ui_zaryad_batarei, 92, "%", true, false),
    row("doorOpen", r.ui_dver_otkryta, false),
  ],
  [
    row("cpuLoad", r.ui_zagruzka_protsessora, 37, "%"),
    row("memory", r.ui_ispol_zovanie_pamyati, 8, "GB"),
    row("online", r.ui_v_seti, true),
  ],
  [
    row("speedRpm", r.ui_skorost_privoda, 1460, "rpm"),
    row("activePowerW", r.ui_moschnost_, 1240, "W"),
    row("running", r.ui_privod_rabotaet, true),
  ],
];
const pumpChannels = [
    r.ui_tok,
    r.ui_temperatura,
    r.ui_napryazhenie,
    r.ui_vibratsiya,
    r.ui_moschnost_,
  ],
  units = ["A", "°C", "V", "mm/s", "W"],
  bases = [3, 56, 229, 2, 1250];
for (let i = 0; data[Sample.Pump].length < deviceFieldCount; i++) {
  const k = i % pumpChannels.length;
  data[Sample.Pump].push(
    row(
      "channel_" + (i + 1),
      pumpChannels[k] + " · " + (Math.floor(i / pumpChannels.length) + 1),
      bases[k] + Math.floor(i / pumpChannels.length),
      units[k],
      false,
    ),
  );
}
const text = (v: Value) =>
  typeof v === "boolean" ? (v ? r.ui_da : r.ui_net) : v.toLocaleString("ru");
const reading = (f: Row) => text(f.value) + " " + f.unit;
const asRule = ({ value, uncertain, ...rule }: Row) => rule;
const selected = (rows: Row[]) => rows.filter((f) => f.store);
function issues(rows: Row[], source: Row[]) {
  const chosen = selected(rows);
  return rows.map((f, i) => {
    if (!f.store) return "";
    if (!/^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*){0,3}$/.test(f.path)) return r.missing;
    if (!f.label.trim() || f.label.length > maxName || f.unit.length > maxUnit)
      return r.ui_prover_te_nazvanie_i_edinitsu;
    if (f.uncertain) return r.ui_utochnite_naznachenie;
    if (
      !/^[A-Za-z][A-Za-z0-9_.]*$/.test(f.key) ||
      f.key.length > maxKey ||
      reserved.has(f.key) ||
      f.key.startsWith("var_")
    )
      return r.ui_nedopustimyy_klyuch;
    if (chosen.filter((x) => x.key === f.key).length > 1) return r.ui_klyuch_povtoryaetsya;
    if (canonical.has(f.key) && f.path !== f.key)
      return r.ui_standartnyy_klyuch_trebuet_odnoimyonnogo_puti;
    if (f.type !== source[i].type) return r.ui_tip_otlichaetsya_ot_soobscheniya;
    if (f.unit === Kind.BOOLEAN && f.type === Kind.NUMBER) return r.ui_edinitsa_zarezervirovana;
    if (
      ["latitude", "longitude"].includes(f.key) &&
      !(chosen.some((x) => x.key === "latitude") && chosen.some((x) => x.key === "longitude"))
    )
      return r.ui_vyberite_obe_koordinaty;
    return "";
  });
}
function packet(rows: Row[]) {
  const metrics: Record<string, Value | Record<string, Value>> = {};
  const transport: Record<string, Value> = {};
  for (const f of rows) {
    if (f.path.startsWith("transport.")) transport[f.path.split(".")[1]] = f.value;
    else metrics[f.path] = f.value;
  }
  if (Object.keys(transport).length) metrics.transport = transport;
  return JSON.stringify({ metrics }, null, 2);
}
const libraryKey = "vc-metrics-library-v1";
function library(): Template[] {
  try {
    return JSON.parse(sessionStorage.getItem(libraryKey) ?? "[]");
  } catch {
    return [];
  }
}
type Props = {
  name: string;
  source: string;
  protocol: string;
  scene: string;
  signal: string;
  workspace: string;
  onExit: () => void;
  onAdd: () => void;
  onBack: () => void;
};
function fixture(p: Props): Sample {
  const match = data.findIndex((rows) => rows[0].path === p.signal);
  return p.signal.includes("latitude")
    ? Sample.Transport
    : match >= 0
      ? match
      : Math.max(0, scenes.indexOf(p.scene));
}
export function MetricReview(p: Props) {
  const directFields = new URLSearchParams(location.search).has("fields");
  const variantParam = new URLSearchParams(location.search).get("metrics");
  const sample = fixture(p);
  const source = data[sample].map((f, i) =>
    i === 0 && p.signal && !p.signal.includes("latitude") && p.signal !== f.path
      ? { ...f, path: p.signal, key: p.signal, label: p.signal, uncertain: true }
      : f,
  );
  const variant = variants.find((v) => v === variantParam) ?? Variant.Quick;
  const basicCount = 3;
  const initialTemplate: Template = {
    name: presets[sample],
    rules: [
      ...selected(source).slice(0, basicCount).map(asRule),
      asRule(row("deviceSerial", r.ui_seriynyy_nomer, "VC-01")),
    ],
  };
  const [saved, save] = useState(library);

  const templates = [
    initialTemplate,
    {
      name: r.minimal + " · " + defaults[sample],
      rules: selected(source).slice(0, basicCount).map(asRule),
    },
    { name: defaults[sample], rules: selected(source).map(asRule) },
    ...saved,
  ];
  const key = "vc-metrics-draft-4:" + p.name + ":" + p.source + ":" + p.signal;
  const defaultIndex = templates.length - saved.length - 1;
  const noBase = -1;
  const checkDelayMs = 1200;
  const suitable = (t: Template) =>
    t.rules.every((rule) =>
      source.some((f) => f.path === rule.path && f.type === rule.type && !f.uncertain),
    );
  const lastMatch = templates.reduce(
    (best, t, i) => (i > defaultIndex && suitable(t) ? i : best),
    suitable(templates[defaultIndex]) ? defaultIndex : noBase,
  );
  function paired(t: Template) {
    return source.map((f) => {
      const rule = t.rules.find((x) => x.path === f.path);
      return rule
        ? { ...f, ...rule, uncertain: f.uncertain && rule.label === f.label }
        : { ...f, store: false, display: false };
    });
  }
  function prepare(v: Variant) {
    const chosen = initialTemplate.rules.map((f) => f.path);
    return {
      v,
      step: v === Variant.Quick ? Step.Fields : Step.Sample,
      rows:
        v === Variant.Quick && lastMatch !== noBase
          ? paired(templates[lastMatch])
          : v === Variant.Match
            ? source.map((f) =>
                chosen.includes(f.path) ? f : { ...f, store: false, display: false },
              )
            : source,
      name: templates.some((t) => t.name === defaults[sample])
        ? defaults[sample] + " · " + r.copy + " " + (saved.length + 1)
        : defaults[sample],
      reused: false,
      confirmedAt: "",
      base: v === Variant.Quick ? lastMatch : 0,
      problem: Problem.None,
      stamp: new Date().toLocaleTimeString("ru"),
      assign: false,
    };
  }
  const [s, set] = useState<ReturnType<typeof prepare>>(() => {
    try {
      return (
        (!variantParam && JSON.parse(sessionStorage.getItem(key) ?? "null")) || {
          ...prepare(variant),
          step: variant === Variant.Quick || directFields ? Step.Fields : Step.Sample,
        }
      );
    } catch {
      return prepare(variant);
    }
  });
  const [query, search] = useState(""),
    [filter, filterBy] = useState(Filter.All),
    [index, focus] = useState(-1),
    [raw, showRaw] = useState(false),
    [all, expand] = useState(false),
    [pause, hold] = useState(false);
  const { v, step, rows, problem } = s;
  const quick = v === Variant.Quick;
  const table = quick || v === Variant.Table,
    guide = v === Variant.Guide;
  const base = templates[s.base] ?? initialTemplate;
  const missing = base.rules.filter((x) => !source.some((f) => f.path === x.path));
  const inBase = (f: Row) => base.rules.some((x) => x.path === f.path);
  const patch = (part: Partial<typeof s>) => set((prev) => ({ ...prev, ...part }));
  const clear = () => {
    search("");
    filterBy(Filter.All);
    focus(-1);
    expand(false);
    showRaw(false);
    hold(false);
  };
  const go = (step: Step) => {
    clear();
    patch({ step });
  };
  useEffect(() => {
    sessionStorage.setItem(key, JSON.stringify(s));
  }, [s, key]);
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [quick ? Step.Fields : step, v, pause]);
  const edit = (i: number, part: Partial<Row>) =>
    patch({ rows: rows.map((f, n) => (n === i ? { ...f, ...part } : f)) });
  const chosen = selected(rows),
    visible = chosen.filter((f) => f.display);
  const errors = issues(rows, source);
  const error =
    chosen.length > limit
      ? r.ui_sverh_limita_ + (chosen.length - limit)
      : !chosen.length
        ? r.ui_vyberite_hotya_by_odno_pole
        : errors.find(Boolean);
  const same =
    (v === Variant.Match || (quick && s.base !== noBase)) &&
    !error &&
    chosen.length === base.rules.length &&
    chosen.every((f) =>
      base.rules.some((rule) => JSON.stringify(asRule(f)) === JSON.stringify(rule)),
    );
  const nameError =
    !s.name.trim() || s.name.length > maxName
      ? r.ui_nazvanie_ot_1_do_80_simvolov
      : templates.some((x) => x.name.toLowerCase() === s.name.trim().toLowerCase())
        ? r.ui_imya_uzhe_ispol_zuetsya_sohranite_pod_drugim_nazva
        : saved.length >= maxTemplates
          ? r.ui_biblioteka_zapolnena
          : "";
  const filtered = rows
    .map((f, i) => i)
    .filter((i) => {
      const f = rows[i];
      return (
        [true, f.store, !f.store, f.uncertain, !!errors[i]][filter] &&
        [f.path, f.key, f.label, f.unit]
          .join(" ")
          .toLowerCase()
          .includes(query.trim().toLowerCase())
      );
    });
  const changeSet = (store: boolean) =>
    patch({
      rows: rows.map((f, i) =>
        filtered.includes(i) ? { ...f, store, display: store && (f.display || !f.store) } : f,
      ),
    });
  const switchTemplate = (base: number) => {
    if (quick) {
      patch({
        base,
        rows: base === noBase ? source : paired(templates[base]),
        step: Step.Fields,
        confirmedAt: "",
      });
      clear();
      return;
    }
    const template = templates[base];
    patch({
      base,
      rows: source.map((f) => {
        const rule = template.rules.find((x) => x.path === f.path);
        return rule ? { ...f, ...rule, uncertain: false } : { ...f, store: false, display: false };
      }),
    });
    clear();
  };
  const action = (title: string, run: () => void, off = false) => (
    <button className="primary" onClick={run} disabled={off}>
      {title}
      <ArrowRight />
    </button>
  );
  const alert = (message: string) => (
    <div className="warning">
      <TriangleAlert />
      {message}
    </div>
  );
  const sampleJson = (
    <div className="mx-json">
      <div className="line">
        <b>{r.ui_posle_adaptera_metrics}</b>
        <button onClick={() => showRaw(false)}>{r.ui_skryt_}</button>
      </div>
      <pre>{packet(source)}</pre>
    </div>
  );
  const context = (
    <div className="mx-source">
      <Radio />
      <b>{p.name}</b>
      <span>{p.protocol}</span>
      <span>{p.source}</span>
      <span>
        {r.sampleTime} · {s.stamp}
      </span>
      <button className="link" onClick={() => showRaw(!raw)}>
        <FileJson />
        JSON
      </button>
    </div>
  );
  const summary = (
    <div className="mx-count">
      <span>
        <Database />
        {r.ui_v_shablone}{" "}
        <b>
          {chosen.length} / {limit}
        </b>
      </span>
      <span>
        <Eye />
        {r.ui_pokazyvat_} <b>{visible.length}</b>
      </span>
      <span>
        {r.ui_isklyucheno} <b>{rows.length - chosen.length}</b>
      </span>
    </div>
  );
  const sampleView = (
    <div className="mx-intro">
      <section>
        <h2>
          <Radio />
          {r.ui_probnoe_soobschenie_polucheno}
        </h2>
        <p>{r.ui_proveryaem_sostav_soobscheniya_do_zapisi_v_istoriy}</p>
        <div className="mx-preview">
          {source.slice(0, 7).map((f) => (
            <div key={f.path}>
              <span>{f.path}</span>
              <b>{reading(f)}</b>
            </div>
          ))}
        </div>
        {source.length > 7 && (
          <button onClick={() => showRaw(!raw)}>
            {r.ui_vse_polya_} {source.length}
          </button>
        )}
      </section>
      <section>
        <h2>
          {r.ui_poley_v_soobschenii} {source.length}
        </h2>
        {[Kind.NUMBER, Kind.BOOLEAN, Kind.STRING].map((t, i) => (
          <div className="line" key={t}>
            <span>{kindNames[i]}</span>
            <b>{source.filter((f) => f.type === t).length}</b>
          </div>
        ))}
        {source.length > limit ? (
          alert(r.ui_odin_shablon_vmeschaet_32_polya_vyberite_nuzhnye_d)
        ) : source.some((f) => f.uncertain) ? (
          alert(r.ui_u_polya_temperature_net_ukazaniya_na_mesto_izmeren)
        ) : (
          <p>{r.ui_prover_te_naznachenie_tipy_i_edinitsy_pered_sohran}</p>
        )}
        {action(
          [r.ui_proverit_rekomendatsii, r.ui_otkryt_tablitsu, r.ui_podobrat_shablon][
            variants.indexOf(v) - variants.indexOf(Variant.Guide)
          ],
          () => go(Step.Fields),
        )}
      </section>
    </div>
  );
  const f = rows[index];
  const inspector = f && (
    <section className="mx-inspect">
      <div className="line">
        <h2>
          <Settings2 />
          {r.ui_parametry_polya}
        </h2>
        <button className="link" onClick={() => focus(-1)}>
          {r.ui_zakryt_}
        </button>
      </div>
      <div className="reading">
        <b>{f.path}</b>
        <strong>{reading(source[index])}</strong>
      </div>
      {f.uncertain && alert(r.ui_ukazhite_chto_izmeryaet_datchik_znachenie_ne_opred)}
      {f.uncertain && (
        <div className="actions">
          {(sample === Sample.Pump
            ? [r.ui_temperatura_korpusa, r.ui_temperatura_masla]
            : [r.ui_temperatura_rozetki, r.ui_temperatura_kamery]
          ).map((label) => (
            <button
              key={label}
              onClick={() => edit(index, { label, uncertain: false, store: true, display: true })}
            >
              {label}
            </button>
          ))}
        </div>
      )}
      <label>
        {r.ui_nazvanie}
        <input
          value={f.label}
          maxLength={maxName}
          onChange={(e) => edit(index, { label: e.target.value, uncertain: false })}
        />
      </label>
      <label>
        {r.ui_klyuch_pokazatelya}
        <input
          value={f.key}
          maxLength={maxKey}
          onChange={(e) => edit(index, { key: e.target.value })}
        />
      </label>
      <div className="pair">
        <label>
          {r.ui_tip}
          <select
            value={kinds.indexOf(f.type)}
            onChange={(e) => edit(index, { type: kinds[+e.target.value] })}
          >
            {kindNames.map((n, i) => (
              <option key={n} value={i}>
                {n}
              </option>
            ))}
          </select>
        </label>
        <label>
          {r.ui_edinitsa}
          <input
            value={f.unit}
            disabled={f.type !== Kind.NUMBER}
            maxLength={maxUnit}
            onChange={(e) => edit(index, { unit: e.target.value })}
          />
        </label>
      </div>
      <small>{r.ui_edinitsa_podpisyvaet_znachenie_pereschyot_nastraiv}</small>
      <label className="tick">
        <input
          type="checkbox"
          checked={f.store}
          onChange={(e) => edit(index, { store: e.target.checked, display: e.target.checked })}
        />
        {r.ui_sohranyat_v_istorii}
      </label>
      <label className="tick">
        <input
          type="checkbox"
          disabled={!f.store}
          checked={f.display}
          onChange={(e) => edit(index, { display: e.target.checked })}
        />
        {r.ui_pokazyvat_po_umolchaniyu}
      </label>
      {errors[index] && alert(errors[index])}
      <div className="actions">
        <button onClick={() => edit(index, source[index])}>{r.ui_sbrosit_}</button>
        {action(r.ui_gotovo, () => focus(-1), !!errors[index])}
      </div>
    </section>
  );
  const line = (i: number) => {
    const item = rows[i];
    return (
      <div key={i} className={"mx-row" + (index === i ? " current" : "")}>
        <input
          aria-label={r.ui_sohranyat_ + item.path}
          type="checkbox"
          checked={item.store}
          onChange={(e) => edit(i, { store: e.target.checked, display: e.target.checked })}
        />
        <button className="mx-name" onClick={() => focus(i)}>
          <b>{item.label}</b>
          <small>
            {item.path}
            {item.key !== item.path ? " → " + item.key : ""}
          </small>
          {errors[i] && <small className="mx-red">{errors[i]}</small>}
        </button>
        <div>
          <strong>{reading(item)}</strong>
          <small>{kindNames[kinds.indexOf(item.type)]}</small>
        </div>
        <input
          aria-label={r.ui_pokazyvat__ + item.path}
          type="checkbox"
          disabled={!item.store}
          checked={item.display}
          onChange={(e) => edit(i, { display: e.target.checked })}
        />
        <button className="link" aria-label={r.ui_nastroit_ + item.path} onClick={() => focus(i)}>
          {item.uncertain ? <TriangleAlert color="#a35000" /> : <SlidersHorizontal />}
        </button>
      </div>
    );
  };
  const grid = (list: number[]) => (
    <div className="mx-list">
      <div className="mx-row mx-head">
        <span>{r.keep}</span>
        <span>{r.ui_pokazatel_put_}</span>
        <span>{r.ui_znachenie}</span>
        <span>{r.show}</span>
      </div>
      {list.map(line)}
      {!list.length && <p>{r.ui_net_podhodyaschih_poley}</p>}
    </div>
  );
  const tools = (
    <div className="mx-tools">
      <label>
        <Search />
        <input
          aria-label={r.ui_poisk_poley}
          placeholder={r.ui_nazvanie_klyuch_edinitsa}
          value={query}
          onChange={(e) => search(e.target.value)}
        />
      </label>
      <select aria-label={r.ui_fil_tr} value={filter} onChange={(e) => filterBy(+e.target.value)}>
        {filters.map((n, i) => (
          <option value={i} key={n}>
            {n}
          </option>
        ))}
      </select>
      <button onClick={() => changeSet(true)}>
        {r.ui_vybrat_} {filtered.length}
      </button>
      <button onClick={() => changeSet(false)}>{r.ui_snyat_}</button>
    </div>
  );
  const group = (title: string, list: number[]) =>
    list.length ? (
      <details open key={title}>
        <summary>
          {title} · {list.length}
        </summary>
        {grid(list)}
      </details>
    ) : null;
  const fields = (
    <div className="mx-cols">
      <section>
        {guide && !all ? (
          <>
            <div className="line">
              <h2>{r.ui_predlozhennyy_nabor}</h2>
              <button onClick={() => expand(true)}>
                <ListFilter />
                {r.ui_vse_polya_} {rows.length}
              </button>
            </div>
            {group(
              r.ui_utochnit_ili_propustit_,
              filtered.filter((i) => rows[i].uncertain),
            )}
            {group(
              r.ui_vklyucheny_v_istoriyu,
              filtered.filter((i) => !rows[i].uncertain && rows[i].store),
            )}
            {filtered.some((i) => !rows[i].uncertain && !rows[i].store) && (
              <button onClick={() => expand(true)}>{r.ui_proverit_isklyuchyonnye_polya}</button>
            )}
          </>
        ) : table || all ? (
          <>
            <div className="line">
              <h2>
                {r.ui_vse_polya_} {rows.length}
              </h2>
              <button
                onClick={() => {
                  patch({ rows: source, ...(quick ? { base: noBase } : {}) });
                  clear();
                }}
              >
                {r.ui_vernut_rekomendatsii}
              </button>
            </div>
            {tools}
            {grid(filtered)}
          </>
        ) : (
          <>
            <h2>
              <BookOpen />
              {r.ui_sopostavlenie_po_puti_polya}
            </h2>
            <label>
              {r.ui_vzyat_za_osnovu}
              <select value={s.base} onChange={(e) => switchTemplate(+e.target.value)}>
                {templates.map((t, i) => (
                  <option key={i} value={i}>
                    {t.name}
                  </option>
                ))}
              </select>
            </label>
            <small>{r.ui_smena_osnovy_zamenit_tekuschiy_vybor_sohranim_otde}</small>
            {missing.length > 0 &&
              alert(
                r.ui_net_v_soobschenii_ +
                  missing.map((x) => x.path).join(", ") +
                  r.ui__v_kopiyu_ne_voydut_,
              )}
            {group(
              r.ui_est_v_shablone_i_soobschenii,
              filtered.filter((i) => inBase(rows[i])),
            )}
            {group(
              r.ui_dopolnitel_nye_polya,
              filtered.filter((i) => !inBase(rows[i])),
            )}
          </>
        )}
      </section>
      <aside>
        {!quick && same && (
          <section>
            <p>{r.same}</p>
            {action(r.use, () => {
              patch({ reused: true, name: base.name });
              go(Step.Saved);
            })}
          </section>
        )}
        {inspector || (
          <section>
            <h2>
              <Eye />
              {r.ui_v_kartochke_ustroystva}
            </h2>
            {visible.length ? (
              <div className="mx-preview">
                {visible.map((item) => (
                  <div key={item.path}>
                    <span>{item.label}</span>
                    <b>{reading(item)}</b>
                  </div>
                ))}
              </div>
            ) : (
              <p>{r.ui_net_vidimyh_pokazateley}</p>
            )}
            <small>{r.ui_sleva_otmet_te_polya_dlya_istorii_sprava_vyberite_}</small>
            <small>{r.ui_isklyuchyonnye_znacheniya_ne_popadut_v_istoriyu_po}</small>
            {error && (
              <button
                onClick={() => {
                  const n = errors.findIndex(Boolean);
                  if (n >= 0) focus(n);
                  else {
                    clear();
                    expand(true);
                  }
                }}
              >
                {r.ui_proverit_vybor}
              </button>
            )}
          </section>
        )}
      </aside>
    </div>
  );
  const review = (
    <div className="mx-cols">
      <section>
        <h2>
          <Save />
          {r.ui_novyy_shablon}
        </h2>
        <label>
          {r.ui_nazvanie_shablona}
          <input
            value={s.name}
            maxLength={maxName}
            onChange={(e) => patch({ name: e.target.value })}
          />
        </label>
        {nameError && alert(nameError)}
        {v === Variant.Match && (
          <p>
            {r.ui_osnova_} {base.name}
            {r.ui__sohranyaem_novuyu_kopiyu_}
          </p>
        )}
        <div className="mx-preview">
          {chosen.map((item) => (
            <div key={item.path}>
              <span>
                <b>{item.label}</b>
                <small>
                  {item.path} → {item.key} · {kindNames[kinds.indexOf(item.type)]}
                </small>
              </span>
              <span>{reading(item)}</span>
              <small>{item.display ? r.ui_v_obzore : r.ui_tol_ko_istoriya}</small>
            </div>
          ))}
        </div>
        <details>
          <summary>{r.ui_pravila_shablona_json}</summary>
          <pre>{JSON.stringify({ fields: chosen.map(asRule) }, null, 2)}</pre>
        </details>
      </section>
      <aside>
        <section>
          <h2>{r.ui_chto_izmenitsya}</h2>
          <p>{r.ui_shablon_poyavitsya_v_biblioteke_etoy_vkladki_nazna}</p>
          {rows.length > chosen.length && (
            <details>
              <summary>
                {r.ui_isklyucheno_} {rows.length - chosen.length}
              </summary>
              <p>
                {rows
                  .filter((x) => !x.store)
                  .map((x) => x.path)
                  .join(", ")}
              </p>
            </details>
          )}
          <p>{r.ui_posle_naznacheniya_sohranyayutsya_tol_ko_vybrannye}</p>
          <small>{r.ui_drugie_ustroystva_i_obschie_pravila_ne_izmenyatsya}</small>
        </section>
      </aside>
    </div>
  );
  const denied = problem === Problem.Denied || problem === Problem.Conflict;
  const noProof = problem === Problem.Missing || problem === Problem.Wrong;
  const savedView = (
    <section className="mx-final">
      <h2>
        <CheckCircle2 />
        {s.reused ? r.ready : r.ui_shablon_sohranyon}
      </h2>
      <b>{s.name} · v1</b>
      <p>{r.ui_mozhno_zavershit_zdes_ili_naznachit_shablon_etomu_}</p>
      <label className="tick">
        <input
          type="checkbox"
          checked={s.assign}
          onChange={(e) => patch({ assign: e.target.checked })}
        />
        {r.ui_primenit_tol_ko_k} {p.name} · {p.source}
      </label>
      {denied &&
        alert(
          problem === Problem.Denied
            ? r.ui_nedostatochno_prav_na_istochnik_kopiya_sohranena_
            : r.ui_versiya_izmenilas_naznachenie_ostanovleno_sohranyo,
        )}
      {denied && (
        <button onClick={() => patch({ problem: Problem.None, assign: false })}>
          {r.ui_smodelirovat_povtornuyu_proverku}
        </button>
      )}
      {action(r.ui_naznachit_istochniku, () => go(Step.Applied), !s.assign || denied)}
    </section>
  );
  const applied = (
    <section className="mx-final">
      <h2>
        <Radio />
        {r.ui_ozhidaem_novoe_soobschenie}
      </h2>
      <p>
        {s.name} · {p.source} · v2
      </p>
      <p>{r.ui_proveryaem_sleduyuschuyu_peredachu_etogo_istochnik}</p>
      {noProof &&
        alert(
          problem === Problem.Wrong
            ? r.ui_prishlo_soobschenie_drugogo_istochnika_podtverzhde
            : r.ui_v_novom_pakete_net_vybrannyh_poley_soobschenie_pri,
        )}
      {noProof ? (
        <button onClick={() => patch({ problem: Problem.None })}>{r.ui_povtorit_bez_sboya}</button>
      ) : (
        action(r.ui_smodelirovat_sleduyuschiy_paket, () => {
          patch({ confirmedAt: new Date().toLocaleTimeString("ru") });
          go(Step.Confirmed);
        })
      )}
    </section>
  );
  const confirmed = (
    <section className="mx-final">
      <h2>
        <CheckCircle2 />
        {r.ui_zapis_pokazaniy_podtverzhdena}
      </h2>
      <p>
        {s.name} · {p.source} · v2 · {s.confirmedAt}
      </p>
      {summary}
      <div className="mx-preview">
        {chosen.map((x) => (
          <div key={x.path}>
            <span>
              {x.label}
              <small>{x.key}</small>
            </span>
            <b>{reading(x)}</b>
          </div>
        ))}
      </div>
      <small>{r.ui_uchebnaya_proverka_pravila_trevog_vychislyaemye_pe}</small>
      <div className="actions">
        <button
          onClick={() => {
            sessionStorage.removeItem(key);
            p.onExit();
          }}
        >
          {r.ui_k_nachalu}
        </button>
        {action(r.ui_dobavit_eschyo_istochnik, () => {
          sessionStorage.removeItem(key);
          p.onAdd();
        })}
      </div>
    </section>
  );
  const fingerprint = JSON.stringify(chosen.map(asRule));
  const [receipt, record] = useState(fingerprint);
  const current = receipt === fingerprint && same;
  const checking = quick && step === Step.Applied && current;
  useEffect(() => {
    if (!checking || noProof || denied) return;
    const timeout = window.setTimeout(
      () => patch({ step: Step.Confirmed, confirmedAt: new Date().toLocaleTimeString("ru") }),
      checkDelayMs,
    );
    return () => window.clearTimeout(timeout);
  }, [checking, noProof, denied, fingerprint]);
  const applyInline = (apply: boolean) => {
    if (error || (!same && nameError) || (apply && denied)) return;
    let baseIndex = s.base;
    if (!same) {
      const next = [...saved, { name: s.name.trim(), rules: chosen.map(asRule) }];
      sessionStorage.setItem(libraryKey, JSON.stringify(next));
      save(next);
      baseIndex = templates.length;
    }
    record(fingerprint);
    patch({
      step: apply ? Step.Applied : Step.Saved,
      base: baseIndex,
      confirmedAt: "",
      name: !same ? defaults[sample] + " · " + r.copy + " " + (saved.length + 2) : s.name,
    });
    focus(-1);
  };
  const doneInline = step === Step.Confirmed && current;
  const leave = (fn: () => void) => {
    sessionStorage.removeItem(key);
    fn();
  };
  const quickForm = (
    <>
      <div className="line">
        <h1>{r.ui_nastroyka_pokazateley}</h1>
        <button onClick={p.onBack}>
          <ArrowLeft />
          {r.ui_nazad}
        </button>
      </div>
      {context}
      {raw && sampleJson}
      <section className="mq-template">
        <div className="mq-options">
          <label>
            {r.from}
            <select value={s.base} onChange={(e) => switchTemplate(+e.target.value)}>
              <option value={noBase}>{r.noBase}</option>
              {templates.map((t, i) => (
                <option key={i} value={i}>
                  {t.name}
                </option>
              ))}
            </select>
          </label>
          {!same ? (
            <label>
              {s.base === noBase ? r.ui_nazvanie_shablona : r.newCopy}
              <input
                maxLength={maxName}
                value={s.name}
                onChange={(e) => patch({ name: e.target.value })}
              />
            </label>
          ) : (
            <span className="badge">
              <Check />
              {r.exact}
            </span>
          )}
          <div>
            <b>
              {r.sampleFields} · {source.length}
            </b>
            <small>
              {s.base === noBase
                ? r.noBase
                : [
                    r.matched + " " + (base.rules.length - missing.length),
                    r.notPresent + " " + missing.length,
                    r.newFields + " " + source.filter((x) => !inBase(x)).length,
                  ].join(" · ")}
            </small>
          </div>
        </div>
        {s.base !== noBase &&
          missing.length > 0 &&
          alert(r.noSample + " " + missing.map((x) => x.path).join(", "))}
        {!same && s.base !== noBase && (
          <small>
            {r.changed}{" "}
            <button className="link" onClick={() => switchTemplate(s.base)}>
              {r.undo}
            </button>
          </small>
        )}
        {!same && nameError && alert(nameError)}
      </section>
      {fields}
      <footer className="mq-footer">
        <div className="line">
          {summary}
          <small>
            {r.onlySource} <b>{p.source}</b>
          </small>
        </div>
        <div className="line">
          <div
            role="status"
            className={
              doneInline ? "mq-ok" : error || denied || (checking && noProof) ? "mx-red" : ""
            }
          >
            {error ||
              (!same && nameError) ||
              (doneInline
                ? r.applied + " · " + s.confirmedAt
                : denied
                  ? problem === Problem.Denied
                    ? r.noRights
                    : r.stale
                  : checking
                    ? noProof
                      ? problem === Problem.Wrong
                        ? r.other
                        : r.empty
                      : r.pending
                    : step === Step.Saved && current
                      ? r.savedOnly
                      : r.notRecorded + " " + r.automatic)}
          </div>
          <div className="actions">
            {doneInline ? (
              <>
                <button onClick={() => leave(p.onExit)}>{r.goList}</button>
                <button onClick={() => applyInline(true)}>{r.recheck}</button>
                {action(r.addNext, () => leave(p.onAdd))}
              </>
            ) : (
              <>
                {!same && (
                  <button disabled={!!error || !!nameError} onClick={() => applyInline(false)}>
                    {r.only}
                  </button>
                )}
                {denied || (checking && noProof) ? (
                  <button onClick={() => patch({ problem: Problem.None })}>{r.tryAgain}</button>
                ) : (
                  action(
                    same ? r.useNow : r.saveNow,
                    () => applyInline(true),
                    !!error || (!same && !!nameError) || checking,
                  )
                )}
              </>
            )}
          </div>
        </div>
      </footer>
    </>
  );
  const saveTemplate = () => {
    if (nameError || error) return;
    const libraryNext = [...saved, { name: s.name.trim(), rules: chosen.map(asRule) }];
    sessionStorage.setItem(libraryKey, JSON.stringify(libraryNext));
    save(libraryNext);
    go(Step.Saved);
  };
  return (
    <>
      <header>
        <strong>{r.ui_b_pokazateli}</strong>
        {variants.map((x, i) => (
          <button
            key={x}
            aria-pressed={x === v}
            onClick={() => {
              clear();
              set({
                ...prepare(x),
                stamp: s.stamp,
                step:
                  x === Variant.Quick
                    ? Step.Fields
                    : step === Step.Sample
                      ? Step.Sample
                      : Step.Fields,
              });
            }}
          >
            {variantNames[i]}
          </button>
        ))}
        <label>
          {r.ui_primer}
          <select
            value={sample}
            onChange={(e) =>
              location.assign("?view=b&scene=" + scenes[+e.target.value] + "&metrics=" + v)
            }
          >
            {samples.map((x, i) => (
              <option key={i} value={i}>
                {x}
              </option>
            ))}
          </select>
        </label>
        <label>
          {r.ui_uslovie}
          <select value={problem} onChange={(e) => patch({ problem: +e.target.value })}>
            {conditions.map((x, i) => (
              <option key={i} value={i}>
                {x}
              </option>
            ))}
          </select>
        </label>
        <button
          aria-label={r.ui_snachala}
          onClick={() => {
            clear();
            set(prepare(v));
          }}
        >
          <RotateCcw />
        </button>
      </header>
      <nav>
        <BrandLogo markOnly />
        <button title={r.ui_k_nachalu} onClick={p.onExit}>
          <Layers />
        </button>
      </nav>
      <main className="mx">
        <div className="context">
          <span>
            {p.workspace}　 {r.ui__ustroystva_podklyuchenie}
          </span>
          <span>{r.ui_maket_uchebnye_soobscheniya_bez_zapisi_na_server}</span>
        </div>
        <article className={quick ? "mq" : ""}>
          {quick ? (
            quickForm
          ) : (
            <>
              <div className="line">
                <h1>
                  {
                    [
                      r.ui_pervoe_soobschenie,
                      r.ui_nastroyka_pokazateley,
                      r.ui_proverka_shablona,
                      r.ui_naznachenie_shablona,
                      r.ui_proverka_zapisi,
                      r.ui_monitoring_nastroen,
                    ][step]
                  }
                </h1>
                <button onClick={() => hold(!pause)}>
                  {pause ? r.ui_prodolzhit_ : r.ui_otlozhit_}
                </button>
              </div>
              <div className="progress">
                {steps.map((name, i) => (
                  <span key={i} className={i < step ? "passed" : i === step ? "here" : ""}>
                    <em>{i < step ? <Check /> : i + 1}</em>
                    {name}
                  </span>
                ))}
              </div>
              {pause ? (
                <section>
                  <h2>{r.ui_nastroyka_otlozhena}</h2>
                  <p>{r.ui_chernovik_hranitsya_v_etoy_vkladke_smena_varianta_}</p>
                  {action(r.ui_vernut_sya_k_nastroyke, () => hold(false))}
                </section>
              ) : (
                <>
                  {context}
                  {raw && sampleJson}
                  {[sampleView, fields, review, savedView, applied, confirmed][step]}
                  {step <= Step.Review ? (
                    <footer>
                      <button
                        onClick={() =>
                          step === Step.Sample
                            ? p.onBack()
                            : go(step === Step.Fields ? Step.Sample : Step.Fields)
                        }
                      >
                        <ArrowLeft />
                        {r.ui_nazad}
                      </button>
                      {step === Step.Sample ? (
                        <small>{r.ui_pri_smene_varianta_ili_primera_vybor_poley_sbrasyv}</small>
                      ) : (
                        <>
                          {summary}
                          <div className="push" />
                          {error && <b className="mx-red">{error}</b>}
                          {step === Step.Fields
                            ? action(r.ui_k_shablonu, () => go(Step.Review), !!error)
                            : action(r.ui_sohranit_shablon, saveTemplate, !!error || !!nameError)}
                        </>
                      )}
                    </footer>
                  ) : (
                    step !== Step.Confirmed && (
                      <button onClick={p.onExit}>{r.ui_zavershit_primer}</button>
                    )
                  )}
                </>
              )}
            </>
          )}
        </article>
      </main>
    </>
  );
}
