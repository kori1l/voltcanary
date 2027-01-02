import { activeLanguage } from "../i18n";
import { formatShortTime } from "../shared/shortTime";

export interface ChartTimeRange {
  from: string;
  to: string;
}
const TWO_LINE_LABEL_SPAN_MS = 24 * 60 * 60 * 1000;

function bounds(range?: ChartTimeRange | null) {
  if (!range) return null;
  const from = Date.parse(range.from),
    to = Date.parse(range.to);
  return Number.isFinite(from) && Number.isFinite(to) && from < to ? { from, to } : null;
}

/** Ticks at the start, in the middle and at the end of the range. */
export function timeRangeTicks(
  range: ChartTimeRange | null | undefined,
  left: number,
  right: number,
) {
  const span = bounds(range);
  if (!span) return [];
  return [
    { timestamp: new Date(span.from).toISOString(), x: left },
    {
      timestamp: new Date(span.from + (span.to - span.from) / 2).toISOString(),
      x: left + (right - left) / 2,
    },
    { timestamp: new Date(span.to).toISOString(), x: right },
  ];
}

/** Label lines of a tick: the time, with the date above it when the range covers a day or more. */
export function timeTickLabel(range: ChartTimeRange | null | undefined, timestamp: string) {
  const span = bounds(range);
  if (!span || span.to - span.from < TWO_LINE_LABEL_SPAN_MS) return [formatShortTime(timestamp)];
  const value = new Date(timestamp);
  return [
    value.toLocaleDateString(activeLanguage(), { month: "short", day: "numeric" }),
    value.toLocaleTimeString(activeLanguage(), { hour: "numeric", minute: "2-digit" }),
  ];
}
