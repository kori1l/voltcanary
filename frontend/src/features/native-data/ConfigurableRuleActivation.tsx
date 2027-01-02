import { codeLabel } from "../../shared/codeLabel";
import { isOneOf } from "../../shared/valueMembership";
import { RuleDeploymentState } from "./ruleDeploymentContract";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useRef, useState, type FormEvent } from "react";
import {
  applyRuleCutover,
  confirmRuleCutover,
  prepareRuleCutover,
  readDeployedRuleCheckpoint,
  type RuleCompilation,
  type RuleCutoverIntent,
} from "./configurableRuleApi";
import { RuleDependencyComparison } from "./RuleDependencyComparison";
import { saveRuleActivation, type RuleActivationRecovery } from "./ruleActivationRecovery";

type Review = Awaited<ReturnType<typeof prepareRuleCutover>>;
type Deployment = Awaited<ReturnType<typeof applyRuleCutover>>;
const uuid = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";
const exactUuid = new RegExp(`^${uuid}$`);

export function ConfigurableRuleActivation({
  compilation,
  account,
  ruleId,
  grantId,
  actorId,
  recovery,
  onReviewing,
  onClose,
}: {
  compilation: RuleCompilation;
  account: string;
  ruleId: string;
  grantId: string;
  actorId: string;
  recovery?: RuleActivationRecovery;
  onClose?: () => void;
  onReviewing: (active: boolean) => void;
}) {
  const { t } = useTranslation();
  const [intent, setIntent] = useState<RuleCutoverIntent | null>(recovery?.intent ?? null);
  const [predecessor, setPredecessor] = useState(recovery?.intent.predecessorEpoch ?? "");
  const [baseline, setBaseline] = useState<Awaited<
    ReturnType<typeof readDeployedRuleCheckpoint>
  > | null>(null);
  const [review, setReview] = useState<Review | null>(null);
  const [deployment, setDeployment] = useState<Deployment | null>(null);
  const [observedState, setObservedState] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [unknown, setUnknown] = useState(recovery?.dispatched ?? false);
  const [error, setError] = useState<string | null>(null);
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);

  async function run(action: (signal: AbortSignal) => Promise<void>) {
    if (request.current) return;
    const controller = new AbortController();
    request.current = controller;
    setError(null);
    setBusy(true);
    try {
      await action(controller.signal);
    } catch (failure) {
      if (!controller.signal.aborted) setError((failure as Error).message);
    } finally {
      request.current = null;
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  function prepare(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const savedIntent = intent ?? {
      ruleId,
      grantId,
      predecessorEpoch: predecessor || null,
      successorEpoch: crypto.randomUUID(),
      bundleId: compilation.bundleId,
      bundleDigest: compilation.bundleDigest,
      checkpointDigest: compilation.checkpoint.digest,
    };
    void run(async (signal) => {
      saveRuleActivation(actorId, {
        context: { compilation, account, ruleId, grantId },
        intent: savedIntent,
        dispatched: unknown,
      });
      setIntent(savedIntent);
      onReviewing(true);
      const saved = await prepareRuleCutover(savedIntent, signal);
      const matches = (Object.keys(savedIntent) as (keyof RuleCutoverIntent)[]).every(
        (key) => saved.intent[key] === savedIntent[key],
      );
      if (!matches || saved.accountId !== account)
        throw new Error(t("features.theSavedReviewDiffersFromTheRequestedCutover"));
      if (!signal.aborted) setReview(saved);
    });
  }

  function compare() {
    setBaseline(null);
    void run(async (signal) => {
      const result = await readDeployedRuleCheckpoint(account, predecessor, signal);
      if (result.rule !== ruleId || result.epoch !== predecessor)
        throw new Error(t("features.thisDeploymentBelongsToADifferentRule"));
      if (!signal.aborted) setBaseline(result);
    });
  }

  function activate() {
    if (!review || busy || deployment?.state === RuleDeploymentState.ACTIVE || observedState)
      return;
    void run(async (signal) => {
      saveRuleActivation(actorId, {
        context: { compilation, account, ruleId, grantId },
        intent: review.intent,
        dispatched: true,
      });
      setUnknown(true);
      const confirmed = review.confirmedAt ? review : await confirmRuleCutover(review, signal);
      if (signal.aborted) return;
      if (
        confirmed.id !== review.id ||
        confirmed.reviewDigest !== review.reviewDigest ||
        !confirmed.confirmedAt
      ) {
        throw new Error(t("features.theServerDidNotConfirmThisReview"));
      }
      setReview(confirmed);
      const result = await applyRuleCutover(confirmed, compilation.checkpoint, signal);
      if (signal.aborted) return;
      if (
        result.epoch !== review.intent.successorEpoch ||
        result.rule !== ruleId ||
        result.account !== account ||
        result.grant !== grantId ||
        result.bundle !== compilation.bundleId ||
        result.bundleDigest !== compilation.bundleDigest
      ) {
        throw new Error(t("features.theReturnedDeploymentDiffersFromTheConfirmedReview"));
      }
      setDeployment(result);
      setUnknown(false);
    });
  }

  function inspectActivation() {
    if (!intent) return;
    void run(async (signal) => {
      const result = await readDeployedRuleCheckpoint(account, intent.successorEpoch, signal);
      if (
        result.rule !== intent.ruleId ||
        result.epoch !== intent.successorEpoch ||
        result.compilation.bundleId !== intent.bundleId ||
        result.compilation.bundleDigest !== intent.bundleDigest ||
        result.compilation.checkpoint.digest !== intent.checkpointDigest
      ) {
        throw new Error(t("features.theDeploymentDiffersFromTheSavedActivation"));
      }
      if (!signal.aborted) {
        setObservedState(result.state);
        setUnknown(false);
      }
    });
  }

  function close() {
    try {
      saveRuleActivation(actorId, null);
    } catch (failure) {
      setError((failure as Error).message);
      return;
    }
    setIntent(null);
    setBaseline(null);
    setReview(null);
    setDeployment(null);
    setObservedState(null);
    setUnknown(false);
    setError(null);
    onReviewing(false);
    onClose?.();
  }

  return (
    <section className="native-field" aria-label={t("features.ruleActivation")}>
      <h3>{t("features.ruleActivation")}</h3>
      {!review && !observedState ? (
        <form className="form-stack" onSubmit={prepare}>
          <label>
            {t("features.currentDeploymentIdLeaveBlankForFirstActivation")}
            <input
              pattern={uuid}
              value={predecessor}
              disabled={Boolean(intent) || busy}
              onChange={(event) => {
                setPredecessor(event.target.value.trim().toLowerCase());
                setBaseline(null);
              }}
            />
          </label>
          <button type="submit" className="primary-button" disabled={busy}>
            {intent ? t("features.retrySameReview") : t("features.reviewActivation")}
          </button>
        </form>
      ) : review && !observedState ? (
        <>
          <p>
            <Trans
              i18nKey="features.currentDeployment2"
              values={{ value0: review.intent.predecessorEpoch ?? t("features.firstActivation") }}
            />
          </p>
          <p>
            <Trans
              i18nKey="features.proposedDeployment2"
              values={{ value0: review.intent.successorEpoch }}
            />
          </p>
          <p>
            <Trans
              i18nKey="features.effectiveFrom2"
              values={{ value0: compilation.checkpoint.source.boundary }}
            />
          </p>
          <p>
            <Trans i18nKey="features.reviewExpires2" values={{ value0: review.expiresAt }} />
          </p>
          <details>
            <summary>{t("features.exactReviewDetails")}</summary>
            <p>
              <Trans i18nKey="features.reviewId2" values={{ value0: review.id }} />
            </p>
            <p>
              <Trans i18nKey="features.digest3" values={{ value0: review.reviewDigest }} />
            </p>
          </details>
          {!deployment ||
          deployment.state === RuleDeploymentState.ACTIVATING ||
          deployment.state === RuleDeploymentState.STAGED ||
          unknown ? (
            <button
              type="button"
              className="primary-button"
              disabled={busy || Date.parse(review.expiresAt) <= Date.now()}
              onClick={activate}
            >
              {unknown || review.confirmedAt
                ? t("features.resumeSameActivation")
                : t("features.confirmAndActivate")}
            </button>
          ) : null}
        </>
      ) : null}
      {exactUuid.test(predecessor) ? (
        <button type="button" className="ghost-button" disabled={busy} onClick={compare}>
          {t("features.compareWithDeployedRule")}
        </button>
      ) : null}
      {baseline ? (
        <RuleDependencyComparison
          previous={baseline.compilation}
          current={compilation}
          title={t("features.changesFromDeploymentValueValue", {
            value0: baseline.epoch,
            value1: codeLabel(baseline.state),
          })}
          open
        />
      ) : null}
      {intent &&
      (unknown ||
        deployment?.state === RuleDeploymentState.ACTIVATING ||
        deployment?.state === RuleDeploymentState.STAGED) ? (
        <button type="button" className="ghost-button" disabled={busy} onClick={inspectActivation}>
          {t("features.inspectDeploymentOutcome")}
        </button>
      ) : null}
      {observedState || (deployment && !unknown) ? (
        <p role="status">
          <Trans
            i18nKey="features.deploymentState2"
            values={{ value0: observedState ?? deployment?.state }}
          />
        </p>
      ) : null}
      {busy ? (
        <p role="status">{t("features.waitingForTheServer")}</p>
      ) : unknown ? (
        <p role="status">{t("features.activationOutcomeUnknownResumeUsingThisReview")}</p>
      ) : null}
      {error ? <p role="alert">{error}</p> : null}
      {intent &&
      !unknown &&
      (observedState ||
        !deployment ||
        !isOneOf(deployment.state, [
          RuleDeploymentState.ACTIVATING,
          RuleDeploymentState.STAGED,
        ])) ? (
        <button type="button" className="ghost-button" disabled={busy} onClick={close}>
          {deployment || observedState
            ? t("features.closeReceipt")
            : t("features.closeActivationReview")}
        </button>
      ) : null}
      {unknown && review && Date.parse(review.expiresAt) <= Date.now() ? (
        <p role="status">{t("features.thisReviewExpiredTheActivationOutcomeRemainsUnknown")}</p>
      ) : null}
    </section>
  );
}
