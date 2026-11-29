import { cancellableConsultationStatuses } from "./assistantStates";
import type { MessageKey } from "../i18n";
import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import {
  cancelAssistantConsultation,
  listAssistantConsultations,
  type AssistantConsultation,
} from "./conversationApi";

const labels: Record<AssistantConsultation["status"], MessageKey> = {
  QUEUED: "aiAgent.queued",
  RUNNING: "aiAgent.running",
  WAITING_DATA: "aiAgent.waitingForData",
  WAITING_CHILD: "aiAgent.waitingForTheChildTask",
  WAITING_USER: "aiAgent.waitingForAnAnswer",
  SUCCEEDED: "aiAgent.completed",
  FAILED: "aiAgent.error",
  CANCELLED: "aiAgent.cancelled",
  STALE: "aiAgent.dataChanged",
  EXPIRED: "aiAgent.timedOut",
};

export function AssistantConsultations({ planId, revision }: { planId: string; revision: number }) {
  const { t } = useTranslation();
  const [result, setResult] = useState<{
    revision: number;
    items: AssistantConsultation[];
    error?: boolean;
  }>();
  const [pending, setPending] = useState(false);
  const [cancelError, setCancelError] = useState(false);
  const [retry, setRetry] = useState<{ id: string; revision: number; key: string }>();

  useEffect(() => {
    let active = true;
    void listAssistantConsultations(planId)
      .then((items) => {
        if (active) setResult({ revision, items });
      })
      .catch(() => {
        if (active) setResult({ revision, items: [], error: true });
      });
    return () => {
      active = false;
    };
  }, [planId, revision]);

  async function cancel(task: AssistantConsultation) {
    const key =
      retry?.id === task.id && retry.revision === task.revision ? retry.key : crypto.randomUUID();
    setRetry({ id: task.id, revision: task.revision, key });
    setPending(true);
    setCancelError(false);
    try {
      await cancelAssistantConsultation(planId, task, key);
      const items = await listAssistantConsultations(planId);
      setResult((current) => (current?.revision === revision ? { revision, items } : current));
      setRetry(undefined);
    } catch {
      setCancelError(true);
      try {
        const items = await listAssistantConsultations(planId);
        setResult((current) => (current?.revision === revision ? { revision, items } : current));
      } catch {
        // Preserve the last known status and request key for a retry.
      }
    } finally {
      setPending(false);
    }
  }

  if (result?.revision !== revision) return null;
  if (result.error)
    return <small role="status">{t("aiAgent.consultationStatusUnavailable")}</small>;
  if (!result.items.length) return null;
  return (
    <section aria-label={t("aiAgent.consultations")} className="assistant-plan-progress">
      <strong>{t("aiAgent.consultations")}</strong>
      <ul>
        {result.items.map((task) => (
          <li key={task.id}>
            {t(labels[task.status])}
            {cancellableConsultationStatuses.has(task.status) && (
              <button type="button" disabled={pending} onClick={() => void cancel(task)}>
                {t("aiAgent.cancelConsultation")}
              </button>
            )}
          </li>
        ))}
      </ul>
      {cancelError && (
        <small role="status">
          {t("aiAgent.cancellationResponseUnavailableCheckTheCurrentStatus")}
        </small>
      )}
    </section>
  );
}
