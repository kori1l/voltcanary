import type { MessageKey } from "../i18n";
import { useTranslation } from "react-i18next";
import { LoaderCircle } from "lucide-react";
import { useEffect, useState } from "react";

export const AssistantPhase = {
  Planning: "planning",
  Reading: "reading",
  Recovering: "recovering",
} as const;
export type AssistantPhase = (typeof AssistantPhase)[keyof typeof AssistantPhase];
const phaseLabels = {
  planning: "aiAgent.preparingRequest",
  reading: "aiAgent.readingData",
  recovering: "aiAgent.restoringTask",
} satisfies Record<AssistantPhase, MessageKey>;

export function AssistantProgress({
  phase,
  observedText,
}: {
  phase: AssistantPhase;
  observedText?: string;
}) {
  const { t } = useTranslation();
  const [started] = useState(Date.now);
  const [elapsed, setElapsed] = useState(0);
  useEffect(() => {
    const timer = window.setInterval(
      () => setElapsed(Math.floor((Date.now() - started) / 1000)),
      1000,
    );
    return () => window.clearInterval(timer);
  }, [started]);
  const label = observedText ?? t(phaseLabels[phase]);
  return (
    <div className="assistant-progress">
      <div role="status">
        <LoaderCircle size={15} aria-hidden="true" />
        <span>{label}</span>
      </div>
      <span role="timer" aria-live="off" aria-label={t("aiAgent.waitingTime")}>
        {Math.floor(elapsed / 60)}:{String(elapsed % 60).padStart(2, "0")}
      </span>
      <small>{t("aiAgent.youCanMinimizeTheWindowWorkWillContinue")}</small>
    </div>
  );
}
