import { Trans, useTranslation } from "react-i18next";
import type { RuleCompilation } from "./configurableRuleApi";
import { RuleDependencyComparison } from "./RuleDependencyComparison";

/** Result of rule compilation, with what changed since the previous one. */
export function PreparedRule({
  compilation,
  previous,
}: {
  compilation: RuleCompilation;
  previous: RuleCompilation | null;
}) {
  const { t } = useTranslation();
  return (
    <section className="native-field" aria-label={t("features.preparedRule")}>
      <h3>{t("features.preparedRule")}</h3>
      <p>
        <Trans
          i18nKey="features.sourceWindowTo"
          values={{
            value0: compilation.checkpoint.source.from,
            value1: compilation.checkpoint.source.boundary,
          }}
        />
      </p>
      <details>
        <summary>{t("features.bundleAndDependencyDigests")}</summary>
        <dl>
          <dt>{t("features.bundleId")}</dt>
          <dd>{compilation.bundleId}</dd>
          <dt>{t("features.bundleDigest")}</dt>
          <dd>{compilation.bundleDigest}</dd>
          <dt>{t("features.startCheckpoint")}</dt>
          <dd>{compilation.checkpoint.digest}</dd>
          <dt>{t("features.sourceCheckpoint")}</dt>
          <dd>{compilation.checkpoint.source.digest}</dd>
          {Object.entries(compilation.checkpoint.references).map(([node, pin]) => (
            <div key={node}>
              <dt>
                <Trans i18nKey="features.reference2" values={{ value0: node }} />
              </dt>
              <dd>{pin.manifestDigest}</dd>
            </div>
          ))}
        </dl>
      </details>
      {previous ? (
        <RuleDependencyComparison
          previous={previous}
          current={compilation}
          title={t("features.changesSinceThePreviousPreparation")}
        />
      ) : null}
    </section>
  );
}
