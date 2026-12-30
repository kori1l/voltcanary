import React, { useRef, useState, useLayoutEffect } from "react";
import { ArrowLeftRight, SlidersHorizontal } from "lucide-react";
import { DashboardCanvas } from "./src/features/dashboards/components/DashboardCanvas";
import { blankDashboard, columns } from "./src/features/dashboards/model/dashboardLayout";
import type { DashboardDefinition, DashboardWidget } from "./src/dashboards/dashboardsApi";
import { AlertResponseSeverity, AlertResponseStatus } from "./src/alerts/alertsApi";
import { DeviceStatus } from "./src/devices/devicesApi";
import type { HomeSnapshot, Review } from "./workspace-home";
import ru from "./widget-preview.ru.json";

enum Block {
  Demo = "demo",
  Connect = "connect",
  Ring = "ring",
  Day = "day",
  Fleet = "fleet",
  Jobs = "jobs",
  Priority = "priority",
}
enum Preset {
  Welcome = "welcome",
  Overview = "overview",
  Monitor = "monitor",
  Service = "service",
}
enum Slot {
  Left = "left",
  Right = "right",
}
type Pair = readonly [Block, Block];
type Choice = { preset: Preset; pair: Pair };
const defaults: Record<Preset, Pair> = {
  [Preset.Welcome]: [Block.Demo, Block.Connect],
  [Preset.Overview]: [Block.Ring, Block.Day],
  [Preset.Monitor]: [Block.Fleet, Block.Priority],
  [Preset.Service]: [Block.Jobs, Block.Fleet],
};
const slots = [Slot.Left, Slot.Right];
const rowsPerBlock = 3,
  widgetVersion = 1,
  ringColumns = 2;
const intro = (block: Block) => block === Block.Demo || block === Block.Connect;
const options = Object.values(Block);
const initial = (preset: Preset): Choice => ({ preset, pair: defaults[preset] });
function restore(key: string | null, fallback: Preset) {
  const saved = key && sessionStorage.getItem(key);
  if (saved) {
    const [name, left, right] = saved.split("/");
    const preset = Object.values(Preset).find((item) => item === name);
    if (preset) {
      const first = options.find((item) => item === left),
        second = options.find((item) => item === right);
      if (first && second && first !== second)
        return { preset, pair: [first, second] } satisfies Choice;
    }
  }
  return initial(fallback);
}
function definitionFor({ pair, preset }: Choice): DashboardDefinition {
  const widgets = pair.map((type, index): DashboardWidget => ({
    id: slots[index],
    type,
    typeVersion: widgetVersion,
    title: ru.blocks[type],
    binding: {},
    query: {},
    payload: {},
    presentation: { showTitle: false },
    navigation: {},
  }));
  function positions(width: number) {
    const stacked = width === columns.mobile;
    const first = !pair.includes(Block.Day)
      ? width / pair.length
      : pair[0] === Block.Ring
        ? ringColumns
        : pair[1] === Block.Ring
          ? width - ringColumns
          : width / pair.length;
    return widgets.map(({ id }, index) => ({
      widgetId: id,
      x: stacked || !index ? 0 : first,
      y: stacked ? index * rowsPerBlock : 0,
      w: stacked ? width : index ? width - first : first,
      h: rowsPerBlock,
    }));
  }
  return {
    ...blankDashboard(ru.templates[preset]),
    widgets,
    layouts: {
      desktop: positions(columns.desktop),
      tablet: positions(columns.tablet),
      mobile: positions(columns.mobile),
    },
  };
}
function Starter({ block }: { block: Block }) {
  const ref = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    const mount = ref.current;
    if (!mount) return;
    const source = mount.ownerDocument.querySelector<HTMLTemplateElement>("#starterTiles");
    const tile = source?.content
      .querySelector(block === Block.Demo ? "button" : "a")
      ?.cloneNode(true);
    if (!tile) return;
    mount.replaceChildren(tile);
    if (block === Block.Demo) mount.querySelector("button")?.setAttribute("data-demo-tile", "");
  }, [block]);
  return <div className="starterWidget" ref={ref} />;
}
const all = "/alerts?status=" + AlertResponseStatus.OPEN;
const critical = all + "&severity=" + AlertResponseSeverity.CRITICAL;
function Content({
  block,
  overview,
  data,
  review,
}: {
  block: Block;
  overview: boolean;
  data: HomeSnapshot;
  review?: Review | null;
}) {
  if (intro(block)) return <Starter block={block} />;
  if (block === Block.Fleet || block === Block.Jobs) {
    const fleet = block === Block.Fleet;
    const offline = data.devices?.filter((d) => d.status === DeviceStatus.OFFLINE).length;
    const items = fleet ? data.devices : data.work;
    return (
      <a
        className="compactFact"
        href={fleet ? "/devices" : "/maintenance"}
        target="_blank"
        rel="noopener"
      >
        <span>{ru.blocks[block]}</span>
        <strong>{items?.length ?? "—"}</strong>
        <small>
          {!items
            ? ru.missing
            : fleet
              ? ru.offline + " · " + offline
              : (data.work?.[0]?.title ?? ru.noWork)}
        </small>
      </a>
    );
  }
  if (!review) return <p>{review === null ? ru.missing : ru.loading}</p>;
  const { open, recent } = review;
  const count = open.bySeverity[AlertResponseSeverity.CRITICAL] ?? 0;
  if (block === Block.Ring) {
    const ring = (
      <a
        className="alarmRing"
        target="_blank"
        rel="noopener"
        href={all}
        style={{
          background: open.total
            ? "conic-gradient(var(--criticalTone) " +
              count / open.total +
              "turn,var(--otherTone) 0)"
            : "#dce3ed",
        }}
      >
        <span>
          <b>{open.total}</b>
          {ru.openCount}
        </span>
      </a>
    );
    if (overview) return ring;
    return (
      <div className="independentRing">
        {ring}
        <div>
          <a href={critical} target="_blank" rel="noopener">
            {ru.criticalGroup} <b>{count}</b>
          </a>
          <span>
            {ru.otherGroup} <b>{open.total - count}</b>
          </span>
        </div>
      </div>
    );
  }
  if (block === Block.Priority)
    return (
      <a className="compactFact" href={critical} target="_blank" rel="noopener">
        <span>{ru.blocks[block]}</span>
        <strong>{count}</strong>
        <small>
          {ru.deviceCount} · {Object.keys(review.critical.byDevice).length}
        </small>
      </a>
    );
  if (!overview)
    return (
      <div className="compactFact">
        <span>{ru.blocks.day}</span>
        <strong>{recent.total}</strong>
        <small>
          {ru.criticalCount} · {recent.bySeverity[AlertResponseSeverity.CRITICAL] ?? 0}
        </small>
      </div>
    );
  return (
    <div className="dailyWidget">
      <h1>{recent.total ? ru.pulseMore + " · " + recent.total : ru.pulseQuiet}</h1>
      <div className="splitKey">
        <a target="_blank" rel="noopener" href={critical}>
          <i />
          {ru.criticalGroup} <b>{count}</b>
        </a>
        <span>
          <i />
          {ru.otherGroup} <b>{open.total - count}</b>
        </span>
      </div>
    </div>
  );
}
export function HomeTemplates({ data, review }: { data: HomeSnapshot; review?: Review | null }) {
  const key = data.key && data.key + "/templates";
  const [choice, save] = useState<Choice>(() =>
    restore(key, data.devices?.length === 0 ? Preset.Welcome : Preset.Overview),
  );
  const [draft, edit] = useState(choice);
  const dialog = useRef<HTMLDialogElement>(null);
  const welcome = choice.pair.every(intro);
  const overview = choice.pair.includes(Block.Ring) && choice.pair.includes(Block.Day);
  const root = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    const field = root.current?.closest(".assist")?.querySelector("textarea");
    if (!field) return;
    const prompt = welcome ? ru.startPrompt : ru.briefPrompt;
    field.dataset.homePrompt = prompt;
    field.placeholder = prompt;
  }, [welcome]);
  const questions = welcome
    ? ru.startQuestions.map((q, i) => [q, ru.startAnswers[i]])
    : [
        [ru.askRecent, review ? ru.fullDay + " · " + review.recent.total : ru.missing],
        [
          ru.askBreakdown,
          review
            ? Object.values(AlertResponseSeverity)
                .map((level) => ru.severity[level] + " · " + review.open.bySeverity[level])
                .join(" — ")
            : ru.missing,
        ],
        [ru.askService, data.work ? (data.work[0]?.title ?? ru.noWork) : ru.missing],
        [
          ru.askStatus,
          data.devices
            ? ru.offline +
              " · " +
              data.devices.filter((d) => d.status === DeviceStatus.OFFLINE).length
            : ru.missing,
        ],
      ]
        .filter(([q]) => q !== ru.askStatus || !overview)
        .filter(([q]) => q !== ru.askBreakdown || overview);
  return (
    <div ref={root} className={"templateHome " + (overview ? "seamless" : "")}>
      <div className="briefByline">
        {ru.assistantLabel} · {data.space}
        <button
          className="changeHome"
          onClick={() => {
            edit(choice);
            dialog.current?.showModal();
          }}
        >
          <SlidersHorizontal size={16} />
          {ru.customize}
        </button>
      </div>
      {welcome && <h1>{ru.startHeadline}</h1>}
      <DashboardCanvas
        definition={definitionFor(choice)}
        previewBreakpoint="tablet"
        panels={[]}
        stale={false}
        onRetry={() => {}}
        renderWidget={(widget) => {
          const block = choice.pair.find((type) => type === widget.type);
          return block ? (
            <Content overview={overview} block={block} data={data} review={review} />
          ) : null;
        }}
      />
      <div className="briefQuestions">
        {questions.map(([label, answer]) => (
          <button key={label} data-answer={answer}>
            {label}
          </button>
        ))}
      </div>
      <dialog className="homeSettings" ref={dialog} aria-label={ru.editHome}>
        <h2>{ru.editHome}</h2>
        <p>{ru.templateHint}</p>
        <label>
          {ru.preset}
          <select
            value={draft.preset}
            onChange={(e) => {
              const value = Object.values(Preset).find((p) => p === e.target.value);
              if (value) edit(initial(value));
            }}
          >
            {Object.values(Preset).map((p) => (
              <option key={p} value={p}>
                {ru.templates[p]}
              </option>
            ))}
          </select>
        </label>
        <div className="slotFields">
          {slots.map((side, index) => (
            <label key={side}>
              {ru[side]}
              <select
                value={draft.pair[index]}
                onChange={(e) => {
                  const next = options.find((b) => b === e.target.value);
                  if (next && !draft.pair.includes(next))
                    edit({ ...draft, pair: index ? [draft.pair[0], next] : [next, draft.pair[1]] });
                }}
              >
                {options.map((b) => (
                  <option
                    key={b}
                    value={b}
                    disabled={b !== draft.pair[index] && draft.pair.includes(b)}
                  >
                    {ru.blocks[b]}
                  </option>
                ))}
              </select>
            </label>
          ))}
        </div>
        <div className="changeSlots">
          <button onClick={() => edit({ ...draft, pair: [draft.pair[1], draft.pair[0]] })}>
            <ArrowLeftRight size={15} />
            {ru.swap}
          </button>
          <button onClick={() => edit(initial(draft.preset))}>{ru.restore}</button>
        </div>
        <div className="saveSlots">
          <button onClick={() => dialog.current?.close()}>{ru.cancel}</button>
          <button
            className="primary"
            onClick={() => {
              if (key) sessionStorage.setItem(key, [draft.preset, ...draft.pair].join("/"));
              save(draft);
              dialog.current?.close();
            }}
          >
            {ru.apply}
          </button>
        </div>
      </dialog>
    </div>
  );
}
