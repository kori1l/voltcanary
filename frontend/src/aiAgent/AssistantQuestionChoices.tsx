import { useTranslation } from "react-i18next";
import { answerablePlanStatuses } from "./assistantStates";
import type { OrchestrationProgress } from "./conversationApi";

/** The choices the server offered with its question. Choosing one sends its name as the answer. */
export function AssistantQuestionChoices({
  plan,
  disabled,
  onChoose,
}: {
  plan: OrchestrationProgress;
  disabled: boolean;
  onChoose: (label: string) => void;
}) {
  const { t } = useTranslation();
  const labels = [
    ...new Set(plan.pendingQuestion?.question.choices.map((choice) => choice.label)),
  ];
  if (!labels.length || !answerablePlanStatuses.has(plan.status)) return null;
  return (
    <ul className="assistant-question-choices" aria-label={t("aiAgent.answerChoices")}>
      {labels.map((label) => (
        <li key={label}>
          <button type="button" disabled={disabled} onClick={() => onChoose(label)}>
            {label}
          </button>
        </li>
      ))}
    </ul>
  );
}
