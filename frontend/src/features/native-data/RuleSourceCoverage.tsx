import { useTranslation } from "react-i18next";
import { useState } from "react";
import { NativeCircleBrowser } from "./NativeCircleBrowser";

export type RuleCoverageDraft = {
  from: string;
  boundary: string;
  proofId: string;
  circles: { id: string; revision: number }[];
};
export const emptyRuleCoverage: RuleCoverageDraft = {
  from: "",
  boundary: "",
  proofId: "",
  circles: [],
};
const instant = "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}([.][0-9]{1,6})?Z";
const uuid = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

export function RuleSourceCoverage({
  value,
  onChange,
}: {
  value: RuleCoverageDraft;
  onChange: (next: RuleCoverageDraft) => void;
}) {
  const { t } = useTranslation();
  const [browse, setBrowse] = useState(false);
  const selected = new Set(value.circles.map((circle) => circle.id));
  return (
    <fieldset className="form-stack">
      <legend>{t("features.sourceCoverage")}</legend>
      <p>{t("features.theSourceBindingAndSchemaRevisionComeFromTheRule")}</p>
      <label>
        {t("features.coverageStartsUtc")}
        <input
          required
          pattern={instant}
          value={value.from}
          onChange={(event) => onChange({ ...value, from: event.target.value })}
        />
      </label>
      <label>
        {t("features.activationBoundaryUtc")}
        <input
          required
          pattern={instant}
          value={value.boundary}
          onChange={(event) => onChange({ ...value, boundary: event.target.value })}
        />
      </label>
      <label>
        {t("features.coverageProofId")}{" "}
        <input
          required
          pattern={uuid}
          value={value.proofId}
          onChange={(event) => onChange({ ...value, proofId: event.target.value })}
        />
      </label>
      <button
        className="ghost-button"
        type="button"
        aria-expanded={browse}
        disabled={value.circles.length >= 16}
        onClick={() => setBrowse((open) => !open)}
      >
        {browse ? t("features.hideZoneCatalog") : t("features.chooseAZone")}
      </button>
      {browse ? (
        <NativeCircleBrowser
          onSelect={(circle) => {
            if (!selected.has(circle.id))
              onChange({
                ...value,
                circles: [...value.circles, { id: circle.id, revision: circle.revision }],
              });
            setBrowse(false);
          }}
        />
      ) : null}
      {value.circles.length ? (
        <ul>
          {value.circles.map((circle) => (
            <li key={circle.id}>
              {circle.id}
              {t("features.revision3")} {circle.revision}{" "}
              <button
                className="ghost-button"
                type="button"
                onClick={() =>
                  onChange({
                    ...value,
                    circles: value.circles.filter((item) => item.id !== circle.id),
                  })
                }
              >
                {t("features.removeZone")}
              </button>
            </li>
          ))}
        </ul>
      ) : null}
    </fieldset>
  );
}
