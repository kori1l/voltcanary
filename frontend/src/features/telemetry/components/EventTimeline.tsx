import i18n from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { TelemetryEvent } from "../model/telemetry.types";
import { useState } from "react";
import { formatShortDateTime } from "../model/telemetry.utils";

export function EventTimeline({
  events,
  selectedEventId,
  onSelectEvent,
  incompleteEvidence = false,
}: {
  events: TelemetryEvent[];
  selectedEventId?: string | null;
  onSelectEvent: (eventId: string) => void;
  incompleteEvidence?: boolean;
}) {
  const { t } = useTranslation();
  const scope = events.map((event) => `${event.id}:${event.timestamp}`).join("|");
  const [position, setPosition] = useState({ scope, offset: 0 });
  const offset = position.scope === scope ? position.offset : 0;
  return (
    <section className="telemetry-timeline">
      <div className="section-header">
        <div>
          <h2>{t("features.eventTimeline")}</h2>
          <p>
            {events.length > 0
              ? t("features.valueLoadedEventsInSelectedRange", { value0: events.length })
              : incompleteEvidence
                ? t("features.noRecordedEventsLoaded")
                : t("features.noThresholdOrStaleDataEvents")}
          </p>
          {incompleteEvidence ? (
            <p>{t("features.envelopeRangesDoNotEnumerateExactThresholdTransitionsOrTheir")}</p>
          ) : null}
        </div>
      </div>
      {events.length > 0 ? (
        <ol>
          {events.slice(offset, offset + 7).map((event) => (
            <li key={event.id}>
              <button
                className={`timeline-event timeline-event-${event.severity}${selectedEventId === event.id ? " timeline-event-selected" : ""}`}
                type="button"
                onClick={() => onSelectEvent(event.id)}
              >
                <span>{formatShortDateTime(event.timestamp)}</span>
                <strong>{event.title}</strong>
                <em>
                  {event.value !== undefined
                    ? event.value.toLocaleString(i18n.resolvedLanguage, {
                        maximumFractionDigits: 1,
                      })
                    : "-"}
                </em>
                <small>{event.metricKey ?? t("maintenance.device")}</small>
              </button>
            </li>
          ))}
        </ol>
      ) : (
        <div className="empty-state">
          <strong>
            {incompleteEvidence
              ? t("features.noRecordedEventsLoaded2")
              : t("features.noEventsInSelectedRange")}
          </strong>
          <span>
            {incompleteEvidence
              ? t("features.envelopeExtremaRemainReadableAbsenceOfRecordedEventsDoesNot")
              : t("features.chartsStillShowRawTelemetryButNoThresholdOrStale")}
          </span>
        </div>
      )}
      {events.length > 7 ? (
        <div className="action-row">
          <button
            type="button"
            className="ghost-button"
            disabled={!offset}
            onClick={() => setPosition({ scope, offset: Math.max(0, offset - 7) })}
          >
            {t("features.previousEvents")}
          </button>
          <span>
            <Trans
              i18nKey="features.eventsOfLoadedEvents"
              values={{
                value0: offset + 1,
                value1: Math.min(offset + 7, events.length),
                value2: events.length,
              }}
            />
          </span>
          <button
            type="button"
            className="ghost-button"
            disabled={offset + 7 >= events.length}
            onClick={() => setPosition({ scope, offset: offset + 7 })}
          >
            {t("features.nextEvents")}
          </button>
        </div>
      ) : null}
    </section>
  );
}
