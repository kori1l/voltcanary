import { CompareHost, CompareActions } from "./device-compare";
import React, {
  useEffect,
  useState,
  useRef,
  useContext,
  useSyncExternalStore,
  createContext,
} from "react";
import { createRoot } from "react-dom/client";
import { createPortal } from "react-dom";
import {
  createMemoryRouter,
  createRoutesFromElements,
  Link,
  RouterProvider,
} from "react-router-dom";
import {
  Search,
  Menu,
  SlidersHorizontal,
  RefreshCw,
  Plus,
  Ellipsis,
  ChevronDown,
  ArrowUpDown,
  ArrowUpRight,
  PanelRight,
  LayoutGrid,
  List,
  Inbox,
  ChevronRight,
  X,
} from "lucide-react";
import { z } from "zod";
import { languageReady, t } from "./src/i18n";
import { appRouteElements } from "./src/app/App";
import { DevicesPage } from "./src/pages/DevicesPage";
import { DeviceStatus } from "./src/devices/devicesApi";
import { DeviceIcon } from "./src/devices/deviceInventoryPresentation";
import { subscribeSession, sessionIdentityRevision, isAuthenticated } from "./src/api/client";
import {
  View,
  Scene,
  Sort,
  Quick,
  Fresh,
  Tab,
  Level,
  Load,
  Interval,
  offlineReview,
  smallSize,
  useDeviceSearch,
  typeName,
  usePark,
  sample,
  compare,
  stamp,
  minuteMs,
  type Row,
} from "./devices-review-model";
import { Detail, Alarm, Signal, Risk, Work, ReviewDialog, Modal } from "./devices-review-detail";
import r from "./devices-review.ru.json";
import "./src/app/styles.css";
import "./src/app/console.css";
import "./devices-review.css";
import { CardPage, cardRoute, initialDevice } from "./device-card";
import "./device-card.css";

const outer = window.parent,
  stage = outer.document.getElementById("stage")!,
  bar = outer.document.getElementById("bar")!,
  frame = stage.querySelector("iframe")!;
const width = 1920,
  height = 1080,
  route = "/devices",
  periods = { [Interval.Off]: 0, [Interval.Minute]: minuteMs, [Interval.Five]: 5 * minuteMs };
const params = new URL(outer.location.href).searchParams;
const Slot = createContext<React.ReactNode>(null);
enum MenuWidth {
  Full = "full",
  Compact = "compact",
}
function ReviewMenu({ width, onToggle }: { width: MenuWidth; onToggle: () => void }) {
  const [heading, setHeading] = useState<Element | null>(null);
  React.useLayoutEffect(() => {
    setHeading(document.querySelector("#console-sidebar .sidebar-heading"));
  }, []);
  const full = width === MenuWidth.Full;
  const label = full ? r.collapseMenu : r.expandMenu;
  return (
    heading &&
    createPortal(
      <button
        type="button"
        className="dr-menu"
        aria-expanded={full}
        aria-controls="console-sidebar"
        aria-label={label}
        title={label}
        onClick={onToggle}
      >
        <Menu size={21} aria-hidden="true" />
      </button>,
      heading,
    )
  );
}
function Inventory() {
  return useContext(Slot);
}
const routes = createRoutesFromElements(appRouteElements());
const inventoryRoute = routes
  .flatMap((item) => item.children ?? [])
  .find((item) => item.path === route)!;
inventoryRoute.element = <Inventory />;
const cardSlot = createContext<React.ReactNode>(null);
function CardOutlet() {
  return useContext(cardSlot);
}
const detailsRoute = routes
  .flatMap((item) => item.children ?? [])
  .find((item) => item.path === cardRoute)!;
detailsRoute.element = <CardOutlet />;
const entry = offlineReview ? route : initialDevice(params) ?? route;
const router = createMemoryRouter(offlineReview ? [inventoryRoute, { path: "*", element: <Inventory /> }] : routes, { initialEntries: [entry] });
enum Action {
  Add,
  Import,
  Export,
}
function Native({ action, clear }: { action?: Action; clear: () => void }) {
  useEffect(() => {
    if (action === undefined) return;
    const label = [t("devices.addDevice"), t("pages.importCsv"), t("devices.exportCsv")][action];
    const observer = new MutationObserver(attempt);
    function attempt() {
      const button = Array.from(
        document.querySelectorAll<HTMLButtonElement>(".header-actions button"),
      ).find((b) => b.textContent?.trim() === label);
      if (!button || button.disabled) return;
      observer.disconnect();
      clear();
      button.click();
    }
    observer.observe(document.body, { subtree: true, childList: true, attributes: true });
    attempt();
    return () => observer.disconnect();
  }, [action]);
  return <DevicesPage />;
}
function assistant() {
  document.querySelector<HTMLButtonElement>(".assistant-button")?.click();
}
function useIdentity() {
  return useSyncExternalStore(subscribeSession, sessionIdentityRevision);
}
function Root() {
  const key = useIdentity();
  return (
    <CompareHost key={key}>
      <Lab />
    </CompareHost>
  );
}
function Lab() {
  const [menu, setMenu] = useState(
    z.nativeEnum(MenuWidth).catch(MenuWidth.Full).parse(params.get("menu")),
  );
  const [view, setView] = useState(() => {
    const initial = z.nativeEnum(View).catch(View.Table).parse(params.get("view"));
    return offlineReview && initial === View.Current ? View.Table : initial;
  });
  const [scene, setScene] = useState(
    z.nativeEnum(Scene).catch(Scene.Fleet).parse(params.get("scene")),
  );
  const [fit, setFit] = useState(outer.innerWidth < width),
    [version, setVersion] = useState(0),
    [interval, setIntervalValue] = useState(Interval.Off);
  const [native, setNative] = useState<Action>(),
    [modal, setModal] = useState<Modal>(),
    [context, setContext] = useState<Row[]>([]);
  const [q, setQ] = useState(params.get("q") ?? ""),
    [quick, setQuick] = useState(Quick.All),
    [filters, setFilters] = useState(false);
  const [place, setPlace] = useState(""),
    [type, setType] = useState(""),
    [reg, setReg] = useState<DeviceStatus>(),
    [level, setLevel] = useState<Level>(),
    [fresh, setFresh] = useState<Fresh>();
  const [sort, setSort] = useState(Sort.Priority),
    [reverse, setReverse] = useState(false),
    [group, setGroup] = useState(false),
    [fold, setFold] = useState(new Set<string>());
  const [picked, setPicked] = useState(""),
    [selection, setSelection] = useState(new Set<string>()),
    [only, setOnly] = useState(false);
  const [away, setAway] = useState(router.state.location.pathname !== route);
  const scroll = useRef(0),
    list = useRef<HTMLDivElement>(null);
  const current = view === View.Current,
    cards = view === View.Cards,
    split = view === View.Split;
  const [started, setStarted] = useState(!current && !away);
  const [onCard, setOnCard] = useState(entry !== route);
  const [expanded, setExpanded] = useState(
    !current &&
      scene !== Scene.Small &&
      scene !== Scene.Empty &&
      scene !== Scene.Denied &&
      scene !== Scene.Error,
  );
  const simulated = [Scene.Error, Scene.Empty, Scene.Denied].includes(scene);
  const term = q.trim().toLowerCase(),
    searchIds = useDeviceSearch(term);
  const { base, state, rows, done, priority, limited } = usePark(
    version,
    started && (offlineReview || isAuthenticated()) && (expanded || !simulated),
    !expanded,
  );
  useEffect(
    () =>
      router.subscribe((s) => {
        if (offlineReview && s.location.pathname !== route) {
          const id = s.location.pathname.slice(route.length + 1);
          if (id) {
            setPicked(id);
            setView(View.Split);
          }
          void router.navigate(route, { replace: true });
          return;
        }
        setAway(s.location.pathname !== route);
        setOnCard(s.matches.some((m) => m.route.path === cardRoute));
        if (s.location.pathname === route && !current) setStarted(true);
      }),
    [current],
  );
  useEffect(() => {
    const resize = () => {
      const scale = fit ? Math.min(stage.clientWidth / width, stage.clientHeight / height) : 1;
      Object.assign(frame.style, {
        width: (fit ? width : stage.clientWidth) + "px",
        height: (fit ? height : stage.clientHeight) + "px",
        transform: "translate(-50%,-50%) scale(" + scale + ")",
      });
    };
    const observer = new ResizeObserver(resize);
    observer.observe(stage);
    resize();
    return () => observer.disconnect();
  }, [fit]);
  useEffect(() => {
    const url = new URL(outer.location.href);
    if (!onCard) {
      url.searchParams.delete("device");
      url.searchParams.delete("card");
      url.searchParams.delete("period");
    }
    url.searchParams.set("view", view);
    url.searchParams.set("scene", scene);
    url.searchParams.set("menu", menu);
    if (q) url.searchParams.set("q", q);
    else url.searchParams.delete("q");
    outer.history.replaceState(null, "", url);
  }, [view, scene, q, menu, onCard]);
  const total = expanded ? rows.length : Math.min(smallSize, rows.length);
  const complete = state === Load.Ready && done === total;
  useEffect(() => {
    if (!complete || current || away || !periods[interval] || modal !== undefined) return;
    const timer = window.setInterval(() => {
      if (!document.hidden) setVersion((n) => n + 1);
    }, periods[interval]);
    return () => window.clearInterval(timer);
  }, [interval, complete, current, away, modal]);
  const restoreList = React.useCallback((el: HTMLDivElement | null) => {
    list.current = el;
    if (el) el.scrollTop = scroll.current;
  }, []);
  function top() {
    scroll.current = 0;
    if (list.current) list.current.scrollTop = 0;
  }
  function clear() {
    setQ("");
    setQuick(Quick.All);
    setType("");
    setReg(undefined);
    setLevel(undefined);
    setFresh(undefined);
    setPlace("");
    setOnly(false);
    setFold(new Set());
    top();
  }
  function changeScene(next: Scene) {
    if (next === Scene.Fleet || next === Scene.Issues) setExpanded(true);
    clear();
    setSelection(new Set());
    setPicked("");
    setScene(next);
  }
  function changeView(next: View) {
    if (document.querySelector("dialog[open], [aria-modal=true]")) return;
    setModal(undefined);
    if (away) void router.navigate(route);
    if (next !== View.Current) {
      setStarted(true);
      if (scene === Scene.Fleet || scene === Scene.Issues) setExpanded(true);
    }
    setView(next);
    setNative(undefined);
  }
  function action(next: Action) {
    if (offlineReview) { outer.location.href = "/onboarding-review.html"; return; }
    changeView(View.Current);
    setNative(next);
  }
  function reload() {
    setVersion((n) => n + 1);
  }
  function ask(contextRows: Row[]) {
    setContext(contextRows);
    setModal(Modal.AI);
  }
  function pick(id: string) {
    if (group) setFold(new Set());
    setPicked(id);
    if (!split) changeView(View.Split);
    requestAnimationFrame(() =>
      document.getElementById("row-" + id)?.scrollIntoView({ block: "nearest" }),
    );
  }
  const source = sample(rows, scene);
  const matched = source.filter(
    (d) =>
      (searchIds?.has(d.id) ||
        [d.name, d.manufacturer, d.model, d.id].some(
          (v) => typeof v === "string" && v.toLowerCase().includes(term),
        )) &&
      (!place || place === d.place) &&
      (!type || type === d.type) &&
      (!reg || reg === d.status) &&
      (!level || level === d.risk?.level) &&
      (!fresh || fresh === d.fresh) &&
      (!only || selection.has(d.id)),
  );
  const shown = matched.filter((d) => d.flags[quick]).sort((a, b) => compare(a, b, sort, reverse));
  useEffect(() => {
    priority.current = [picked, ...shown.map((d) => d.id)];
  });
  const selected = rows.filter((d) => selection.has(d.id));
  const allSelected = !!shown.length && shown.every((d) => selection.has(d.id));
  function select(items: Row[], checked: boolean) {
    const next = new Set(selection);
    for (const d of items)
      if (checked) next.add(d.id);
      else next.delete(d.id);
    setSelection(next);
    if (!next.size) setOnly(false);
  }
  const grouped = cards || group;
  const groups = new Map<string, Row[]>();
  for (const d of shown) {
    const key = grouped ? (d.locationId ?? "") : "";
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key)!.push(d);
  }
  const visibleRows = grouped
    ? Array.from(groups).flatMap(([id, items]) => (fold.has(id) ? [] : items))
    : shown;
  const active = visibleRows.find((d) => d.id === picked) ?? visibleRows[0];
  function countFor(key: Quick) {
    if (
      (key === Quick.Critical && base?.criticalUnavailable) ||
      (key === Quick.Work && base?.workUnavailable)
    )
      return "—";
    const count = matched.filter((d) => d.flags[key]).length;
    const pending =
      !complete && ![Quick.All, Quick.Offline, Quick.Critical, Quick.Work].includes(key);
    return pending ? (count ? count + "+" : "…") : count;
  }
  const conditions: [string | undefined, () => void][] = [
    [place, () => setPlace("")],
    [type, () => setType("")],
    [reg && r.registration[reg], () => setReg(undefined)],
    [level && r.levels[level], () => setLevel(undefined)],
    [fresh && r.fresh[fresh], () => setFresh(undefined)],
    [only ? r.selectedOnly : "", () => setOnly(false)],
  ];
  const applied = conditions.filter(([v]) => v);
  const controls = !!applied.length || !!q || quick !== Quick.All;
  function dropdown<T extends string>(
    label: string,
    value: T | undefined,
    values: T[],
    name: (v: T) => string,
    change: (v: T | undefined) => void,
  ) {
    return (
      <label>
        {label}
        <select
          value={value ?? ""}
          onChange={(e) => {
            top();
            change(values.find((v) => v === e.target.value));
          }}
        >
          <option value="">{r.any}</option>
          {values.map((v) => (
            <option value={v} key={v}>
              {name(v)}
            </option>
          ))}
        </select>
      </label>
    );
  }
  function check(d: Row) {
    return (
      <input
        aria-label={r.select + " " + d.name}
        type="checkbox"
        checked={selection.has(d.id)}
        onChange={(e) => select([d], e.target.checked)}
      />
    );
  }
  function line(d: Row) {
    const url = route + "/" + d.id,
      focus = split && active === d;
    return cards ? (
      <article key={d.id} className="dr-card" data-selected={selection.has(d.id)}>
        <div className="dr-line">
          <span className="dr-icon">
            <DeviceIcon type={typeName(d.type)} />
          </span>
          <div>
            <Link to={url}>{d.name}</Link>
            <small>
              {typeName(d.type)} · {r.registration[d.status]}
            </small>
          </div>
          <i />
          {check(d)}
        </div>
        <Signal row={d} />
        <div className="dr-line">
          <Link to={url + "?tab=" + Tab.Alerts}>
            {r.alarm} · <Alarm row={d} />
          </Link>
          <i />
          <button title={r.focus} aria-label={r.focus + " " + d.name} onClick={() => pick(d.id)}>
            <PanelRight />
          </button>
        </div>
        <div>
          {r.risk} · <Risk row={d} />
        </div>
        {d.job && <Work row={d} />}
      </article>
    ) : (
      <div
        id={"row-" + d.id}
        className="dr-row"
        key={d.id}
        data-selected={selection.has(d.id)}
        data-focus={focus}
        onClick={(e) => {
          if (split && e.target instanceof Element && !e.target.closest("a,input,button"))
            pick(d.id);
        }}
      >
        {check(d)}
        <div>
          {split ? (
            <button className="dr-name" onClick={() => pick(d.id)}>
              {d.name}
            </button>
          ) : (
            <Link to={url}>{d.name}</Link>
          )}
          {split && (
            <small>
              {typeName(d.type)} · {d.place}
            </small>
          )}
        </div>
        {!split && <span>{typeName(d.type)}</span>}
        {!split && <span>{d.place}</span>}
        <span>{r.registration[d.status]}</span>
        <Link to={url + "?tab=" + Tab.Telemetry}>
          <Signal row={d} />
        </Link>
        <Link to={url + "?tab=" + Tab.Alerts}>
          <Alarm row={d} />
        </Link>
        <Link to={url + "?tab=" + Tab.Analytics}>
          <Risk row={d} />
        </Link>
        {!split && (
          <Link to={url + "?tab=" + Tab.Maintenance}>
            <Work row={d} />
          </Link>
        )}
        {split ? (
          <Link aria-label={r.details + " " + d.name} to={url}>
            <ArrowUpRight />
          </Link>
        ) : (
          <button aria-label={r.focus + " " + d.name} title={r.focus} onClick={() => pick(d.id)}>
            <PanelRight />
          </button>
        )}
      </div>
    );
  }
  function order(field: Sort) {
    setReverse(field === sort ? !reverse : false);
    setSort(field);
    top();
  }
  function head(label: string, field: Sort) {
    return (
      <button onClick={() => order(field)}>
        {label}
        {field === sort && (reverse !== [Sort.Name, Sort.Place].includes(field) ? " ↑" : " ↓")}
      </button>
    );
  }
  const empty = scene === Scene.Empty || (state === Load.Ready && !rows.length);
  const denied = scene === Scene.Denied || (!simulated && state === Load.Denied),
    failed = scene === Scene.Error || (!simulated && state === Load.Error);
  const toolbar = createPortal(
    <>
      <strong>{offlineReview ? r.offlineReview : r.review}</strong>
      {Object.values(View).filter((v) => !offlineReview || v !== View.Current).map((v) => (
        <button key={v} aria-pressed={!away && v === view} onClick={() => changeView(v)}>
          {r.views[v]}
        </button>
      ))}
      {away && <button onClick={() => changeView(view)}>{r.back}</button>}
      {!current && !away && (
        <select
          aria-label={r.review}
          value={scene}
          onChange={(e) => changeScene(z.nativeEnum(Scene).parse(e.target.value))}
        >
          {Object.values(Scene).map((v) => (
            <option value={v} key={v}>
              {r.scene[v]}
            </option>
          ))}
        </select>
      )}
      <label>
        <input type="checkbox" checked={fit} onChange={(e) => setFit(e.target.checked)} />
        {r.fit}
      </label>
      <button onClick={() => setModal(Modal.Guide)}>{r.about}</button>
      {!offlineReview && <a href={route}>{r.live}</a>}
    </>,
    bar,
  );
  const ui = current ? (
    <Native action={native} clear={() => setNative(undefined)} />
  ) : (
    <section className="dr" data-split={split}>
      <ReviewMenu
        width={menu}
        onToggle={() => setMenu(menu === MenuWidth.Full ? MenuWidth.Compact : MenuWidth.Full)}
      />
      <header className="dr-line">
        <h1>{r.title}</h1>
        <i />
        {!simulated && (
          <button
            onClick={reload}
            disabled={state === Load.Loading}
            title={r.reload}
            aria-label={r.reload}
          >
            <RefreshCw />
          </button>
        )}
        {!denied && !empty && !failed && (
          <details className="dr-more">
            <summary aria-label={r.more} title={r.more}>
              <Ellipsis />
            </summary>
            <div className="dr-stack">
              {!offlineReview && <button onClick={() => action(Action.Import)}>{r.import}</button>}
              {!offlineReview && <button onClick={() => action(Action.Export)}>{r.export}</button>}
              {!offlineReview && <Link to="/devices/deletions">{r.deleted}</Link>}
              <label>
                {r.refresh}
                <select
                  value={interval}
                  onChange={(e) => setIntervalValue(z.nativeEnum(Interval).parse(e.target.value))}
                >
                  {Object.values(Interval).map((v) => (
                    <option key={v} value={v}>
                      {r.intervals[v]}
                    </option>
                  ))}
                </select>
              </label>
            </div>
          </details>
        )}
        {!empty && !denied && !failed && (
          <button className="dr-primary" onClick={() => action(Action.Add)}>
            <Plus />
            {r.add}
          </button>
        )}
      </header>
      {denied || failed || empty || !base || state === Load.Loading ? (
        <div className="dr-blank">
          <Inbox />
          <h2>
            {denied
              ? r.denied
              : failed
                ? r.error
                : empty
                  ? r.emptyTitle
                  : limited
                    ? r.pause
                    : r.loading}
          </h2>
          {denied ? (
            <p>{r.deniedText}</p>
          ) : failed ? (
            <button
              onClick={() => {
                changeScene(Scene.Fleet);
                reload();
              }}
            >
              {r.retry}
            </button>
          ) : (
            empty && (
              <>
                <p>{r.emptyText}</p>
                <div className="dr-steps">
                  {[r.step1, r.step2, r.step3, r.step4].map((s, i) => (
                    <span key={s}>
                      {i + 1} · {s}
                    </span>
                  ))}
                </div>
                <div className="dr-line">
                  <button className="dr-primary" onClick={() => action(Action.Add)}>
                    {r.connect}
                  </button>
                  {!offlineReview && <button onClick={() => action(Action.Import)}>{r.import}</button>}
                </div>
                <div className="dr-line">
                  <button onClick={assistant}>{r.ai}</button>
                  <a target="_top" href="/first-visit.html">
                    {r.demo} ↗
                  </a>
                </div>
              </>
            )
          )}
          {scene !== Scene.Fleet && (
            <button onClick={() => changeScene(Scene.Fleet)}>{r.allFleet}</button>
          )}
        </div>
      ) : (
        <>
          <nav className="dr-quick">
            {Object.values(Quick).map((k) => (
              <button
                key={k}
                aria-pressed={k === quick}
                onClick={() => {
                  setQuick(quick === k ? Quick.All : k);
                  top();
                }}
              >
                {r.quick[k]} <b>{countFor(k)}</b>
              </button>
            ))}
          </nav>
          <div className="dr-line dr-tools">
            <label className="dr-search">
              <Search />
              <input
                type="search"
                placeholder={r.search}
                aria-label={r.search}
                value={q}
                onChange={(e) => {
                  setQ(e.target.value);
                  top();
                }}
              />
            </label>
            <button aria-expanded={filters} onClick={() => setFilters(!filters)}>
              <SlidersHorizontal />
              {r.filters}
              {!!applied.length && " · " + applied.length}
            </button>
            {!cards && (
              <button
                aria-pressed={group}
                onClick={() => {
                  setGroup(!group);
                  setFold(new Set());
                  top();
                }}
              >
                {r.group}
              </button>
            )}
            {grouped && (
              <button onClick={() => setFold(fold.size ? new Set() : new Set(groups.keys()))}>
                {fold.size ? r.expand : r.collapse}
              </button>
            )}
            <i />
            <select
              aria-label={r.sort}
              value={sort}
              onChange={(e) => order(z.nativeEnum(Sort).parse(e.target.value))}
            >
              {Object.values(Sort).map((v) => (
                <option key={v} value={v}>
                  {r.sorts[v]}
                </option>
              ))}
            </select>
            <button
              title={r.order}
              aria-label={r.order}
              aria-pressed={reverse}
              onClick={() => order(sort)}
            >
              <ArrowUpDown />
            </button>
            <div className="dr-line dr-switch">
              {([View.Cards, View.Table, View.Split] as const).map((v) => (
                <button
                  key={v}
                  title={r.views[v]}
                  aria-label={r.views[v]}
                  aria-pressed={view === v}
                  onClick={() => changeView(v)}
                >
                  {v === View.Cards ? <LayoutGrid /> : v === View.Table ? <List /> : <PanelRight />}
                </button>
              ))}
            </div>
          </div>
          {filters && (
            <div className="dr-line dr-filters">
              {dropdown(
                r.place,
                place,
                [...new Set(source.map((d) => d.place))].sort(),
                (v) => v,
                (v) => setPlace(v ?? ""),
              )}
              {dropdown(
                r.type,
                type,
                [...new Set(source.map((d) => d.type))].sort(),
                typeName,
                (v) => setType(v ?? ""),
              )}
              {dropdown(r.reg, reg, Object.values(DeviceStatus), (v) => r.registration[v], setReg)}
              {dropdown(
                r.signal,
                fresh,
                Object.values(Fresh).filter((v) => v !== Fresh.Pending),
                (v) => r.fresh[v],
                setFresh,
              )}
              {dropdown(r.risk, level, Object.values(Level), (v) => r.levels[v], setLevel)}
            </div>
          )}
          <div className="dr-line dr-summary">
            <label>
              <input
                aria-label={r.selectAll}
                type="checkbox"
                checked={allSelected}
                disabled={!shown.length}
                onChange={(e) => select(shown, e.target.checked)}
              />
              {r.found} {shown.length} {r.of} {source.length}
            </label>
            {applied.map(([name, remove], idx) => (
              <button key={idx} onClick={remove}>
                {name}
                <X />
              </button>
            ))}
            {controls && <button onClick={clear}>{r.reset}</button>}
            <i />
            {base.partial && <span>{r.partial}</span>}
            {term && searchIds === undefined && <span>{r.searching}</span>}
            {term && searchIds === null && <span>{r.notSearched}</span>}
            {!complete && <span className="dr-progress">{limited ? r.pause : r.preliminary}</span>}
            <span>
              {complete
                ? r.snapshot + " · " + stamp(base.at)
                : r.progress + " " + done + " / " + total}
            </span>
          </div>
          {!!selected.length && (
            <div className="dr-line dr-selection">
              <b>
                {r.selected} · {selected.length}
              </b>
              {selected.some((d) => !shown.includes(d)) && (
                <small>
                  {r.hidden} · {selected.filter((d) => !shown.includes(d)).length}
                </small>
              )}
              <button
                aria-pressed={only}
                onClick={() => {
                  clear();
                  setOnly(!only);
                }}
              >
                {r.selectedOnly}
              </button>
              <i />
              <CompareActions selection={selected} />
              <button onClick={() => ask(selected)}>{r.ai}</button>
              <button
                onClick={() => {
                  setContext(selected);
                  setModal(Modal.Batch);
                }}
              >
                {r.preview}
              </button>
              <button onClick={() => select(selected, false)}>{r.clear}</button>
            </div>
          )}
          {!shown.length ? (
            <div className="dr-blank">
              <h2>{controls ? r.noMatch : r.noIssues}</h2>
              {controls && <p>{r.noMatchText}</p>}
              <button onClick={() => (controls ? clear() : changeScene(Scene.Fleet))}>
                {controls ? r.reset : r.allFleet}
              </button>
            </div>
          ) : (
            <div className="dr-body">
              <div
                className={cards ? "dr-list dr-rooms" : "dr-list"}
                ref={restoreList}
                onScroll={(e) => (scroll.current = e.currentTarget.scrollTop)}
              >
                {!cards && (
                  <div className="dr-row dr-head">
                    <span />
                    {head(r.device, Sort.Name)}
                    {!split && <span>{r.type}</span>}
                    {!split && head(r.place, Sort.Place)}
                    <span>{r.reg}</span>
                    {head(r.signal, Sort.Latest)}
                    {head(r.alarm, Sort.Alerts)}
                    {head(r.risk, Sort.Risk)}
                    {!split && <span>{r.work}</span>}
                    <span />
                  </div>
                )}
                {Array.from(groups, ([id, items]) => (
                  <section key={id}>
                    {grouped && (
                      <button
                        className="dr-group"
                        aria-expanded={!fold.has(id)}
                        onClick={() => {
                          const next = new Set(fold);
                          if (next.has(id)) next.delete(id);
                          else next.add(id);
                          setFold(next);
                        }}
                      >
                        {fold.has(id) ? <ChevronRight /> : <ChevronDown />}
                        {items[0].place} <small>{items.length}</small>
                      </button>
                    )}
                    {(!grouped || !fold.has(id)) && (
                      <div className={cards ? "dr-grid" : ""}>{items.map(line)}</div>
                    )}
                  </section>
                ))}
              </div>
              {split && active && (
                <Detail
                  key={active.id}
                  row={active}
                  rows={visibleRows}
                  pick={pick}
                  ask={() => ask([active])}
                />
              )}
            </div>
          )}
        </>
      )}
    </section>
  );
  return (
    <>
      {!onCard && toolbar}
      <Slot.Provider value={ui}>
        <cardSlot.Provider
          value={
            <CardPage
              fit={fit}
              setFit={setFit}
              menu={
                <ReviewMenu
                  width={menu}
                  onToggle={() =>
                    setMenu(menu === MenuWidth.Full ? MenuWidth.Compact : MenuWidth.Full)
                  }
                />
              }
            />
          }
        >
          <RouterProvider router={router} />
        </cardSlot.Provider>
      </Slot.Provider>
      {modal !== undefined && (
        <ReviewDialog
          kind={modal}
          rows={context}
          locations={base?.locations ?? new Map()}
          close={() => setModal(undefined)}
          assistant={assistant}
        />
      )}
    </>
  );
}
const app = createRoot(document.getElementById("root")!);
void languageReady.then(() => app.render(<Root />));
if (import.meta.hot)
  import.meta.hot.dispose(() => {
    app.unmount();
    router.dispose();
  });
