import { t as translate, t, type MessageKey } from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useRef, useState } from "react";
import { sessionIdentityRevision } from "../api/client";
import {
  exportAssistantTrace,
  getAssistantTrace,
  type AssistantTraceEvent,
} from "./assistantTraceApi";
import { AssistantProgress, type AssistantPhase } from "./AssistantProgress";

const stages: Partial<Record<string, MessageKey>> = {
  TURN: "aiAgent.preparingResponse",
  CONTEXT: "aiAgent.selectingContext",
  CONTEXT_READ: "aiAgent.readingContext",
  CAPABILITIES: "aiAgent.availableDataAndWidgets",
  MODEL_CALL: "aiAgent.callingModel",
  PROVIDER_RESPONSE: "aiAgent.providerResponseReceived",
  PARSING: "aiAgent.checkingResponseFormat",
  CANDIDATE: "aiAgent.proposedVersion",
  SANITIZATION: "aiAgent.checkingFields",
  COMPILATION: "aiAgent.preparingDashboard",
  DEVICE_COMPILATION: "aiAgent.preparingDevice",
  VALIDATION: "aiAgent.validatingPlan",
  REPAIR: "aiAgent.repairingVersion",
  REVIEW: "aiAgent.savingReview",
  MODEL_RUN: "aiAgent.recordingModelCall",
  EXECUTION: "aiAgent.executingPlan",
  TOOL_EXECUTION: "aiAgent.executingAction",
  RECONCILIATION: "aiAgent.checkingOutcome",
  CAPTURE: "aiAgent.diagnosticCompleteness",
};
/** Consultations carry their state in the event code instead of the event status. */
const CONSULTATION_STAGE = "CONSULTATION";
const statuses: Partial<Record<string, MessageKey>> = {
  STARTED: "aiAgent.started",
  SUCCEEDED: "aiAgent.completed",
  FAILED: "aiAgent.error",
  UNKNOWN: "aiAgent.outcomeUnknown",
  RECEIVED: "aiAgent.received",
  OBSERVED: "aiAgent.recorded",
};
const consultationStatuses: Partial<Record<string, MessageKey>> = {
  WAITING_USER: "aiAgent.waitingForAnAnswer",
  SUCCEEDED: "aiAgent.completed",
  FAILED: "aiAgent.error",
  CANCELLED: "aiAgent.cancelled",
  STALE: "aiAgent.dataChanged",
  EXPIRED: "aiAgent.timedOut",
};
function traceLabel(event: AssistantTraceEvent) {
  if (event.stage === CONSULTATION_STAGE)
    return t("aiAgent.consultationValue", {
      value0: t(consultationStatuses[event.code ?? ""] ?? "aiAgent.statusUpdated"),
    });
  const stage = stages[event.stage],
    status = statuses[event.status];
  return t("aiAgent.stageStatus", {
    stage: stage ? t(stage) : event.stage,
    status: status ? t(status) : event.status,
  });
}
export function AssistantTraceProgress({
  conversationId,
  turnId,
  phase,
}: {
  conversationId: string;
  turnId: string | null;
  phase: AssistantPhase;
}) {
  useTranslation();
  const [observed, setObserved] = useState<AssistantTraceEvent>();
  useEffect(() => {
    let active = true;
    const actor = sessionIdentityRevision();
    setObserved(undefined);
    if (!turnId) return;
    const load = async () => {
      try {
        const events = await getAssistantTrace(conversationId, turnId),
          last = events[events.length - 1];
        if (active && actor === sessionIdentityRevision() && last) setObserved(last);
      } catch {
        /* Missing diagnostics never imply a completed stage. */
      }
    };
    void load();
    const timer = window.setInterval(() => void load(), 2500);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [conversationId, turnId]);
  return (
    <AssistantProgress phase={phase} observedText={observed ? traceLabel(observed) : undefined} />
  );
}
export function AssistantTurnTrace({
  conversationId,
  turnId,
  pending = false,
}: {
  conversationId: string;
  turnId: string;
  pending?: boolean;
}) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false),
    [events, setEvents] = useState<AssistantTraceEvent[]>([]),
    [error, setError] = useState<string | null>(null),
    [exporting, setExporting] = useState(false);
  const generation = useRef(0);
  useEffect(() => {
    const version = ++generation.current,
      actor = sessionIdentityRevision();
    let disposed = false;
    if (!open) {
      setEvents([]);
      return;
    }
    const active = () =>
      !disposed && version === generation.current && actor === sessionIdentityRevision();
    const load = async () => {
      try {
        const next = await getAssistantTrace(conversationId, turnId);
        if (active()) {
          setEvents(next);
          setError(null);
        }
      } catch (failure) {
        if (active())
          setError(
            failure instanceof Error
              ? failure.message
              : translate("aiAgent.diagnosticsUnavailable"),
          );
      }
    };
    void load();
    const timer = pending ? window.setInterval(() => void load(), 2500) : undefined;
    return () => {
      disposed = true;
      if (timer) window.clearInterval(timer);
    };
  }, [conversationId, turnId, open, pending]);
  async function download() {
    const actor = sessionIdentityRevision();
    setExporting(true);
    try {
      await exportAssistantTrace(conversationId, turnId);
    } catch (failure) {
      if (actor === sessionIdentityRevision())
        setError(failure instanceof Error ? failure.message : t("aiAgent.exportUnavailable"));
    } finally {
      if (actor === sessionIdentityRevision()) setExporting(false);
    }
  }
  return (
    <details
      open={open}
      onToggle={(event) => setOpen(event.currentTarget.open)}
      className="assistant-turn-trace"
    >
      <summary>{t("aiAgent.requestStages")}</summary>
      {error ? <p role="alert">{error}</p> : null}
      {open ? (
        <>
          <ol aria-label={t("aiAgent.recordedRequestStages")}>
            {events.map((event) => (
              <li key={event.id}>
                <span>{traceLabel(event)}</span>
                {event.durationMs != null ? (
                  <small>
                    <Trans i18nKey="aiAgent.ms2" values={{ value0: event.durationMs }} />
                  </small>
                ) : null}
                {event.code ? <code> {event.code}</code> : null}
                {event.truncated ? <small>{t("aiAgent.detailsTruncated")}</small> : null}
                <details>
                  <summary>{t("aiAgent.technicalDetails")}</summary>
                  <pre>
                    {JSON.stringify(
                      {
                        sequence: event.sequence,
                        attemptId: event.attemptId,
                        reviewId: event.reviewId,
                        actionId: event.actionId,
                        modelRunId: event.modelRunId,
                        ...event.details,
                      },
                      null,
                      2,
                    )}
                  </pre>
                </details>
              </li>
            ))}
          </ol>
          {!events.length && !error ? (
            <p>{t("aiAgent.noStagesRecordedYetOlderConversationsDoNotIncludeThese")}</p>
          ) : null}
          <button
            type="button"
            disabled={exporting || !events.length}
            onClick={() => void download()}
          >
            {t("aiAgent.exportDiagnostics")}
          </button>
        </>
      ) : null}
    </details>
  );
}
