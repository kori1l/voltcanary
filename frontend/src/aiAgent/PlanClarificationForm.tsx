import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { useWorkflowDraft } from "../components/workflowDraftContext";

export function PlanClarificationForm({
  required,
  busy,
  onSubmit,
  onDirtyChange,
}: {
  required: boolean;
  busy: boolean;
  onSubmit: (answer: string) => Promise<boolean>;
  onDirtyChange?: (dirty: boolean) => void;
}) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(required),
    [answer, setAnswer] = useState("");
  const dirty = Boolean(answer.trim());
  useWorkflowDraft(dirty, () => setAnswer(""), false);
  useEffect(() => {
    onDirtyChange?.(dirty);
    return () => onDirtyChange?.(false);
  }, [dirty, onDirtyChange]);
  return (
    <section aria-label={t("aiAgent.planClarification")}>
      {!required ? (
        <button type="button" disabled={busy} onClick={() => setOpen((value) => !value)}>
          {t("aiAgent.clarifyPlan")}
        </button>
      ) : null}
      {open ? (
        <form
          className="form-stack"
          onSubmit={(event) => {
            event.preventDefault();
            if (!busy && answer.trim())
              void onSubmit(answer).then((ok) => {
                if (ok) setAnswer("");
              });
          }}
        >
          <label>
            {t("aiAgent.yourClarification")}{" "}
            <textarea
              value={answer}
              onChange={(event) => setAnswer(event.target.value)}
              rows={3}
              maxLength={2000}
              disabled={busy}
              required
              placeholder={t("aiAgent.forExampleNameItMyBusUseTheFirstTemplate")}
            />
          </label>
          <p>{t("aiAgent.theOriginalRequestAndSelectedDevicesWillBePreservedReview")}</p>
          <button className="primary-button" type="submit" disabled={busy || !answer.trim()}>
            {busy ? t("aiAgent.preparingClarifiedPlan") : t("aiAgent.continueWithClarification")}
          </button>
        </form>
      ) : null}
    </section>
  );
}
