import { codeLabel } from "../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { previewRuleSession, previewRuleWindow, type RuleCompilation } from "./configurableRuleApi";

export type PreviewNode = { id: string; zone?: boolean };
type PreviewResult =
  | { kind: "window"; response: Awaited<ReturnType<typeof previewRuleWindow>> }
  | { kind: "session"; response: Awaited<ReturnType<typeof previewRuleSession>> };

export function ConfigurableRuleWindowPreview({
  compilation,
  account,
  nodes,
  circles,
  kind,
}: {
  compilation: RuleCompilation;
  account: string;
  nodes: PreviewNode[];
  circles?: string[];
  kind: "window" | "session";
}) {
  const { t } = useTranslation();
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<PreviewResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [node, setNode] = useState(nodes[0].id);
  const zone = nodes.find((candidate) => candidate.id === node)?.zone;
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);

  async function preview(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = new FormData(event.currentTarget);
    const field = (name: string) => String(form.get(name) ?? "").trim();
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setError(null);
    setResult(null);
    try {
      const window = {
        account,
        node,
        subjectLiteral: field("subject"),
        from: field("from"),
        until: field("until"),
      };
      const outcome: PreviewResult =
        kind === "session"
          ? {
              kind,
              response: await previewRuleSession(
                compilation,
                {
                  ...window,
                  occurrenceLiteral: field("occurrence"),
                  circle: zone ? field("circle") : null,
                  proof: field("proof") || null,
                },
                controller.signal,
              ),
            }
          : { kind, response: await previewRuleWindow(compilation, window, controller.signal) };
      if (!controller.signal.aborted) setResult(outcome);
    } catch (failure) {
      if (!controller.signal.aborted) setError((failure as Error).message);
    } finally {
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  const title =
    kind === "session" ? t("features.ruleSessionDryRun") : t("features.ruleWindowDryRun");
  const verdict = result?.kind === "window" ? result.response.result : result?.response;
  return (
    <section aria-label={title}>
      <h3>{title}</h3>
      <form
        onSubmit={(event) => void preview(event)}
        onChange={() => {
          setError(null);
          setResult(null);
        }}
      >
        <fieldset className="form-stack" disabled={busy}>
          <legend>{t("features.evaluationWindow")}</legend>
          <label>
            {t("features.ruleNode")}{" "}
            <select value={node} onChange={(event) => setNode(event.target.value)}>
              {nodes.map(({ id }) => (
                <option key={id}>{id}</option>
              ))}
            </select>
          </label>
          <label>
            {t("features.subjectVclLiteral")}
            <input name="subject" required placeholder={t("features.typeTextValueAsset1")} />
          </label>
          <label>
            {t("features.fromIsoTimestamp")}
            <input name="from" required />
          </label>
          <label>
            {t("features.untilIsoTimestamp")}
            <input name="until" required />
          </label>
          {kind === "session" ? (
            <>
              <label>
                {t("features.occurrenceVclLiteral")}
                <input name="occurrence" required />
              </label>
              <label>
                {t("features.coverageProofIdOptional")}
                <input name="proof" />
              </label>
              {zone ? (
                <label>
                  {t("features.reviewedCircle")}{" "}
                  <select name="circle" required defaultValue="">
                    <option value="">{t("features.selectCircle")}</option>
                    {circles?.map((id) => (
                      <option key={id}>{id}</option>
                    ))}
                  </select>
                </label>
              ) : null}
            </>
          ) : null}
          <button type="submit" className="primary-button" disabled={zone && !circles?.length}>
            {t("features.runPreview")}
          </button>
        </fieldset>
      </form>
      {busy ? <p role="status">{t("features.evaluatingRecordedObservations")}</p> : null}
      {error ? <p role="alert">{error}</p> : null}
      {result && verdict ? (
        <div role="status">
          <p>
            {codeLabel(verdict.status)}
            {verdict.reason ? ` · ${verdict.reason}` : ""}
          </p>
          {verdict.literal == null ? null : <pre>{JSON.stringify(verdict.literal, null, 2)}</pre>}
          <p>
            <Trans
              i18nKey="features.evidenceReferences2"
              values={{ value0: verdict.evidence.length }}
            />
          </p>
          <details>
            <summary>{t("features.evidenceDetails")}</summary>
            {result.kind === "window" ? (
              <>
                <p>
                  <Trans
                    i18nKey="features.sourceCutDigest2"
                    values={{ value0: result.response.sourceCutDigest }}
                  />
                </p>
                {Object.entries(result.response.result.referenceManifestDigests).map(
                  ([name, digest]) => (
                    <p key={name}>
                      {name}: {digest}
                    </p>
                  ),
                )}
              </>
            ) : (
              <SessionEvidence session={result.response} />
            )}
            {verdict.evidence.length ? (
              <ul>
                {verdict.evidence.map((id) => (
                  <li key={id}>{id}</li>
                ))}
              </ul>
            ) : null}
          </details>
        </div>
      ) : null}
    </section>
  );
}

function SessionEvidence({ session }: { session: Awaited<ReturnType<typeof previewRuleSession>> }) {
  const { t } = useTranslation();
  return (
    <dl>
      {session.sessionWindow ? (
        <>
          <dt>{t("features.sessionWindow")}</dt>
          <dd>
            <Trans
              i18nKey="features.to3"
              values={{
                value0: session.sessionWindow.startInclusive,
                value1: session.sessionWindow.endExclusive,
              }}
            />
          </dd>
        </>
      ) : null}
      <dt>{t("features.entryObservation")}</dt>
      <dd>{session.entry ?? t("aiAgent.unavailable")}</dd>
      <dt>{t("features.exitObservation")}</dt>
      <dd>{session.exit ?? t("aiAgent.unavailable")}</dd>
      <dt>{t("features.firstWitness")}</dt>
      <dd>{session.firstWitness ?? t("aiAgent.unavailable")}</dd>
      <dt>{t("features.lastWitness")}</dt>
      <dd>{session.lastWitness ?? t("aiAgent.unavailable")}</dd>
      <dt>{t("features.positionWitnesses")}</dt>
      <dd>{session.positionWitnesses.join(", ") || t("features.none")}</dd>
      <dt>{t("features.coverageDigest")}</dt>
      <dd>{session.coverageDigest ?? t("aiAgent.unavailable")}</dd>
      <dt>{t("features.observationCheckpoint")}</dt>
      <dd>{session.checkpoint}</dd>
    </dl>
  );
}
