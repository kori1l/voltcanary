import type { Dispatch, SetStateAction } from "react";
import { useTranslation } from "react-i18next";
import type { DashboardWidget } from "../../../dashboards/dashboardsApi";
import { isUuid } from "../model/widgetConfigurationRules";
import { RuleMeasurePicker } from "./RuleMeasurePicker";

/** Selects the rule deployment and the stored measure that the widget shows. */
export function RuleMeasureSettings({
  draft,
  setDraft,
}: {
  draft: DashboardWidget;
  setDraft: Dispatch<SetStateAction<DashboardWidget>>;
}) {
  const { t } = useTranslation();
  return (
    <>
      {(
        [
          { key: "epoch", label: t("features.deploymentId") },
          { key: "measure", label: t("features.storedMeasureId") },
        ] as const
      ).map(({ key, label }) => (
        <label key={key}>
          {label}
          <input
            value={String(draft.query[key] ?? "")}
            onChange={(event) => {
              const value = event.target.value.trim().toLowerCase();
              setDraft((prior) => ({
                ...prior,
                query:
                  key === "epoch"
                    ? { epoch: value, measure: "" }
                    : { epoch: prior.query.epoch ?? "", measure: value },
              }));
            }}
          />
        </label>
      ))}
      {!draft.binding.workspaceId && isUuid(draft.query.epoch) ? (
        <RuleMeasurePicker
          key={String(draft.query.epoch)}
          epoch={String(draft.query.epoch)}
          onSelect={(measure) =>
            setDraft((prior) => ({ ...prior, query: { epoch: prior.query.epoch, measure } }))
          }
        />
      ) : null}
    </>
  );
}
