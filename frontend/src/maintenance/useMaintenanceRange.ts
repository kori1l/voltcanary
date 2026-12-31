import type { useConsoleQuery } from "../app/useConsoleQuery";
import { addDays, daySpan, parseDateInput, startOfDay, startOfWeek } from "./calendarPresentation";
import { maintenanceCalendarPolicy } from "./maintenanceContract";

/** The calendar interval in the page address. A change returns to the first page of operations. */
export function useMaintenanceRange(query: ReturnType<typeof useConsoleQuery>) {
  const firstDay = startOfWeek(startOfDay(new Date()));
  const [rangeStart, setRangeStart] = query.dateState("from", firstDay);
  const [rangeEnd, setRangeEnd] = query.dateState(
    "to",
    addDays(firstDay, maintenanceCalendarPolicy.daysPerWeek),
  );
  const rangeDayCount = daySpan(rangeStart, rangeEnd);

  function shiftRange(direction: -1 | 1) {
    query.update({ offset: null });
    const span = Math.max(1, rangeDayCount);
    setRangeStart(addDays(rangeStart, span * direction));
    setRangeEnd(addDays(rangeEnd, span * direction));
  }

  function setTodayRange() {
    query.update({ offset: null });
    const span = Math.max(1, rangeDayCount);
    const start = startOfDay(new Date());
    setRangeStart(start);
    setRangeEnd(addDays(start, span));
  }

  function setStartFromInput(value: string) {
    query.update({ offset: null });
    const nextStart = parseDateInput(value);
    if (!nextStart) return;
    setRangeStart(nextStart);
    if (rangeEnd <= nextStart) {
      setRangeEnd(addDays(nextStart, 1));
    }
  }

  function setEndFromInput(value: string) {
    query.update({ offset: null });
    const inclusiveEnd = parseDateInput(value);
    if (!inclusiveEnd) return;
    const nextEnd = addDays(inclusiveEnd, 1);
    if (nextEnd > rangeStart) {
      setRangeEnd(nextEnd);
    }
  }

  return {
    rangeStart,
    rangeEnd,
    rangeDayCount,
    shiftRange,
    setTodayRange,
    setStartFromInput,
    setEndFromInput,
  };
}
