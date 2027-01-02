import { MetricReview } from "./metric-review";
import ru from "./onboarding-review.ru.json";
import React, { useState, useEffect } from "react";
import { createRoot } from "react-dom/client";
import {
  Layers,
  ChevronRight,
  Check,
  PlugZap,
  Plus,
  FileSpreadsheet,
  Sparkles,
  Activity,
  MapPin,
  ArrowLeft,
  Radio,
  Boxes,
  Settings2,
  RotateCcw,
  ClipboardList,
  Play,
  Network,
  TriangleAlert,
  CheckCircle2,
  ArrowRight,
  Trash2,
} from "lucide-react";
import { languageReady } from "./src/i18n";
import { BrandLogo } from "./src/components/BrandLogo";
import "./onboarding-review.css";

enum View {
  A = "a",
  B = "b",
  C = "c",
}
enum Stage {
  Entry,
  Goal,
  Basic,
  Place,
  Source,
  Settings,
  Review,
  Result,
  Check,
  Wait,
  Done,
  Error,
  File,
  Rows,
  Discover,
  Assistant,
  Desk,
  Group,
  Cancelled,
  Metrics,
}
enum Mode {
  Later,
  Rest,
  Mqtt,
  Modbus,
  Poll,
  Opc,
  Hsl,
  Demo,
}
enum Fault {
  Normal,
  Denied,
  Limit,
  Lost,
  Reject,
  Launch,
  Other,
  Offline,
  Partial,
  NoAI,
  Unknown,
  Place,
}
enum Scene {
  Blank,
  Fridge,
  Extra,
  Pump,
  Poll,
  Opc,
  Tram,
  Demo,
  Csv,
  Shared,
  Agent,
}
enum Goal {
  New,
  Existing,
  Demo,
  Register,
  Csv,
  Shared,
  Agent,
}
const views = Object.values(View);
enum Broker {
  Main,
  Reserve,
}
enum RegisterType {
  Unsigned,
  Signed,
}
enum Trip {
  Central,
  Reverse,
}
const brokers = [ru.ui_osnovnoy_tls, ru.ui_rezervnyy_tls];
const registerTypes = ["UINT16", "INT16"];
const trips = [ru.ui_belgrad_tsentr, ru.ui_belgrad_obratnyy_put_];
const maxIntervalSeconds = 86400;
const modes = [
  ru.ui_pozzhe,
  ru.ui_rest_api,
  ru.ui_mqtt,
  ru.ui_modbus_tcp,
  ru.ui_http_opros,
  ru.ui_opc_ua,
  ru.ui_hsl_transport,
  ru.ui_simulyator,
];
const hints = [
  ru.ui_tol_ko_kartochka,
  ru.ui_otpravka_po_http,
  ru.ui_publikatsiya_v_topik,
  ru.ui_chtenie_registrov,
  ru.ui_poluchenie_json,
  ru.ui_podpiska_na_uzly,
  ru.ui_vneshniy_nomer,
  ru.ui_uchebnye_dannye,
];
const scenes = [
  ru.ui_s_chistogo_lista,
  ru.ui_holodil_nik_rozetka,
  ru.ui_dobavit_mqtt_k_holodil_niku,
  ru.ui_nasos_modbus_tcp,
  ru.ui_server_http,
  ru.ui_stanok_opc_ua,
  ru.ui_tramvay_hsl,
  ru.ui_demo_gps,
  ru.ui_park_iz_csv,
  ru.ui_obschiy_shlyuz,
  ru.ui_s_pomosch_yu_agenta,
];
const faults = [
  ru.ui_bez_sboev,
  ru.ui_net_prava_na_istochniki,
  ru.ui_ostalos_0_mest,
  ru.ui_otvet_poteryan,
  ru.ui_istochnik_otklonyon,
  ru.ui_sboy_zapuska_demo,
  ru.ui_dannye_drugogo_istochnika,
  ru.ui_proverka_nedostupna,
  ru.ui_chast_gruppy_otklonena,
  ru.ui_ii_nedostupen,
  ru.ui_limit_neizvesten,
  ru.ui_sboy_posle_sozdaniya_mesta,
];
const goals = [
  ru.ui_podklyuchit_svoyo,
  ru.ui_k_suschestvuyuschemu,
  ru.ui_poprobovat_demo,
  ru.ui_tol_ko_zaregistrirovat_,
  ru.ui_zagruzit_csv,
  ru.ui_iz_integratsii,
  ru.ui_s_pomosch_yu_agenta,
];
const details = [
  ru.ui_sozdat_kartochku_i_nastroit_peredachu,
  ru.ui_dobavit_istochnik_bez_vtoroy_kartochki,
  ru.ui_nastroit_simulyator_bez_oborudovaniya,
  ru.ui_podklyuchit_dannye_pozdnee,
  ru.ui_proverit_spisok_oborudovaniya,
  ru.ui_vybrat_ob_ekty_obschego_shlyuza,
  ru.ui_zapolnit_chernovik_po_opisaniyu,
];
const icons = [PlugZap, Layers, Play, ClipboardList, FileSpreadsheet, Network, Sparkles];
const types = [
  ru.ui_holodil_nik,
  ru.ui_nasos,
  ru.ui_transport,
  ru.ui_server_nas,
  ru.ui_drugoe,
  ru.ui_konditsioner,
  ru.ui_boyler,
  ru.ui_nagrevatel_,
  ru.ui_stiral_naya_mashina,
  ru.ui_3d_printer,
  ru.ui_bytovaya_tehnika,
];
const codes = [
  "FRIDGE",
  "PUMP",
  "VEHICLE",
  "SERVER_NAS",
  "CUSTOM",
  "AIR_CONDITIONER",
  "BOILER",
  "HEATER",
  "WASHING_MACHINE",
  "THREE_D_PRINTER",
  "GENERIC_APPLIANCE",
];
const places = [ru.ui_ukazhu_pozzhe, ru.ui_kafe_sever, ru.ui_tseh_2, ru.ui_depo, ru.ui_servernaya];
const modesByScene = [
  Mode.Rest,
  Mode.Rest,
  Mode.Mqtt,
  Mode.Modbus,
  Mode.Poll,
  Mode.Opc,
  Mode.Hsl,
  Mode.Demo,
];
const modeKeys = ["", "api", "mqtt", "modbus", "http", "opc", "hsl", "demo"];
enum Profile {
  Fridge = "FRIDGE",
  Pump = "PUMP",
  Vehicle = "VEHICLE_GPS",
  Generic = "GENERIC_APPLIANCE",
  AC = "AIR_CONDITIONER",
  Boiler = "BOILER",
  Heater = "HEATER",
}
const demoProfiles = [
  Profile.Fridge,
  Profile.Pump,
  Profile.Vehicle,
  Profile.Generic,
  Profile.Generic,
  Profile.AC,
  Profile.Boiler,
  Profile.Heater,
  Profile.Generic,
  Profile.Generic,
  Profile.Generic,
];
const readings = [
  "",
  "150 W",
  "4.2 °C",
  "2.8 bar",
  "37 %",
  "1460 rpm",
  "60.17° N · 24.94° E",
  "60.17° N · 24.94° E",
];
const metrics = [
  "",
  "activePowerW",
  "temperatureC",
  "pressureBar",
  "cpuLoad",
  "speedRpm",
  "latitude / longitude",
  "latitude / longitude",
];
const workspace = ru.ui_sever_ekspluatatsiya;
const available = 6,
  maxLength = 255,
  sourceLimit = 128,
  minPort = 1,
  maxPort = 65535,
  maxUnit = 255,
  maxAddress = 65535,
  maxBytes = 100000,
  maxRows = 100;
const inventory = [
  ru.ui_holodil_nik_07,
  ru.ui_nasos_12,
  ru.ui_tramvay_0040_00412,
  ru.ui_server_03,
  ru.ui_stanok_04,
];
const names = [
  "",
  ru.ui_holodil_nik_08,
  inventory[0],
  ru.ui_nasos_14,
  ru.ui_server_05,
  ru.ui_stanok_06,
  ru.ui_tramvay_0040_00643,
  ru.ui_uchebnyy_tramvay,
];
const typeIds = [-1, 0, 0, 1, 3, 4, 2, 2];
const placeIds = [0, 1, 1, 2, 4, 2, 3, 3];
const header = "name,type,locationId,manufacturer,model";
const sample = header + ru.ui__vitrina_levaya_fridge_nasos_14_pump_404_nasos_14_;
enum Integration {
  Plant,
  Home,
  Fleet,
}
const integrations = [ru.ui_opc_ua_promyshlennyy_server, ru.ui_home_assistant_dom, ru.ui_hsl_park];
const groups = [
  [ru.ui_nasos_21, ru.ui_nasos_22, ru.ui_nasos_23],
  [ru.ui_holodil_nik_01, ru.ui_boyler_01, ru.ui_konditsioner_01],
  [ru.ui_tramvay_0040_00643, ru.ui_tramvay_0040_00644, ru.ui_tramvay_0040_00645],
];
const addresses = ["opc.tcp://plant.example:4840", "https://home.example", "HSL HFP"];
const profiles = [ru.ui_tseh_2_opc_ua, ru.ui_dom_home_assistant, ru.ui_hel_sinki_hsl];
const groupTypes = [
  [1, 1, 1],
  [0, 6, 5],
  [2, 2, 2],
];
const groupFields = ["pressureBar", "activePowerW", "latitude / longitude"];
const groupValues = ["2.8 bar", "150 W", "60.17° N · 24.94° E"];
const groupModes = [Mode.Opc, Mode.Rest, Mode.Hsl];
const stages = [
  ru.ui_vhod,
  ru.ui_tsel_,
  ru.ui_ustroystvo,
  ru.ui_lokatsiya,
  ru.ui_peredacha,
  ru.ui_parametry,
  ru.ui_proverka,
  ru.ui_rezul_tat,
  ru.ui_podklyuchenie,
  ru.ui_pokazaniya,
  ru.ui_gotovo,
  ru.ui_vosstanovlenie,
  ru.ui_fayl,
  ru.ui_stroki,
  ru.ui_integratsiya,
  ru.ui_pomoschnik,
  ru.ui_nastroyka,
  ru.ui_gruppa,
  ru.ui_chernovik,
  ru.preview,
];
const route = new URLSearchParams(location.search);
const indexOfParam = (key: string, list: string[]) =>
  Math.max(0, list.indexOf(route.get(key) ?? ""));
const sceneKeys = [
  "blank",
  "fridge",
  "extra",
  "pump",
  "http",
  "opc",
  "tram",
  "demo",
  "csv",
  "shared",
  "agent",
];
const direct = route.has("open");
const initialScene: Scene = indexOfParam("scene", sceneKeys);
const initialView = views.find((v) => v === route.get("view")) ?? View.B;
function start(scene: Scene, view: View) {
  const mode = modesByScene[scene] ?? Mode.Rest;
  const goal =
    scene === Scene.Extra
      ? Goal.Existing
      : scene === Scene.Demo
        ? Goal.Demo
        : scene === Scene.Csv
          ? Goal.Csv
          : scene === Scene.Shared
            ? Goal.Shared
            : scene === Scene.Agent
              ? Goal.Agent
              : Goal.New;
  return {
    view,
    scene,
    goal,
    mode,
    fault: Fault.Normal,
    stage: Stage.Entry,
    history: [] as Stage[],
    name: names[scene] ?? "",
    type: typeIds[scene] ?? -1,
    place: placeIds[scene] ?? 0,
    newPlace: "",
    parent: 0,
    room: "",
    manufacturer: "",
    model: "",
    id: "",
    customId: false,
    metric: metrics[mode],
    value: readings[mode],
    host: "plc-1.example",
    port: "502",
    unit: "1",
    address: "0",
    scale: "0.1",
    interval: "5",
    url: "https://meter.example/status",
    path: "$.cpu",
    node: "ns=2;s=Speed",
    endpoint: "opc.tcp://plant.example:4840",
    vehicle: "0040-00643",
    auto: false,
    consent: false,
    registered: false,
    savedPlace: false,
    source: false,
    configured: false,
    started: false,
    issued: false,
    existing: 0,
    paused: false,
    raw: sample,
    rows: [] as string[][],
    picked: [true, true, false],
    completed: [] as number[],
    prompt: ru.ui_podklyuchi_nasos_14_v_tsehe_cherez_modbus,
    integration: Integration.Plant,
    aliases: groups[Integration.Plant],
    metadata: "",
    gateway: profiles[0],
    profileConfirmed: false,
    region: Trip.Central,
    mapType: RegisterType.Unsigned,
    broker: Broker.Main,
    fileError: "",
    proof: "",
    spent: 0,
    used: [] as string[],
    lines: [] as number[],
    confirmCancel: false,
  };
}
type State = ReturnType<typeof start>;
const storageKey = "vc-review-add-v3";
function opened(view: View, scene: Scene) {
  const draft = start(scene, view);
  if (!direct) return draft;
  draft.stage =
    view === View.B
      ? Stage.Goal
      : scene === Scene.Csv
        ? Stage.File
        : scene === Scene.Shared
          ? Stage.Discover
          : scene === Scene.Agent
            ? Stage.Assistant
            : view === View.A
              ? Stage.Basic
              : Stage.Desk;
  draft.history = [Stage.Entry];
  return draft;
}
function restore() {
  if (initialView === View.B && route.has("metrics"))
    return {
      ...start(initialScene, initialView),
      stage: Stage.Metrics,
      registered: true,
      source: true,
      issued: true,
    };
  if (direct) return opened(initialView, initialScene);
  try {
    const saved = JSON.parse(sessionStorage.getItem(storageKey) ?? "null");
    if (saved?.view === initialView && saved?.scene === initialScene) return saved as State;
  } catch {}
  return start(initialScene, initialView);
}
function parseCsv(raw: string) {
  const rows: string[][] = [];
  let field = "",
    row: string[] = [],
    quoted = false,
    closed = false;
  for (let i = 0; i <= raw.length; i++) {
    const c = raw[i] ?? "\n";
    if (quoted) {
      if (c === '"') {
        if (raw[i + 1] === '"') {
          field += c;
          i++;
        } else {
          quoted = false;
          closed = true;
        }
      } else field += c;
      continue;
    }
    if (c === "," || c === "\n" || c === "\r") {
      row.push(field.trim());
      field = "";
      closed = false;
      if (c !== ",") {
        if (row.some(Boolean)) rows.push(row);
        row = [];
        if (c === "\r" && raw[i + 1] === "\n") i++;
      }
    } else if (c === '"' && !field && !closed) quoted = true;
    else if (closed || c === '"') return [];
    else field += c;
  }
  return quoted ||
    rows.shift()?.join(",") !== header ||
    rows.some((r) => r.length !== header.split(",").length)
    ? []
    : rows;
}
function Field({
  label,
  value,
  on,
  hint = "",
  placeholder = "",
  locked = false,
}: {
  label: string;
  value: string;
  on: (s: string) => void;
  hint?: string;
  placeholder?: string;
  locked?: boolean;
}) {
  return (
    <label>
      {label}
      <input
        disabled={locked}
        value={value}
        placeholder={placeholder}
        onChange={(e) => on(e.target.value)}
      />
      {hint && <small>{hint}</small>}
    </label>
  );
}
function Select({
  label,
  options,
  value,
  on,
  disabled = false,
}: {
  label: string;
  options: string[];
  value: number;
  on: (n: number) => void;
  disabled?: boolean;
}) {
  return (
    <label>
      {label}
      <select disabled={disabled} value={value} onChange={(e) => on(+e.target.value)}>
        {options.map((n, i) => (
          <option value={i} key={i}>
            {n}
          </option>
        ))}
      </select>
    </label>
  );
}
function App() {
  const [s, set] = useState(restore);
  const { view, scene, goal, mode, stage, fault, type, place } = s;
  const patch = (p: Partial<State>) => set((prev) => ({ ...prev, ...p }));
  const go = (stage: Stage, p: Partial<State> = {}) =>
    patch({ stage, history: [...s.history, s.stage], confirmCancel: false, ...p });
  const back = () =>
    patch({
      stage: s.history[s.history.length - 1] ?? Stage.Entry,
      history: s.history.slice(0, -1),
    });
  const reset = (v = view, c = scene) => set(start(c, v));
  useEffect(() => {
    sessionStorage.setItem(storageKey, JSON.stringify(s));
    window.history.replaceState(null, "", "?view=" + view + "&scene=" + sceneKeys[scene]);
  }, [s]);
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [stage]);
  const demo = mode === Mode.Demo,
    existing = goal === Goal.Existing,
    later = mode === Mode.Later,
    csv = goal === Goal.Csv,
    shared = goal === Goal.Shared,
    batch = csv || shared,
    desk = view === View.C;
  const nodes = s.aliases;
  const selectedNames = nodes
    .filter((_, i) => s.picked[i])
    .map((name) => name.trim().toLowerCase());
  const invalidGroup =
    selectedNames.some((name) => !name || name.length > maxLength) ||
    new Set(selectedNames).size !== selectedNames.length;
  const registered = existing || s.registered;
  const count = csv ? s.rows.length : shared ? s.picked.filter(Boolean).length : registered ? 0 : 1;
  const limit = fault === Fault.Limit ? 0 : Math.max(0, available - s.spent);
  const loc = place === places.length ? s.newPlace : places[place];
  const autoId =
    modeKeys[mode] +
    "-" +
    (codes[type]?.toLowerCase() ?? "device") +
    "-" +
    (s.name.match(/\d+/g)?.join("-") ?? "01");
  const id = s.customId ? s.id : s.id || autoId;
  const profile = demoProfiles[type] ?? Profile.Generic,
    gps = profile === Profile.Vehicle;
  const signal = demo && !gps ? (type === 0 ? "temperatureC" : "activePowerW") : s.metric;
  const result =
    demo && gps
      ? s.region === Trip.Central
        ? "44.81° N · 20.46° E"
        : "44.80° N · 20.47° E"
      : demo && !gps
        ? type === 0
          ? "4.2 °C"
          : "150 W"
        : s.value;
  const topic = "voltcanary/sources/" + id + "/telemetry";
  const registration =
    view === View.A && !registered && !batch && stage !== Stage.Source && stage !== Stage.Settings;
  const deferred = registration || later;
  const placesList = [...places, ru.ui__novaya_lokatsiya];
  const problems = s.rows.map((r, i) =>
    !r[0].trim() || r[0].length > maxLength
      ? ru.ui_prover_te_nazvanie
      : !codes.includes(r[1])
        ? ru.ui_neizvestnyy_tip
        : r[2] && !/^00000000-0000-0000-0000-00000000000[1-4]$/.test(r[2])
          ? ru.ui_lokatsiya_ne_naydena
          : s.rows.some((p, j) => j < i && p[0].toLowerCase() === r[0].toLowerCase())
            ? ru.ui_povtor_nazvaniya
            : r.slice(3).some((v) => v.length > maxLength)
              ? ru.ui_slishkom_dlinnoe_pole
              : "",
  );
  const integer = (x: string, min: number, max: number) =>
    /^\d+$/.test(x) && +x >= min && +x <= max;
  const validMetadata = () => {
    if (!s.metadata.trim() || existing) return true;
    try {
      const obj = JSON.parse(s.metadata);
      return !!obj && typeof obj === "object" && !Array.isArray(obj);
    } catch {
      return false;
    }
  };
  const basicError = !validMetadata()
    ? ru.badMetadata
    : !s.name.trim() || s.name.length > maxLength
      ? ru.ui_ukazhite_nazvanie_do_255_simvolov
      : type < 0
        ? ru.ui_vyberite_tip_ustroystva
        : [s.manufacturer, s.model].some((x) => x.length > maxLength)
          ? ru.ui_sokratite_proizvoditelya_ili_model_do_255_simvolov
          : "";
  const placeError =
    place === places.length && (!loc.trim() || loc.length > maxLength)
      ? ru.ui_ukazhite_nazvanie_novoy_lokatsii
      : "";
  const configError = later
    ? ""
    : !new RegExp("^[a-zA-Z0-9._:-]{1," + sourceLimit + "}$").test(id)
      ? ru.ui_id_dolzhen_soderzhat_do_128_latinskih_bukv_tsifr_i
      : s.used.includes(id) || (existing && s.existing === 0 && id === "plug-07")
        ? ru.ui_takoy_id_uzhe_zaregistrirovan
        : !demo && mode !== Mode.Hsl && !s.metric.trim()
          ? ru.ui_ukazhite_pole_pokazaniya
          : mode === Mode.Modbus &&
              (!s.host.trim() ||
                !integer(s.port, minPort, maxPort) ||
                !integer(s.unit, 0, maxUnit) ||
                !integer(s.address, 0, maxAddress) ||
                !Number(s.scale))
            ? ru.ui_prover_te_adres_port_uzel_registr_i_masshtab
            : (mode === Mode.Poll || mode === Mode.Modbus) &&
                !integer(s.interval, 1, maxIntervalSeconds)
              ? ru.ui_ukazhite_interval_ot_1_do_86_400_sekund
              : mode === Mode.Poll && (!/^https?:\/\/[^\s/]+/.test(s.url) || !s.path)
                ? ru.ui_prover_te_url_i_put_k_polyu
                : mode === Mode.Opc && (!s.endpoint.startsWith("opc.tcp://") || !s.node)
                  ? ru.ui_prover_te_adres_servera_i_uzel
                  : mode === Mode.Hsl && (type !== 2 || !/^\d{4}-\d{5}$/.test(s.vehicle))
                    ? ru.ui_hsl_trebuet_transport_i_nomer_vida_0040_00412
                    : demo && profile === Profile.Generic && type !== 10 && !s.profileConfirmed
                      ? ru.ui_podtverdite_universal_nyy_profil_
                      : "";
  const error = batch
    ? csv && problems.some(Boolean)
      ? ru.ui_isprav_te_otmechennye_stroki
      : !count
        ? ru.ui_vyberite_hotya_by_odnu_stroku
        : ""
    : basicError || placeError || (!registration && configError);
  const block =
    error ||
    (count > limit
      ? ru.ui_nedostatochno_mest_dlya_registratsii
      : count && fault === Fault.Unknown
        ? ru.ui_ne_udalos_proverit_limit
        : fault === Fault.Denied && (shared || (!batch && !deferred))
          ? ru.ui_net_prava_na_upravlenie_istochnikami
          : "");
  const field = (
    key: { [K in keyof State]: State[K] extends string ? K : never }[keyof State],
    label: string,
    hint = "",
    placeholder = "",
  ) => (
    <Field
      label={label}
      value={s[key]}
      on={(v) => patch({ [key]: v })}
      hint={hint}
      placeholder={placeholder}
    />
  );
  const next = (label: string, action: () => void, disabled = false) => (
    <button className="primary" disabled={disabled} onClick={action}>
      {label}
      <ArrowRight size={17} />
    </button>
  );
  const notice = (msg: string, warn = false) =>
    msg ? (
      <div className={warn ? "warning" : "note"}>
        {warn ? <TriangleAlert /> : <Activity />}
        <span>{msg}</span>
      </div>
    ) : null;
  const tick = (label: string, value: boolean, on: (v: boolean) => void) => (
    <label className="tick">
      <input type="checkbox" checked={value} onChange={(e) => on(e.target.checked)} />
      {label}
    </label>
  );
  const setMode = (m: Mode) => ({
    mode: m,
    metric: metrics[m],
    value: readings[m],
    consent: false,
    auto: false,
    profileConfirmed: false,
  });
  const begin = (g: Goal) => {
    let p: Partial<State> = { goal: g };
    if (g === Goal.Csv) return go(Stage.File, p);
    if (g === Goal.Shared) return go(Stage.Discover, p);
    if (g === Goal.Agent) return go(Stage.Assistant, p);
    if (existing && g !== Goal.Existing) p = { ...p, name: "", type: -1, place: 0 };
    if (g === Goal.Existing)
      p = { ...p, name: inventory[0], type: 0, place: 1, existing: 0, ...setMode(Mode.Mqtt) };
    else if (g === Goal.Register) p = { ...p, ...setMode(Mode.Later) };
    else if (g === Goal.Demo) p = { ...p, ...setMode(Mode.Demo) };
    else if (demo || later) p = { ...p, ...setMode(Mode.Rest) };
    go(desk ? Stage.Desk : Stage.Basic, p);
  };

  const choices = (all: boolean) => (
    <div className="choices">
      {goals.map((name, i) => {
        const Icon = icons[i];
        if (!all && i === Goal.Register) return null;
        return (
          <button key={name} className={goal === i ? "selected" : ""} onClick={() => begin(i)}>
            <Icon />
            <span>
              <b>{name}</b>
              <small>{details[i]}</small>
            </span>
            <ChevronRight />
          </button>
        );
      })}
    </div>
  );
  const basic = (
    <section>
      <h2>
        <Boxes />
        {existing ? ru.ui_vyberite_ustroystvo : ru.ui_ob_ustroystve}
      </h2>
      {existing ? (
        <>
          <Select
            label={ru.ui_kartochka_v_etom_prostranstve}
            value={s.existing}
            options={inventory}
            on={(i) =>
              patch({ existing: i, name: inventory[i], type: i, place: [1, 2, 3, 4, 2][i] })
            }
          />
          {notice(
            s.existing === 0
              ? ru.ui_rozetka_plug_07_uzhe_peredayot_moschnost_150_vt_no
              : ru.ui_dobavitsya_tol_ko_istochnik_istoriya_ustroystva_so,
          )}
        </>
      ) : (
        <>
          <div className="pair">
            {field(
              "name",
              ru.ui_nazvanie,
              ru.ui_tak_ono_poyavitsya_v_spiske,
              ru.ui_naprimer_nasos_12,
            )}
            <Select
              label={ru.ui_tip_ustroystva}
              options={[ru.ui_vyberite_tip, ...types]}
              value={type + 1}
              on={(i) => patch({ type: i - 1, profileConfirmed: false })}
            />
          </div>
          <details open={!!(s.manufacturer || s.model || s.metadata)}>
            <summary>{ru.ui_proizvoditel_i_model_neobyazatel_no}</summary>
            <div className="pair">
              {field("manufacturer", ru.ui_proizvoditel_)}
              {field("model", ru.ui_model_)}
            </div>
            {field("metadata", ru.metadata, "", '{"serial":"SN-100"}')}
          </details>
        </>
      )}
    </section>
  );
  const placeForm = s.savedPlace ? (
    <section>
      <h2>{loc}</h2>
      <p>{ru.ui_uzhe_sohraneno}</p>
    </section>
  ) : (
    <section>
      <h2>
        <MapPin />
        {ru.ui_lokatsiya}
      </h2>
      <Select
        label={
          type === 2 ? ru.ui_baza_transporta_otdel_no_ot_gps : ru.ui_mesto_ustanovki_neobyazatel_no
        }
        value={place}
        options={placesList}
        on={(place) => patch({ place })}
      />
      {place === places.length && (
        <>
          <div className="pair">
            {field("newPlace", ru.ui_nazvanie_mesta)}
            <Select
              label={ru.ui_roditel_skaya_lokatsiya}
              value={s.parent}
              options={[ru.ui_verhniy_uroven_, ...places.slice(1)]}
              on={(parent) => patch({ parent })}
            />
          </div>
          {field("room", ru.ui_pomeschenie_ili_zona_neobyazatel_no)}
        </>
      )}
      {place === 0 && <p>{ru.ui_kartochka_budet_dostupna_v_gruppe_bez_lokatsii_}</p>}
    </section>
  );
  const source = (
    <section>
      <h2>
        <Radio />
        {ru.ui_kak_poluchat_dannye_}
      </h2>
      <div className="methods">
        {modes.map((m, i) => (
          <button
            key={m}
            disabled={i === Mode.Later && registered}
            className={i === mode ? "selected" : ""}
            onClick={() => patch(setMode(i))}
          >
            <b>{m}</b>
            <small>{hints[i]}</small>
          </button>
        ))}
      </div>
    </section>
  );
  const settings = !later && (
    <section>
      <h2>
        <Settings2 />
        {modes[mode]}
      </h2>
      <Field
        label={ru.ui_vneshniy_id_istochnika}
        value={s.customId ? s.id : id}
        on={(id) => patch({ id, customId: true })}
        hint={
          s.customId
            ? ru.ui_zadan_vruchnuyu_sohranyaetsya_pri_smene_sposoba
            : ru.ui_predlozhen_po_sposobu_tipu_i_nomeru_ustroystva
        }
      />
      {s.customId && (
        <button className="link" onClick={() => patch({ id: "", customId: false })}>
          {ru.ui_vernut_avtomaticheskiy_id}
        </button>
      )}
      {mode === Mode.Rest && notice(ru.ui_rozetka_ili_vash_sborschik_otpravlyaet_json_po_htt)}
      {mode === Mode.Mqtt && (
        <>
          <Select
            label={ru.ui_profil_brokera_uslovnye_dannye}
            options={brokers}
            value={s.broker}
            on={(broker) => patch({ broker })}
          />
          <code>{topic}</code>
          <p>{ru.ui_broker_i_razresheniya_na_publikatsiyu_nastraivaet_}</p>
        </>
      )}
      {mode === Mode.Modbus && (
        <>
          <div className="triple">
            {field("host", ru.ui_adres_kontrollera)}
            {field("port", ru.ui_port)}
            {field("unit", ru.ui_unit_id)}
          </div>
          <div className="triple">
            {field("address", ru.ui_holding_registr)}
            <Select
              label={ru.ui_tip_starshiy_bayt_pervym}
              options={registerTypes}
              value={s.mapType}
              on={(mapType) => patch({ mapType })}
            />
            {field("scale", ru.ui_mnozhitel_)}
          </div>
          <p>{ru.ui_tol_ko_chtenie_sver_te_registr_i_masshtab_s_paspor}</p>
        </>
      )}
      {mode === Mode.Poll && (
        <>
          {field("url", ru.ui_get_adres_bez_klyuchey)}
          {field("path", ru.ui_put_k_znacheniyu_v_otvete_json)}
          <p>{ru.ui_uchebnyy_profil_bez_avtorizatsii_ne_vstavlyayte_se}</p>
        </>
      )}
      {mode === Mode.Opc && (
        <>
          {field("endpoint", ru.ui_adres_opc_ua)}
          {field("node", ru.ui_node_id)}
          <p>{ru.ui_podpiska_tol_ko_na_chtenie_profil_doveriya_ploscha}</p>
        </>
      )}
      {mode === Mode.Hsl && (
        <>
          {field("vehicle", ru.ui_hsl_bortovoy_nomer, ru.ui_primer_dlya_tramvaya_v_hel_sinki)}
          {notice(ru.ui_proverim_dostupnost_integratsii_i_privyazku_transp)}
        </>
      )}
      {demo && (
        <>
          <div className="note">
            <Play />
            {profile} · {signal} · {result}
          </div>
          {gps ? (
            <Select
              label={ru.ui_uchebnyy_marshrut_bez_svyazi_s_hsl}
              options={trips}
              value={s.region}
              on={(region) => patch({ region })}
            />
          ) : (
            <p>{ru.ui_profil_normal_noy_raboty_dannye_budut_pomecheny_ka}</p>
          )}
          {profile === Profile.Generic &&
            type !== 10 &&
            tick(ru.ui_ispol_zovat_universal_nyy_profil_, s.profileConfirmed, (profileConfirmed) =>
              patch({ profileConfirmed }),
            )}
          {tick(ru.ui_zapustit_srazu_posle_sohraneniya, s.auto, (auto) => patch({ auto }))}
        </>
      )}
      {!demo && mode !== Mode.Hsl && (
        <div className="pair">
          {field("metric", ru.ui_ozhidaemoe_pole)}
          {mode === Mode.Poll || mode === Mode.Modbus
            ? field("interval", ru.ui_opros_kazhdye_s)
            : null}
        </div>
      )}
    </section>
  );
  const params =
    mode === Mode.Modbus
      ? [
          s.host + ":" + s.port,
          "Unit " + s.unit,
          "HR " + s.address,
          registerTypes[s.mapType],
          "× " + s.scale,
          s.interval + ru.ui__s,
        ].join(" · ")
      : mode === Mode.Poll
        ? [s.url, s.path, s.interval + ru.ui__s].join(" · ")
        : mode === Mode.Opc
          ? s.endpoint + " · " + s.node
          : mode === Mode.Hsl
            ? "HSL · " + s.vehicle
            : mode === Mode.Mqtt
              ? brokers[s.broker] + " · " + topic
              : demo
                ? profile + (gps ? " · " + trips[s.region] : "")
                : "POST /ingestion/readings";
  const edit = (step: Stage) =>
    go(
      desk && !s.registered
        ? Stage.Desk
        : view === View.A && step === Stage.Place
          ? Stage.Basic
          : step,
    );
  const summary = (
    <section className="summary">
      <h2>{ru.ui_itog_nastroyki}</h2>
      <small>{workspace}</small>
      <div className="line">
        <b>{count ? ru.ui_novye_ustroystva : ru.ui_bez_novyh_ustroystv}</b>
        <strong>{count}</strong>
      </div>
      {batch ? (
        <>
          {(csv ? s.rows.map((r) => r[0]) : nodes.filter((_, i) => s.picked[i])).map((n, i) => (
            <p key={i}>{n}</p>
          ))}
          <b>{csv ? ru.ui_tol_ko_kartochki_bez_istochnikov : s.gateway + " · " + s.endpoint}</b>
        </>
      ) : (
        <>
          <h3>{s.name || ru.ui_bez_nazvaniya}</h3>
          <p>
            {types[type]} · {loc || "—"} {s.room && place === places.length ? s.room : ""}
          </p>
          <small>
            {s.manufacturer} {s.model} {s.metadata}
          </small>
          {stage === Stage.Review && !s.registered && (
            <div>
              <button className="link" onClick={() => edit(Stage.Basic)}>
                {ru.ui_izmenit_ustroystvo}
              </button>
              {!existing && (
                <button className="link" onClick={() => edit(Stage.Place)}>
                  {ru.ui_izmenit_mesto}
                </button>
              )}
            </div>
          )}
          {place === places.length && !s.savedPlace && (
            <p>
              {ru.ui_budet_sozdana_lokatsiya_}{" "}
              {places[s.parent] && s.parent ? places[s.parent] + " / " : ""}
              {loc}
            </p>
          )}
          <hr />
          {deferred ? (
            <p>{ru.ui_istochnik_ne_nastroen_podklyuchenie_dostupno_iz_ka}</p>
          ) : (
            <>
              <b>
                {modes[mode]} · {id}
              </b>
              <p>{params}</p>
              <small>
                {ru.ui_ozhidaem_} {signal}
              </small>
              <p>
                {demo
                  ? s.auto
                    ? ru.ui_vydat_klyuch_sohranit_i_zapustit_
                    : ru.ui_vydat_klyuch_i_sohranit_bez_zapuska
                  : mode === Mode.Rest || mode === Mode.Mqtt
                    ? ru.ui_zatem_nastroyte_otpravitelya
                    : ru.ui_zatem_proverim_novoe_pokazanie}
              </p>
              {stage === Stage.Review && (
                <button className="link" onClick={() => edit(Stage.Source)}>
                  {ru.ui_izmenit_peredachu}
                </button>
              )}
            </>
          )}
        </>
      )}
      <hr />
      <div className="line">
        <span>{ru.ui_svobodno_posle}</span>
        <b>{fault === Fault.Unknown ? ru.ui_neizvestno : Math.max(0, limit - count) + " / 12"}</b>
      </div>
    </section>
  );
  function apply() {
    if (block) return;
    const savedPlace = place === places.length || s.savedPlace;
    if (batch) {
      const selected = csv
        ? s.rows.map((_, i) => i)
        : nodes.map((_, i) => i).filter((i) => s.picked[i]);
      const completed = shared && fault === Fault.Partial ? selected.slice(0, -1) : selected;
      return go(Stage.Group, { completed, spent: completed.length, history: [] });
    }
    if (fault === Fault.Place && savedPlace && !s.savedPlace)
      return go(Stage.Error, { savedPlace, history: [] });
    if (fault === Fault.Lost && !registered) return go(Stage.Error, { savedPlace, history: [] });
    if (!deferred && fault === Fault.Reject)
      return go(Stage.Error, { savedPlace, registered: true, spent: s.spent + count, history: [] });
    const p = {
      registered: true,
      spent: s.spent + count,
      used: deferred ? s.used : [...s.used, id],
      savedPlace,
      source: !deferred,
      configured: demo && !deferred,
      issued: demo && !deferred,
      started: demo && s.auto && !deferred && fault !== Fault.Launch,
      history: [],
    };
    go(demo && s.auto && !deferred && fault === Fault.Launch ? Stage.Error : Stage.Result, p);
  }
  const review = (
    <>
      {summary}
      {shared && <p>{ru.ui_gruppa_sozdayotsya_po_otdel_nym_ob_ektam_pri_chast}</p>}
      {demo &&
        !batch &&
        !registration &&
        tick(ru.ui_podtverzhdayu_vypusk_uchebnogo_klyucha_i_sohraneni, s.consent, (consent) =>
          patch({ consent }),
        )}
      {notice(block, true)}
      {fault === Fault.Denied && !batch && !registered && !deferred && (
        <button onClick={() => patch(setMode(Mode.Later))}>{ru.registerOnly}</button>
      )}
      {block && !error && (
        <button onClick={() => patch({ fault: Fault.Normal })}>
          {ru.ui_smodelirovat_vosstanovlenie_dostupa_i_limita}
        </button>
      )}
    </>
  );
  const file = (
    <section>
      <h2>
        <FileSpreadsheet />
        {ru.ui_spisok_ustroystv}
      </h2>
      <p>{ru.ui_csv_v_utf_8_do_100_strok_v_makete_ispol_zuyte_uche}</p>
      <input
        aria-label={ru.ui_csv}
        type="file"
        accept=".csv,text/csv"
        onChange={async (e) => {
          const f = e.target.files?.[0];
          if (f)
            patch(
              f.size > maxBytes
                ? { fileError: ru.ui_fayl_bol_she_100_kb, raw: "" }
                : { raw: await f.text(), fileError: "" },
            );
        }}
      />
      <label>
        {ru.ui_soderzhimoe_fayla}
        <textarea
          rows={6}
          value={s.raw}
          onChange={(e) => patch({ raw: e.target.value, fileError: "" })}
        />
      </label>
      <button onClick={() => patch({ raw: sample, fileError: "" })}>
        {ru.ui_primer_s_oshibkami}
      </button>{" "}
      <a
        download="devices.csv"
        href={"data:text/csv;charset=utf-8," + encodeURIComponent(header + "\n")}
      >
        {ru.ui_skachat_shablon}
      </a>
      <p>{ru.ui_dlya_testa_ostav_te_mesto_pustym_ili_vyberite_ego_}</p>
      {notice(s.fileError, true)}
    </section>
  );
  const table = (
    <section>
      <h2>
        {ru.ui_proverka_fayla_} {s.rows.length}
      </h2>
      <p>{ru.ui_proverim_vse_stroki_do_otpravki_pri_oshibke_ves_fa}</p>
      {s.rows.map((r, i) => (
        <div className="csv" key={i}>
          <b>№ {s.lines[i]}</b>
          {r.map((v, j) => {
            const change = (v: string) =>
              patch({
                rows: s.rows.map((a, n) => (n === i ? a.map((x, k) => (j === k ? v : x)) : a)),
              });
            const ids = places.map((_, n) => (n ? "00000000-0000-0000-0000-00000000000" + n : ""));
            return j === 2 ? (
              <Select
                key={j}
                label={ru.ui_lokatsiya}
                value={ids.indexOf(v) + 1}
                options={[ru.ui_ne_naydena, ...places]}
                on={(k) => change(ids[k - 1] ?? "")}
              />
            ) : (
              <Field key={j} label={ru.columnNames[j]} value={v} on={change} />
            );
          })}
          <button
            aria-label={ru.ui_udalit_stroku_ + s.lines[i]}
            onClick={() =>
              patch({
                lines: s.lines.filter((_, n) => i !== n),
                rows: s.rows.filter((_, n) => i !== n),
              })
            }
          >
            <Trash2 />
          </button>
          <small>{problems[i] || ru.ui_gotovo}</small>
        </div>
      ))}
      {notice(block, true)}
    </section>
  );
  const discover = (
    <section>
      <h2>
        <Network />
        {ru.ui_obschee_podklyuchenie}
      </h2>
      {notice(ru.ui_kontseptsiya_vybor_iz_uchebnogo_spiska_avtomatiche)}
      <Select
        label={ru.ui_integratsiya}
        options={integrations}
        value={s.integration}
        on={(integration) =>
          patch({
            integration,
            endpoint: addresses[integration],
            aliases: groups[integration],
            gateway: profiles[integration],
            picked: [true, true, false],
          })
        }
      />
      {field("gateway", ru.ui_profil_podklyucheniya)}
      {s.integration !== Integration.Fleet && field("endpoint", ru.ui_adres_servera)}
      <p>{ru.ui_vybran_uchebnyy_profil_dostup_k_real_nym_sistemam_}</p>
      <h3>{ru.ui_uzly_dlya_dobavleniya}</h3>
      <p>{ru.ui_dlya_kazhdogo_vybrannogo_ob_ekta_poyavyatsya_otdel}</p>
      {nodes.map((n, i) => (
        <div key={i}>
          {tick(
            groups[s.integration][i] +
              (s.integration === Integration.Plant
                ? " · ns=2;s=Pump" + (i + 21) + ".Pressure"
                : ""),
            s.picked[i],
            (v) => patch({ picked: s.picked.map((b, j) => (i === j ? v : b)) }),
          )}
          {s.picked[i] && (
            <Field
              label={ru.newName}
              value={n}
              on={(v) => patch({ aliases: nodes.map((x, j) => (j === i ? v : x)) })}
            />
          )}
        </div>
      ))}
      {notice(invalidGroup ? ru.duplicate : "", true)}
      <small>
        {inventory[groupTypes[s.integration][0]]} {ru.ui__uzhe_privyazan_propuskaem}
      </small>
    </section>
  );

  const assistant = (
    <section>
      <h2>
        <Sparkles />
        {ru.ui_opishite_zadachu}
      </h2>
      <p>{ru.ui_lokal_nyy_primer_bez_obrascheniya_k_ii_raspoznayot}</p>
      <textarea
        aria-label={ru.ui_zadacha}
        rows={4}
        value={s.prompt}
        onChange={(e) => patch({ prompt: e.target.value })}
      />
      {notice(
        fault === Fault.NoAI
          ? ru.ui_pomoschnik_nedostupen_mozhno_prodolzhit_vruchnuyu_
          : /насос|холод|трамва/i.test(s.prompt)
            ? ru.ui_zapolnim_chernovik_po_uchebnomu_primeru_
            : ru.ui_utochnite_tip_ili_pereydite_k_ruchnoy_nastroyke_,
      )}
      <button onClick={() => begin(Goal.New)}>{ru.ui_zapolnit_vruchnuyu}</button>
    </section>
  );
  const agentDraft = () => {
    const n = /насос/i.test(s.prompt)
      ? Scene.Pump
      : /трамва/i.test(s.prompt)
        ? Scene.Tram
        : Scene.Fridge;
    const draft = start(n, view);
    go(desk ? Stage.Desk : Stage.Basic, {
      name: s.prompt.split(/ через | в цехе/i)[0].replace(/^подключи(те)? |^добавь(те)? /i, ""),
      type: draft.type,
      place: draft.place,
      goal: Goal.New,
      ...setMode(draft.mode),
    });
  };
  const addition = () =>
    go(Stage.Source, {
      goal: Goal.New,
      completed: [],
      id: "",
      customId: false,
      ...setMode(mode === Mode.Mqtt ? Mode.Rest : Mode.Mqtt),
      source: false,
      issued: false,
      configured: false,
      started: false,
      history: [],
      fault: Fault.Normal,
    });
  const manual = mode === Mode.Rest || mode === Mode.Mqtt;
  const deviceCard = (
    <section>
      <div className="line">
        <h2>
          <CheckCircle2 />
          {s.name}
        </h2>
        <span className="badge">{ru.ui_zaregistrirovano}</span>
      </div>
      <p>
        {types[type]} · {loc} · {workspace}
      </p>
      {s.existing === 0 && existing && <p>{ru.ui_plug_07_150_vt_prezhnee_pokazanie}</p>}
      {s.proof && <p>{s.proof}</p>}
      <hr />
      {s.source ? (
        <>
          <h3>
            {modes[mode]} · {id}
          </h3>
          <p>{params}</p>
          {notice(
            demo
              ? s.started
                ? ru.ui_simulyator_zapuschen_pokazaniya_eschyo_ne_proveren
                : ru.ui_konfiguratsiya_sohranena_simulyator_ostanovlen_
              : manual
                ? ru.ui_istochnik_zaregistrirovan_nastroyte_otpravitelya_
                : ru.ui_istochnik_zaregistrirovan_nuzhna_proverka_pokazani,
          )}
        </>
      ) : (
        notice(ru.ui_istochnik_ne_nastroen_mozhno_prodolzhit_iz_etoy_ka)
      )}
    </section>
  );
  const check = (
    <section>
      <h2>
        <PlugZap />
        {modes[mode]} · {id}
      </h2>
      {mode === Mode.Rest ? (
        <>
          <p>{ru.ui_peredayte_adres_vashego_shlyuza_otpravitelyu_i_nas}</p>
          <code>
            POST /ingestion/readings
            <br />
            Authorization: Bearer &lt;token&gt;
          </code>
        </>
      ) : (
        <>
          <p>{ru.ui_u_administratora_brokera_zaprosite_dostup_na_publi}</p>
          <code>
            {brokers[s.broker]}
            <br />
            {topic}
          </code>
        </>
      )}
      <h3>{ru.ui_primer_soobscheniya_zamenite_vremya_aktual_nym}</h3>
      <pre>
        {JSON.stringify(
          {
            ...(mode === Mode.Rest ? { deviceId: "<UUID>", sourceId: id } : {}),
            timestamp: new Date().toISOString(),
            metrics: { [signal]: Number.parseFloat(result) },
          },
          null,
          2,
        )}
      </pre>
      {mode === Mode.Rest &&
        (s.issued
          ? notice(ru.ui_uchebnyy_klyuch_vydan_sekret_ne_sozdayotsya_i_ne_s)
          : tick(ru.ui_podtverzhdayu_vypusk_klyucha_dlya_etogo_istochnika, s.consent, (consent) =>
              patch({ consent }),
            ))}
      {mode === Mode.Rest && !s.issued && (
        <button disabled={!s.consent} onClick={() => patch({ issued: true })}>
          {ru.ui_vydat_uchebnyy_klyuch}
        </button>
      )}
    </section>
  );
  const wait = (
    <section>
      <h2>
        <Radio />
        {ru.ui_proverka_pokazaniy}
      </h2>
      <p>
        {s.name} · {s.completed.length ? integrations[s.integration] : modes[mode]}
      </p>
      <div className="reading">
        <Activity />
        <div>
          <b>{signal}</b>
          <small>{id} · v1</small>
        </div>
        <strong>—</strong>
      </div>
      {notice(
        view === View.B && !s.paused && fault === Fault.Normal
          ? ru.pendingSample
          : s.paused
            ? ru.ui_avtoproverka_priostanovlena_mozhno_proverit_vruchn
            : fault === Fault.Offline
              ? ru.ui_proverka_nedostupna_sostoyanie_svyazi_neizvestno_
              : fault === Fault.Other
                ? ru.ui_polucheno_150_vt_ot_plug_07_podtverzhdeniya_novogo
                : ru.ui_ozhidaem_novoe_pokazanie_ot_vybrannogo_istochnika_,
        fault === Fault.Offline || fault === Fault.Other,
      )}
      <button onClick={() => patch({ paused: !s.paused })}>
        {s.paused ? ru.ui_vozobnovit_ : ru.ui_priostanovit_proverku}
      </button>
    </section>
  );
  const done = (
    <section>
      <h2>
        <CheckCircle2 />
        {ru.ui_pokazanie_podtverzhdeno}
      </h2>
      <p>
        {s.name} · {id} · v1
      </p>
      <div className="reading">
        <Activity />
        <div>
          <b>{signal}</b>
          <small>
            {demo ? ru.ui_simulyatsiya : ru.ui_uchebnyy_primer} ·{" "}
            {s.completed.length ? integrations[s.integration] : modes[mode]}
          </small>
        </div>
        <strong>{result}</strong>
      </div>
      <p>{s.proof}</p>
      <p>{ru.ui_eto_podtverzhdenie_odnogo_polya_istochnika_ostal_n}</p>
    </section>
  );
  const failed = (
    <section>
      <h2>
        <TriangleAlert />
        {fault === Fault.Lost
          ? ru.ui_otvet_ne_poluchen
          : s.configured
            ? ru.ui_ne_udalos_zapustit_
            : s.registered
              ? ru.ui_istochnik_otklonyon
              : ru.ui_registratsiya_prervana}
      </h2>
      <p>
        {s.name} · {workspace}
      </p>
      {s.savedPlace && (
        <p>
          {ru.ui_lokatsiya_sohranena_} {loc}
        </p>
      )}
      {notice(
        fault === Fault.Lost
          ? ru.ui_ishod_registratsii_neizvesten_sverim_vladel_tsa_i_
          : s.configured
            ? ru.ui_kartochka_istochnik_i_konfiguratsiya_sohraneny_pov
            : s.registered
              ? ru.ui_kartochka_uzhe_est_prover_te_parametry_i_povtorite
              : ru.ui_ispol_zuem_sohranyonnuyu_lokatsiyu_pri_povtore_,
        true,
      )}
    </section>
  );
  const group = (
    <section>
      <h2>{csv ? ru.ui_kartochki_importirovany : ru.ui_rezul_tat_gruppy}</h2>
      {(csv ? s.rows.map((r) => r[0]) : nodes).map((n, i) =>
        !csv && !s.picked[i] ? null : (
          <div key={i} className="line">
            <b>{n}</b>
            <span>
              {s.completed.includes(i)
                ? csv
                  ? ru.ui_bez_istochnika
                  : ru.ui_istochnik_sozdan_zhdyom_dannye
                : ru.ui_oshibka_dostupa_ne_dobavleno}
            </span>
          </div>
        ),
      )}
      {s.completed.length < count && notice(ru.ui_uspeshnye_stroki_ostanutsya_bez_izmeneniy_, true)}
    </section>
  );
  const finish = (target: Stage) => go(target, { history: [] });
  const submit = () => go(Stage.Review, { consent: false });
  const body = () => {
    switch (stage) {
      case Stage.Entry:
        return (
          <>
            <section className="entry">
              <h2>
                <Layers />
                {ru.ui_ustroystva}
              </h2>
              <p>
                {ru.ui_prostranstvo_} {workspace}
              </p>
              <div className="actions">
                {next(ru.ui_dobavit_ustroystvo, () =>
                  view === View.B ? go(Stage.Goal) : begin(goal),
                )}
                <button onClick={() => begin(Goal.Csv)}>{ru.ui_import_csv}</button>
                <button onClick={() => begin(Goal.Demo)}>{ru.ui_poprobovat_demo}</button>
                <button onClick={() => begin(Goal.Agent)}>{ru.ui_pomoschnik}</button>
              </div>
            </section>
            <section>
              <h2>{ru.ui_v_rabote}</h2>
              {inventory.slice(0, 3).map((n, i) => (
                <div className="line" key={n}>
                  <b>{n}</b>
                  <span>{[ru.ui_150_vt, ru.ui_bez_istochnika, "GPS"][i]}</span>
                  <button
                    onClick={() => {
                      begin(Goal.Existing);
                      patch({ existing: i, name: n, type: i, place: [1, 2, 3][i] });
                    }}
                  >
                    {ru.ui_dobavit_istochnik}
                  </button>
                </div>
              ))}
            </section>
          </>
        );
      case Stage.Goal:
        return (
          <section>
            <h2>{ru.ui_chto_vy_hotite_sdelat_}</h2>
            {choices(true)}
          </section>
        );
      case Stage.Basic:
        return (
          <>
            {basic}
            {!existing && view === View.A && placeForm}
            {view === View.A &&
              !existing &&
              notice(ru.ui_snachala_zaregistriruem_kartochku_istochnik_mozhno)}
            {notice(basicError || (view === View.A ? placeError : ""), true)}
          </>
        );
      case Stage.Place:
        return (
          <>
            {placeForm}
            {notice(placeError, true)}
          </>
        );
      case Stage.Source:
        return (
          <>
            {registered && (
              <p>
                {s.name} · {loc}
              </p>
            )}
            {source}
          </>
        );
      case Stage.Settings:
        return (
          <>
            {settings}
            {notice(configError, true)}
          </>
        );
      case Stage.Review:
        return review;
      case Stage.Desk:
        return (
          <div className="grid">
            <div>
              {basic}
              {!existing && placeForm}
              {source}
              {settings}
            </div>
            <aside>
              {summary}
              {notice(block, true)}
              {next(ru.ui_k_proverke, submit, !!error)}
            </aside>
          </div>
        );
      case Stage.Assistant:
        return assistant;
      case Stage.Discover:
        return discover;
      case Stage.File:
        return file;
      case Stage.Rows:
        return table;
      case Stage.Group:
        return group;
      case Stage.Result:
        return deviceCard;
      case Stage.Check:
        return check;
      case Stage.Wait:
        return wait;
      case Stage.Done:
        return done;
      case Stage.Error:
        return failed;
      case Stage.Cancelled:
        return (
          <section>
            <h2>{ru.ui_nastroyka_otlozhena}</h2>
            <p>
              {s.name} · {workspace}
            </p>
            <p>
              {s.registered
                ? ru.ui_sohranyonnye_ob_ekty_ostanutsya_v_prostranstve_
                : ru.ui_chernovik_dostupen_v_etoy_vkladke_}
            </p>
          </section>
        );
    }
  };
  const afterConnection =
    view === View.B && fault !== Fault.Other && fault !== Fault.Offline
      ? Stage.Metrics
      : Stage.Wait;
  const actions = () => {
    switch (stage) {
      case Stage.Basic:
        return next(
          existing
            ? ru.ui_vybrat_istochnik
            : view === View.A
              ? ru.ui_proverit_registratsiyu
              : ru.ui_dalee,
          () => (existing ? go(Stage.Source) : view === View.A ? submit() : go(Stage.Place)),
          !!basicError || (view === View.A && !!placeError),
        );
      case Stage.Place:
        return next(
          later ? ru.ui_proverit_ : demo ? ru.ui_nastroit_demo : ru.ui_dalee,
          () => (later ? submit() : go(demo ? Stage.Settings : Stage.Source)),
          !!placeError,
        );
      case Stage.Source:
        return next(later ? ru.ui_proverit_ : ru.ui_nastroit_, () =>
          later ? submit() : go(Stage.Settings),
        );
      case Stage.Settings:
        return next(ru.ui_k_proverke, submit, !!configError);
      case Stage.Review:
        return next(
          batch
            ? ru.ui_podtverdit_gruppu
            : deferred
              ? ru.ui_zaregistrirovat_
              : registered
                ? ru.ui_dobavit_istochnik
                : ru.ui_sozdat_i_podklyuchit_,
          apply,
          !!block || (demo && !batch && !registration && !s.consent),
        );
      case Stage.Discover:
        return next(
          ru.ui_proverit_gruppu,
          submit,
          !count ||
            invalidGroup ||
            !s.gateway.trim() ||
            (s.integration === Integration.Plant
              ? !s.endpoint.startsWith("opc.tcp://")
              : s.integration === Integration.Home && !s.endpoint.startsWith("https://")),
        );
      case Stage.Assistant:
        return next(
          ru.ui_podgotovit_chernovik,
          agentDraft,
          fault === Fault.NoAI || !/насос|холод|трамва/i.test(s.prompt),
        );
      case Stage.File:
        return next(ru.ui_proverit_fayl, () => {
          const rows = parseCsv(s.raw);
          if (!rows.length || rows.length > maxRows)
            patch({
              fileError: ru.ui_prover_te_zagolovok_kavychki_i_chislo_poley_dopust,
            });
          else go(Stage.Rows, { rows, lines: rows.map((_, i) => i + 2) });
        });
      case Stage.Rows:
        return next(ru.ui_k_itogam, submit, !!error);
      case Stage.Group:
        return s.completed.length < count
          ? next(ru.ui_povtorit_neudachnye, () =>
              patch({
                spent: count,
                completed: s.picked.flatMap((p, i) => (p ? [i] : [])),
                fault: Fault.Normal,
              }),
            )
          : csv
            ? next(ru.ui_podklyuchit_pervoe_ustroystvo, () =>
                go(Stage.Source, {
                  goal: Goal.New,
                  registered: true,
                  completed: [],
                  name: s.rows[0]?.[0] ?? "",
                  type: codes.indexOf(s.rows[0]?.[1]),
                  place: Number(s.rows[0]?.[2]?.slice(-1)) || 0,
                  history: [],
                }),
              )
            : next(ru.ui_proverit_pervoe_ustroystvo, () =>
                go(afterConnection, {
                  name: nodes[s.completed[0]],
                  goal: Goal.New,
                  mode: groupModes[s.integration],
                  id: "gateway-" + (21 + s.completed[0]),
                  metric: groupFields[s.integration],
                  value: groupValues[s.integration],
                  registered: true,
                  source: true,
                  type: groupTypes[s.integration][s.completed[0]],
                  place: 0,
                  history: [],
                }),
              );
      case Stage.Result:
        return !s.source
          ? next(ru.ui_podklyuchit_, () =>
              go(Stage.Source, { ...setMode(later ? Mode.Rest : mode), history: [Stage.Result] }),
            )
          : demo && !s.started
            ? next(ru.ui_zapustit_simulyator, () =>
                go(fault === Fault.Launch ? Stage.Error : afterConnection, {
                  started: fault !== Fault.Launch,
                  history: [],
                }),
              )
            : next(
                manual
                  ? ru.ui_nastroit_otpravitel_
                  : view === View.B
                    ? ru.metricsNow
                    : ru.ui_proverit_dannye,
                () => finish(manual ? Stage.Check : afterConnection),
              );
      case Stage.Check:
        return next(
          view === View.B ? ru.metricsNow : ru.ui_k_pokazaniyam,
          () => finish(afterConnection),
          mode === Mode.Rest && !s.issued,
        );
      case Stage.Wait:
        return fault === Fault.Other || fault === Fault.Offline
          ? next(ru.ui_povtorit_bez_sboya, () => patch({ fault: Fault.Normal, paused: false }))
          : view === View.B
            ? next(ru.obtain, () => finish(Stage.Metrics))
            : next(ru.ui_smodelirovat_pokazanie, () =>
                go(Stage.Done, {
                  history: [],
                  proof: [s.proof, id, signal, result, new Date().toLocaleTimeString("ru")]
                    .filter(Boolean)
                    .join(" · "),
                }),
              );
      case Stage.Done:
        return next(ru.ui_dobavit_eschyo_istochnik, addition);
      case Stage.Error:
        return next(
          fault === Fault.Lost
            ? ru.ui_sverit_registratsiyu
            : s.configured
              ? ru.ui_povtorit_zapusk
              : s.registered
                ? ru.ui_prodolzhit_podklyuchenie
                : ru.ui_prodolzhit_registratsiyu,
          () =>
            go(
              fault === Fault.Lost
                ? Stage.Result
                : s.configured
                  ? afterConnection
                  : s.registered
                    ? Stage.Settings
                    : Stage.Review,
              {
                fault: Fault.Normal,
                spent: fault === Fault.Lost ? 1 : s.spent,
                registered: s.registered || fault === Fault.Lost,
                started: s.configured,
                history: [],
              },
            ),
        );
      case Stage.Cancelled:
        return next(ru.ui_prodolzhit_, back);
    }
  };
  const cancel = () => patch({ confirmCancel: true });
  useEffect(() => {
    function escape(event: KeyboardEvent) {
      if (event.key === "Escape" && stage !== Stage.Entry)
        patch({ confirmCancel: !s.confirmCancel });
    }
    window.addEventListener("keydown", escape);
    return () => window.removeEventListener("keydown", escape);
  }, [stage, s.confirmCancel]);
  const titles = [ru.ui_a_snachala_kartochka, ru.ui_b_ot_tseli, ru.ui_v_vsyo_na_ekrane];
  const flow = [Stage.Basic, Stage.Place, Stage.Source, Stage.Settings, Stage.Review];
  const finished = [
    Stage.Group,
    Stage.Result,
    Stage.Wait,
    Stage.Check,
    Stage.Error,
    Stage.Done,
  ].includes(stage);
  const activeStep = flow.filter(
    (x) =>
      !(
        (x === Stage.Place && (existing || view === View.A)) ||
        (x === Stage.Source &&
          (registration ||
            later ||
            (goal === Goal.Demo && !registered && stage !== Stage.Source))) ||
        (x === Stage.Settings && (registration || later)) ||
        (registered && x === Stage.Place) ||
        (s.registered && x === Stage.Basic)
      ),
  );
  if (stage === Stage.Metrics)
    return (
      <MetricReview
        name={s.name}
        source={id}
        protocol={s.completed.length ? integrations[s.integration] : modes[mode]}
        scene={sceneKeys[scene]}
        workspace={workspace}
        signal={signal}
        onExit={() => reset()}
        onBack={() => finish(manual && !s.completed.length ? Stage.Check : Stage.Result)}
        onAdd={addition}
      />
    );
  return (
    <>
      <header title={ru.closeLabel}>
        <strong>{ru.ui_sravnenie}</strong>
        {views.map((v, i) => (
          <button key={v} aria-pressed={view === v} onClick={() => set(opened(v, scene))}>
            {titles[i]}
          </button>
        ))}
        <a href="/devices" target="_blank" rel="noreferrer">
          {ru.ui_seychas_}
        </a>
        <Select
          label={ru.ui_primer}
          options={scenes}
          value={scene}
          on={(c) => set(opened(view, c))}
        />
        <Select
          label={ru.ui_uslovie}
          options={faults}
          value={fault}
          disabled={stage === Stage.Error || stage === Stage.Group || stage === Stage.Cancelled}
          on={(fault) => patch({ fault })}
        />
        <button
          aria-label={ru.ui_nachat_zanovo}
          title={ru.ui_nachat_zanovo}
          onClick={() => reset()}
        >
          <RotateCcw />
        </button>
      </header>
      <nav>
        <BrandLogo markOnly />
        <a href="/devices-review.html?view=table&menu=compact" title={ru.ui_maket_spiska}>
          <Layers />
        </a>
        <button onClick={() => reset()} title={ru.ui_novyy_primer}>
          <Plus />
        </button>
      </nav>
      <main>
        <div className="context">
          <span>
            {workspace}　 {ru.ui__ustroystva_}　 {stages[stage]}
          </span>
          <span>
            {ru.ui_maket_bez_zapisi_}　{" "}
            {fault === Fault.Unknown ? ru.ui_limit_neizvesten : ru.ui__mest_svobodno + limit}
          </span>
        </div>
        <article className={desk || stage === Stage.Rows ? "wide" : ""}>
          <div className="line title">
            <h1>
              {stage === Stage.Entry
                ? ru.ui_dobavlenie_ustroystv
                : stage === Stage.Goal
                  ? ru.ui_nachnyom_s_zadachi
                  : stage === Stage.Review
                    ? ru.ui_prover_te_pered_podtverzhdeniem
                    : finished
                      ? stages[stage]
                      : goals[goal]}
            </h1>
            {stage !== Stage.Entry && stage !== Stage.Cancelled && (
              <button onClick={cancel}>{ru.ui_otmenit_}</button>
            )}
          </div>
          {stage === Stage.Entry && (
            <p className="caption">
              {ru.ui_vybran_primer_} {scenes[scene]}
              {ru.ui__pereklyuchenie_primera_ili_varianta_nachinaet_zad}
            </p>
          )}
          {view !== View.B && [Stage.Desk, Stage.Basic].includes(stage) && !s.registered && (
            <div className="switch">
              {goals.map((g, i) => (
                <button key={i} className={goal === i ? "selected" : ""} onClick={() => begin(i)}>
                  {g}
                </button>
              ))}
            </div>
          )}
          {flow.includes(stage) && !desk && (
            <div className="progress">
              {activeStep.map((x, i) => (
                <span key={x} className={stage === x ? "here" : x < stage ? "passed" : ""}>
                  <em>{x < stage ? <Check size={15} /> : i + 1}</em>
                  {stages[x]}
                </span>
              ))}
            </div>
          )}
          {s.confirmCancel ? (
            <section>
              <h2>{ru.ui_zavershit_etot_primer_}</h2>
              <p>
                {registered || s.savedPlace || stage === Stage.Group
                  ? ru.ui_sbros_ochistit_maket_v_produkte_zakrytie_formy_ne_
                  : ru.ui_chernovik_budet_sbroshen_nichego_ne_otpravleno_}
              </p>
              <div className="actions">
                <button onClick={() => patch({ confirmCancel: false })}>
                  {ru.ui_vernut_sya_k_nastroyke}
                </button>
                <button onClick={() => reset()}>{ru.ui_sbrosit_primer}</button>
              </div>
            </section>
          ) : (
            body()
          )}
          {stage !== Stage.Entry && !s.confirmCancel && (
            <footer>
              {s.history.length > 0 && stage !== Stage.Cancelled && (
                <button onClick={back}>
                  <ArrowLeft size={16} />
                  {ru.ui_nazad}
                </button>
              )}
              {stage !== Stage.Cancelled &&
                stage !== Stage.Error &&
                stage !== Stage.Done &&
                stage !== Stage.Group && (
                  <button className="link" onClick={() => go(Stage.Cancelled)}>
                    {ru.ui_otlozhit_}
                  </button>
                )}
              {finished && <button onClick={() => reset()}>{ru.ui_zavershit_primer}</button>}
              <div className="push" />
              {actions()}
            </footer>
          )}
        </article>
      </main>
    </>
  );
}
const app = createRoot(document.getElementById("root")!);
void languageReady.then(() => app.render(<App />));
