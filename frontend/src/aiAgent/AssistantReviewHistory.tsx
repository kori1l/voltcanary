import { Trans, useTranslation } from "react-i18next";
import { Undo2, Redo2 } from "lucide-react";

export function AssistantReviewHistory({
  ids,
  index,
  undoIndex,
  redoIndex,
  disabled,
  onSelect,
}: {
  ids: string[];
  index: number;
  undoIndex: number;
  redoIndex: number;
  disabled: boolean;
  onSelect: (index: number) => void;
}) {
  const { t } = useTranslation();
  if (!ids.length) return null;
  return (
    <nav className="assistant-review-history" aria-label={t("aiAgent.dashboardVersions")}>
      <button
        type="button"
        disabled={disabled || undoIndex < 0}
        onClick={() => onSelect(undoIndex)}
        title={t("aiAgent.restorePreviousVersion")}
      >
        <Undo2 size={15} /> {t("aiAgent.back")}
      </button>
      <label>
        {t("aiAgent.version")}{" "}
        <select
          aria-label={t("aiAgent.dashboardVersion")}
          disabled={disabled}
          value={index}
          onChange={(event) => onSelect(Number(event.target.value))}
        >
          {ids.map((id, i) => (
            <option key={id} value={i}>
              <Trans i18nKey="aiAgent.of2" values={{ value0: i + 1, value1: ids.length }} />
            </option>
          ))}
        </select>
      </label>
      <button
        type="button"
        disabled={disabled || redoIndex < 0}
        onClick={() => onSelect(redoIndex)}
        title={t("aiAgent.restoreNextVersion")}
      >
        {t("aiAgent.forward")} <Redo2 size={15} />
      </button>
    </nav>
  );
}
