import { useTranslation } from "react-i18next";
import type { RuleCompilation } from "./configurableRuleApi";

export function RuleDependencyComparison({
  previous,
  current,
  title,
  open,
}: {
  previous: RuleCompilation;
  current: RuleCompilation;
  title: string;
  open?: boolean;
}) {
  const { t } = useTranslation();
  const prior = previous.checkpoint;
  const next = current.checkpoint;
  const aliases = new Set([...Object.keys(prior.references), ...Object.keys(next.references)]);
  const changes = [
    [t("features.ruleDefinition"), prior.documentDigest, next.documentDigest],
    [t("features.compiledRule"), prior.compilationDigest, next.compilationDigest],
    [t("features.sourceCheckpoint"), prior.source.digest, next.source.digest],
    ...Array.from(aliases, (alias) => [
      t("features.referenceValue", { value0: alias }),
      prior.references[alias]?.manifestDigest,
      next.references[alias]?.manifestDigest,
    ]),
  ].filter(([, from, to]) => from !== to);
  return (
    <details open={open}>
      <summary>{title}</summary>
      {changes.length ? (
        <dl>
          {changes.map(([label, from, to]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd>
                {from ?? t("features.absent")} → {to ?? t("features.absent")}
              </dd>
            </div>
          ))}
        </dl>
      ) : (
        <p>{t("features.theRuleSourceCheckpointAndReferenceDigestsMatch")}</p>
      )}
      {previous.bundleDigest !== current.bundleDigest ? (
        <p>{t("features.theBundleDigestChanged")}</p>
      ) : null}
    </details>
  );
}
