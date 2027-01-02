import { codeLabel } from "../../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import type { Literal } from "../../native-data/nativeDataApi";
import { displayLiteral } from "../../native-data/nativeDocuments";

type RuleWindowResult = {
  status: string;
  reason?: string | null;
  from: string;
  until: string;
  literal?: Literal | null;
  evidence: string[];
  supersedes?: string | null;
};

export function DashboardRuleWindowResult({ value }: { value: unknown }) {
  const { t } = useTranslation();
  const result = value as RuleWindowResult | undefined;
  if (!result || !Array.isArray(result.evidence))
    return <p role="status">{t("features.savedRuleResultUnavailable")}</p>;
  return (
    <section aria-label={t("features.savedRuleWindow")}>
      <p>
        <time dateTime={result.from}>{result.from}</time> {t("features.to")}{" "}
        <time dateTime={result.until}>{result.until}</time>
      </p>
      <p role="status">
        {codeLabel(result.status)}
        {result.reason ? ` · ${result.reason}` : ""}
      </p>
      {result.literal ? <p>{displayLiteral(result.literal)}</p> : null}
      {result.evidence.length ? (
        <details>
          <summary>
            <Trans
              i18nKey="features.observationReferences2"
              values={{ value0: result.evidence.length }}
            />
          </summary>
          <ul>
            {result.evidence.map((id) => (
              <li key={id}>{id}</li>
            ))}
          </ul>
        </details>
      ) : (
        <p>{t("features.noObservationReferencesAvailable")}</p>
      )}
      {result.supersedes ? (
        <p>
          <Trans i18nKey="features.supersedesMeasure2" values={{ value0: result.supersedes }} />
        </p>
      ) : null}
    </section>
  );
}
