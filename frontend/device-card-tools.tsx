import {
  CalendarDays,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Download,
  RotateCcw,
} from "lucide-react";
import { useId, useRef, useState } from "react";
import { toDateTimeLocalValue } from "./src/devices/details/deviceDetailsFormatting";
import { Span, durations } from "./device-card-model";
import t from "./device-card-tabs.ru.json";
import r from "./device-card.ru.json";

export function download(text: string, name: string) {
  const url = URL.createObjectURL(new Blob([text], { type: "text/plain;charset=utf-8" }));
  const a = document.createElement("a");
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 0);
}
type Row = (string | number | null | undefined)[];
function cell(value: Row[number]) {
  const raw = String(value ?? "");
  const safe = typeof value === "string" && /^\s*[=+@-]/.test(raw) ? "'" + raw : raw;
  return '"' + safe.replaceAll('"', '""') + '"';
}
export function Csv({ head, rows, name }: { head: Row; rows: Row[]; name: string }) {
  return (
    <button
      disabled={!rows.length}
      onClick={() =>
        download(
          "\uFEFF" + [head, ...rows].map((row) => row.map(cell).join(";")).join("\r\n"),
          name + ".csv",
        )
      }
    >
      <Download />
      {t.csv}
    </button>
  );
}
export function Clear({ onClick, enabled }: { onClick: () => void; enabled: boolean }) {
  return (
    <button className="dc-clear" disabled={!enabled} onClick={onClick}>
      <RotateCcw />
      {t.clear}
    </button>
  );
}
export function inDates(value: string, start: string, end: string) {
  if (!start && !end) return true;
  if (!Number.isFinite(Date.parse(value))) return false;
  const day = toDateTimeLocalValue(new Date(value)).split("T")[0];
  return (!start || day >= start) && (!end || day <= end);
}
const weekDays = 7,
  rollingMonthDays = 30;
const localDay = (value: Date) => toDateTimeLocalValue(value).split("T")[0];
const displayDay = (value: string) => value.split("-").reverse().join(".");

export function Dates({
  title,
  start,
  end,
  onStart,
  onEnd,
}: {
  title: string;
  start: string;
  end: string;
  onStart: (v: string) => void;
  onEnd: (v: string) => void;
}) {
  const popupId = useId(),
    popup = useRef<HTMLDivElement>(null);
  const [from, setFrom] = useState(start),
    [to, setTo] = useState(end);
  const invalid = !!(from && to && from > to);
  const commit = (a: string, b: string) => {
    onStart(a);
    onEnd(b);
    popup.current?.hidePopover();
  };
  const recent = (days: number) => {
    const today = new Date(),
      first = new Date(today);
    first.setDate(first.getDate() - days + 1);
    commit(localDay(first), localDay(today));
  };
  const caption =
    start && end
      ? start === end
        ? displayDay(start)
        : displayDay(start) + " — " + displayDay(end)
      : start
        ? t.from + " " + displayDay(start)
        : end
          ? t.to + " " + displayDay(end)
          : title;
  return (
    <>
      <button
        popoverTarget={popupId}
        className="dc-period-trigger"
        data-active={!!(start || end)}
        title={title}
        onClick={() => {
          setFrom(start);
          setTo(end);
        }}
      >
        <CalendarDays />
        {caption}
        <ChevronDown />
      </button>
      <div
        popover="auto"
        id={popupId}
        ref={popup}
        className="dc-period-menu"
        role="dialog"
        aria-label={title}
      >
        <b>{title}</b>
        <div className="dc-inline dc-quick-days">
          <button onClick={() => recent(1)}>{t.today}</button>
          <button onClick={() => recent(weekDays)}>{t.lastWeek}</button>
          <button onClick={() => recent(rollingMonthDays)}>{t.lastMonth}</button>
        </div>
        <div className="dc-inline dc-dates">
          <label>
            {t.from}
            <input
              autoFocus
              type="date"
              max={to}
              value={from}
              onChange={(e) => setFrom(e.target.value)}
            />
          </label>
          <label>
            {t.to}
            <input type="date" min={from} value={to} onChange={(e) => setTo(e.target.value)} />
          </label>
        </div>
        {invalid && <small role="alert">{t.wrongOrder}</small>}
        <div className="dc-inline">
          <button className="dc-clear" onClick={() => commit("", "")}>
            {t.anyDate}
          </button>
          <i />
          <button className="dc-primary" disabled={invalid} onClick={() => commit(from, to)}>
            {t.apply}
          </button>
        </div>
      </div>
    </>
  );
}
export type WindowRange = { from: number; to: number };
export function TimeTools({
  from,
  to,
  apply,
}: {
  from: number;
  to: number;
  apply: (v: WindowRange) => void;
}) {
  const [open, setOpen] = useState(false),
    [start, setStart] = useState(""),
    [end, setEnd] = useState("");
  const a = start === toDateTimeLocalValue(new Date(from)) ? from : Date.parse(start),
    b = end === toDateTimeLocalValue(new Date(to)) ? to : Date.parse(end),
    duration = to - from;
  const valid = a < b && b - a <= durations[Span.Week];
  return (
    <div
      className="dc-interval"
      onKeyDown={(e) => {
        if (e.key === "Escape") setOpen(false);
      }}
      onBlur={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget)) setOpen(false);
      }}
    >
      <button
        title={t.before}
        aria-label={t.before}
        onClick={() => {
          setOpen(false);
          apply({ from: from - duration, to: from });
        }}
      >
        <ChevronLeft />
      </button>
      <button
        aria-expanded={open}
        onClick={() => {
          setStart(toDateTimeLocalValue(new Date(from)));
          setEnd(toDateTimeLocalValue(new Date(to)));
          setOpen(!open);
        }}
      >
        <CalendarDays />
        {t.custom}
      </button>
      <button
        title={t.after}
        aria-label={t.after}
        disabled={to >= Date.now()}
        onClick={() => {
          setOpen(false);
          const next = Math.min(Date.now(), to + duration);
          apply({ from: next - duration, to: next });
        }}
      >
        <ChevronRight />
      </button>
      {open && (
        <div className="dc-popover dc-panel">
          <h3>{r.range}</h3>
          <label>
            {t.from}
            <input
              type="datetime-local"
              step={1}
              value={start}
              onChange={(e) => setStart(e.target.value)}
            />
          </label>
          <label>
            {t.to}
            <input
              type="datetime-local"
              step={1}
              value={end}
              onChange={(e) => setEnd(e.target.value)}
            />
          </label>
          {!valid && <small role="alert">{t.badRange}</small>}
          <div className="dc-inline">
            <button onClick={() => setOpen(false)}>{r.cancel}</button>
            <button
              disabled={!valid}
              className="dc-primary"
              onClick={() => {
                apply({ from: a, to: b });
                setOpen(false);
              }}
            >
              {t.apply}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
