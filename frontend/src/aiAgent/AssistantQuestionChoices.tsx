import { useTranslation } from "react-i18next";
import { answerablePlanStatuses, type QuestionChoice } from "./assistantStates";
import type { OrchestrationProgress } from "./conversationApi";

/** The choices the server offered with its question. */
export function AssistantQuestionChoices({
  plan,
  disabled,
  onChoose,
}: {
  plan: OrchestrationProgress;
  disabled: boolean;
  onChoose: (choice: QuestionChoice) => void;
}) {
  const { t } = useTranslation();
  const choices = plan.pendingQuestion?.question.choices ?? [];
  if (!choices.length || !answerablePlanStatuses.has(plan.status)) return null;
  return (
    <ul className="assistant-question-choices" aria-label={t("aiAgent.answerChoices")}>
      {choices.map((choice, index) => (
        <li key={`${plan.pendingQuestion?.questionId}:${index}`}>
          <button type="button" disabled={disabled} onClick={() => onChoose(choice)}>
            {choice.label}
          </button>
        </li>
      ))}
    </ul>
  );
}
