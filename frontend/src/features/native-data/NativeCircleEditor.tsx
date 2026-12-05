import {
  circlePolicy,
  CIRCLE_RADIUS_PATTERN,
  circleDraftSchema,
  CircleReviewCommand,
  CircleDependencyKind,
  circleDependencyStateLabels,
} from "./nativeCircleContract";
import { NativeCellMode, NATIVE_REFERENCE_INPUT_PATTERN } from "./nativeCellDraft";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { NativePointEditor } from "./NativePointEditor";
import {
  readCircle,
  readCircleDependencies,
  saveCircle,
  type CircleDependency,
  type CircleGeometry,
  type CircleRevision,
} from "./nativeCircleApi";
import type { CellDraft } from "./nativeDocuments";
import { NativeCircleBrowser } from "./NativeCircleBrowser";

type Review = {
  id: string;
  expectedRevision: number;
  geometry: CircleGeometry;
  dependencies: CircleDependency[];
};
const emptyPoint: CellDraft = { mode: NativeCellMode.VALUE, value: "", secondary: "" };
function exactCircle(review: Review, saved: CircleRevision) {
  return (
    saved.id === review.id &&
    saved.revision === review.expectedRevision + circlePolicy.revisionStep &&
    saved.geometry.longitude === review.geometry.longitude &&
    saved.geometry.latitude === review.geometry.latitude &&
    saved.geometry.radiusMetres === review.geometry.radiusMetres
  );
}

export function NativeCircleEditor() {
  const { t } = useTranslation();
  const [base, setBase] = useState<CircleRevision | null>(null);
  const [point, setPoint] = useState(emptyPoint);
  const [radius, setRadius] = useState("");
  const [review, setReview] = useState<Review | null>(null);
  const [saved, setSaved] = useState<CircleRevision | null>(null);
  const [busy, setBusy] = useState(false);
  const [unknown, setUnknown] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);

  async function run(action: (signal: AbortSignal) => Promise<void>) {
    if (request.current) return;
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setError(null);
    try {
      await action(controller.signal);
    } catch (failure) {
      if (!controller.signal.aborted)
        setError(failure instanceof Error ? failure.message : t("nativeCircle.invalidResponse"));
    } finally {
      request.current = null;
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  function load(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    const id = String(values.get("id")).toLowerCase();
    const revision = Number(values.get("revision"));
    void run(async (signal) => {
      const existing = await readCircle(id, revision, signal);
      if (signal.aborted) return;
      select(existing);
    });
  }

  function select(existing: CircleRevision) {
    setBase(existing);
    setPoint({
      mode: NativeCellMode.VALUE,
      value: String(existing.geometry.longitude),
      secondary: String(existing.geometry.latitude),
    });
    setRadius(existing.geometry.radiusMetres);
    setSaved(null);
  }

  function prepare(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const parsed = circleDraftSchema.safeParse({
      point: { longitude: point.value, latitude: point.secondary },
      radiusMetres: radius,
    });
    if (!parsed.success) {
      setError(t("nativeCircle.invalidGeometry"));
      return;
    }
    const geometry = parsed.data;
    void run(async (signal) => {
      const id = base?.id ?? crypto.randomUUID();
      const expectedRevision = base?.revision ?? circlePolicy.uncreatedRevision;
      const rules = base ? await readCircleDependencies(id, expectedRevision, signal) : null;
      if (signal.aborted) return;
      setReview({ id, expectedRevision, geometry, dependencies: rules?.dependencies ?? [] });
      setSaved(null);
    });
  }

  function finish(action: CircleReviewCommand) {
    if (!review) return;
    void run(async (signal) => {
      if (action === CircleReviewCommand.SAVE) setUnknown(true);
      const result =
        action === CircleReviewCommand.SAVE
          ? await saveCircle(review.id, review.expectedRevision, review.geometry, signal)
          : await readCircle(
              review.id,
              review.expectedRevision + circlePolicy.revisionStep,
              signal,
            );
      if (signal.aborted) return;
      if (!exactCircle(review, result))
        throw new Error(t("features.theStoredGeometryDiffersFromThisReview"));
      setSaved(result);
      setBase(result);
      setReview(null);
      setUnknown(false);
    });
  }

  return (
    <section className="panel form-stack" aria-label={t("features.circleZones")}>
      <h2>{t("features.circleZones")}</h2>
      {error ? <p role="alert">{error}</p> : null}
      {saved ? (
        <p role="status">
          <Trans
            i18nKey="features.savedZoneRevision"
            values={{ value0: saved.id, value1: saved.revision }}
          />
        </p>
      ) : null}
      {!review ? (
        <>
          <form className="form-stack" onSubmit={load}>
            <fieldset className="form-stack" disabled={busy}>
              <legend>{t("features.loadASavedZone")}</legend>
              <NativeCircleBrowser onSelect={select} />
              <details>
                <summary>{t("features.openASpecificRevision")}</summary>
                <label>
                  {t("features.zoneId")}{" "}
                  <input name="id" pattern={NATIVE_REFERENCE_INPUT_PATTERN} required />
                </label>
                <label>
                  {t("features.revision2")}{" "}
                  <input
                    name="revision"
                    type="number"
                    min={circlePolicy.uncreatedRevision + circlePolicy.revisionStep}
                    max={circlePolicy.maximumRevision}
                    required
                    defaultValue={circlePolicy.uncreatedRevision + circlePolicy.revisionStep}
                  />
                </label>
                <button className="ghost-button" type="submit">
                  {t("features.loadRevision")}
                </button>
              </details>
            </fieldset>
          </form>
          <form className="form-stack" onSubmit={prepare}>
            <fieldset className="form-stack" disabled={busy}>
              <legend>
                {base
                  ? t("features.reviseZoneValue", { value0: base.id })
                  : t("features.createAZone")}
              </legend>
              <NativePointEditor
                label={t("features.zoneCenter")}
                cell={point}
                onChange={(change) => setPoint((value) => ({ ...value, ...change }))}
              />
              <label>
                {t("features.radiusMetres")}
                <input
                  required
                  value={radius}
                  maxLength={circlePolicy.maximumRadiusCharacters}
                  inputMode="decimal"
                  pattern={CIRCLE_RADIUS_PATTERN}
                  onChange={(event) => setRadius(event.target.value)}
                />
              </label>
              <button
                type="submit"
                className="primary-button"
                disabled={
                  base?.revision === circlePolicy.maximumRevision ||
                  !circleDraftSchema.safeParse({
                    point: { longitude: point.value, latitude: point.secondary },
                    radiusMetres: radius,
                  }).success
                }
              >
                {t("features.reviewZone")}
              </button>
              {base ? (
                <button
                  type="button"
                  className="ghost-button"
                  onClick={() => {
                    setBase(null);
                    setPoint(emptyPoint);
                    setRadius("");
                    setSaved(null);
                    setError(null);
                  }}
                >
                  {t("features.createAnotherZone")}
                </button>
              ) : null}
            </fieldset>
          </form>
        </>
      ) : (
        <section className="native-field" aria-label={t("features.zoneReview")}>
          <h3>
            <Trans
              i18nKey="features.reviewZoneRevision2"
              values={{ value0: review.expectedRevision + circlePolicy.revisionStep }}
            />
          </h3>
          <p>
            <Trans
              i18nKey="features.centerRadiusM"
              values={{
                value0: review.geometry.latitude,
                value1: review.geometry.longitude,
                value2: review.geometry.radiusMetres,
              }}
            />
          </p>
          {review.expectedRevision > circlePolicy.uncreatedRevision ? (
            <>
              <p>
                {review.dependencies.length
                  ? t("features.theseRulesUseRevisionValueReviewEachRuleBefore", {
                      value0: review.expectedRevision,
                    })
                  : t("features.noCompiledRulesReferenceRevisionValue", {
                      value0: review.expectedRevision,
                    })}
              </p>
              {review.dependencies.length ? (
                <ul aria-label={t("features.rulesUsingTheCurrentZoneRevision")}>
                  {review.dependencies.map((dependency) => (
                    <li key={dependency.id}>
                      {dependency.kind === CircleDependencyKind.RULE_DEPLOYMENT
                        ? t("features.ruleDeployment")
                        : t("features.ruleBundle")}{" "}
                      · <code>{dependency.id}</code>
                      {dependency.ruleId ? (
                        <>
                          {" "}
                          {t("features.rule2")}
                          <code>{dependency.ruleId}</code>
                        </>
                      ) : null}
                      {dependency.state
                        ? " · " + t(circleDependencyStateLabels[dependency.state])
                        : null}
                    </li>
                  ))}
                </ul>
              ) : null}
            </>
          ) : null}
          {unknown ? (
            <p role="status">
              {t("features.saveOutcomeUnknownCheckTheProposedRevisionOrRetryThe")}
            </p>
          ) : null}
          <div className="action-row">
            <button
              type="button"
              className="primary-button"
              disabled={busy}
              onClick={() => finish(CircleReviewCommand.SAVE)}
            >
              {unknown ? t("features.retrySameChange") : t("features.confirmAndSaveZone")}
            </button>
            {unknown ? (
              <button
                type="button"
                className="ghost-button"
                disabled={busy}
                onClick={() => finish(CircleReviewCommand.INSPECT)}
              >
                {t("features.checkRevision")}
              </button>
            ) : (
              <button
                type="button"
                className="ghost-button"
                disabled={busy}
                onClick={() => setReview(null)}
              >
                {t("features.editGeometry")}
              </button>
            )}
          </div>
        </section>
      )}
    </section>
  );
}
