import { codeLabel } from "../../shared/codeLabel";
import { NATIVE_LANGUAGE_VERSION, NativeDocumentKind } from "./nativeDocumentContract";
import { isOneOf } from "../../shared/valueMembership";
import { NativeReviewStatus } from "./nativeReviewContract";
import {
  NativeMigrationRejection,
  NativeMigrationReceiptStatus,
  NativeMigrationMode,
} from "./nativeMigrationContract";
import { t } from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { ApiError } from "../../api/client";
import { nativeDataApi, type Dataset, type MigrationReview } from "./nativeDataApi";

const dependencyLabels: Record<string, string> = {
  get DASHBOARD_DRAFT() {
    return t("features.dashboardDraft");
  },
  get PUBLISHED_DASHBOARD() {
    return t("features.publishedDashboard");
  },
  get RULE_BUNDLE() {
    return t("features.ruleBundle");
  },
  get RULE_DEPLOYMENT() {
    return t("features.deployedRule");
  },
  get AUTOMATION_GRANT() {
    return t("features.alertAutomationGrant");
  },
  get GRANT_REVIEW() {
    return t("features.alertGrantReview");
  },
};
const requiresNewReview = (code?: string | null) =>
  code === NativeMigrationRejection.VALIDATION_STALE ||
  code === NativeMigrationRejection.REVIEW_EXPIRED;

export function NativeMigrationPane({
  id,
  dataset,
  onClose,
}: {
  id: string;
  dataset: Dataset | null;
  onClose: (archived: boolean) => void;
}) {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const savedId = params.get("migrationReview");
  const [review, setReview] = useState<MigrationReview | null>(null);
  const [mode, setMode] = useState<NativeMigrationMode>(NativeMigrationMode.PRESERVE);
  const [keys, setKeys] = useState("");
  const [schema, setSchema] = useState("");
  const [mappings, setMappings] = useState("[]");
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [rejectedReview, setRejectedReview] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const visible = review?.id === savedId ? review : null;
  const renew = Boolean(
    savedId && (rejectedReview === savedId || requiresNewReview(visible?.outcomeCode)),
  );

  useEffect(() => {
    if (!dataset) return;
    const { generation, dataVersion, systemFields, ...spec } =
      dataset.definition as Dataset["definition"] & {
        generation?: string;
        dataVersion?: number;
      };
    void generation;
    void dataVersion;
    void systemFields;
    setSchema(
      JSON.stringify(
        {
          language: NATIVE_LANGUAGE_VERSION,
          kind: NativeDocumentKind.COLLECTION,
          spec: {
            ...spec,
            id,
            revision: dataset.schemaRevision + 1,
          },
        },
        null,
        2,
      ),
    );
  }, [dataset, id]);

  useEffect(() => {
    if (!savedId || busy) return;
    const controller = new AbortController();
    void nativeDataApi
      .inspectMigration(id, savedId, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setReview(result);
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message);
      });
    return () => controller.abort();
  }, [id, savedId, busy]);

  function remember(reviewId: string | null) {
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        if (reviewId) next.set("migrationReview", reviewId);
        else {
          next.delete("migrationReview");
          if (visible?.receipt?.status === NativeMigrationReceiptStatus.ARCHIVED)
            next.delete("datasetId");
        }
        return next;
      },
      { replace: true },
    );
  }

  async function run(action: "reserve" | "prepare" | "apply" | "inspect") {
    if (busy || (action !== "reserve" && !savedId)) return;
    setBusy(true);
    setError(null);
    if (action === "apply") setUncertain(true);
    try {
      let result: MigrationReview;
      switch (action) {
        case "reserve":
          result = await nativeDataApi.reserveMigration(
            id,
            keys.split(/[,\s]+/).filter(Boolean),
            crypto.randomUUID(),
          );
          remember(result.id);
          break;
        case "prepare":
          if (!savedId) return;
          result = await nativeDataApi.prepareMigration(
            id,
            savedId,
            mode === NativeMigrationMode.ARCHIVE
              ? {
                  schema: null,
                  mappings: [],
                  dataMode: mode,
                }
              : { schema: JSON.parse(schema), mappings: JSON.parse(mappings), dataMode: mode },
          );
          break;
        case "apply":
          if (!visible) return;
          result = await nativeDataApi.applyMigration(id, visible);
          break;
        case "inspect":
          if (!savedId) return;
          result = await nativeDataApi.inspectMigration(id, savedId);
          break;
      }
      setReview(result);
      setUncertain(false);
    } catch (failure) {
      if (action === "apply" && failure instanceof ApiError && requiresNewReview(failure.code)) {
        setRejectedReview(savedId);
        setUncertain(false);
      } else {
        setError((failure as Error).message);
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel form-stack" aria-label={t("features.changeTableSchema")}>
      <h2>{t("features.changeTableSchema")}</h2>
      {error ? <p role="alert">{error}</p> : null}
      {renew ? (
        <p role="alert">{t("features.thisReviewIsNoLongerCurrentStartANewReview")}</p>
      ) : null}
      {!savedId ? (
        <>
          <label>
            {t("features.newFieldKeys")}{" "}
            <input value={keys} onChange={(event) => setKeys(event.target.value)} disabled={busy} />
          </label>
          <button
            type="button"
            className="primary-button"
            disabled={busy || !dataset}
            onClick={() => void run("reserve")}
          >
            {t("features.reserveFieldIds")}
          </button>
        </>
      ) : null}
      {visible?.status === NativeReviewStatus.RESERVED ? (
        <>
          {visible.fields.length ? (
            <ul>
              {visible.fields.map((field) => (
                <li key={field.id}>
                  {field.key} · <code>{field.id}</code>
                </li>
              ))}
            </ul>
          ) : null}
          <label>
            {t("features.operation")}{" "}
            <select
              value={mode}
              disabled={busy}
              onChange={(event) => setMode(event.target.value as NativeMigrationMode)}
            >
              <option value={NativeMigrationMode.PRESERVE}>
                {t("features.migrateAndPreserveRecords")}
              </option>
              <option value={NativeMigrationMode.RESET}>
                {t("features.migrateAndClearRecords")}
              </option>
              <option value={NativeMigrationMode.ARCHIVE}>{t("features.archiveTable")}</option>
            </select>
          </label>
          {mode === NativeMigrationMode.ARCHIVE ? null : (
            <>
              <label>
                {t("features.collectionSchemaJson")}
                <textarea
                  rows={12}
                  value={schema}
                  onChange={(event) => setSchema(event.target.value)}
                  disabled={busy}
                />
              </label>
              <label>
                {t("features.fieldMappingsJson")}
                <textarea
                  rows={5}
                  value={mappings}
                  onChange={(event) => setMappings(event.target.value)}
                  disabled={busy}
                />
              </label>
            </>
          )}
          <button
            type="button"
            className="primary-button"
            disabled={busy || (mode !== NativeMigrationMode.ARCHIVE && !schema)}
            onClick={() => void run("prepare")}
          >
            {t("features.reviewImpact")}
          </button>
        </>
      ) : null}
      {visible ? (
        <p role="status">
          {codeLabel(visible.status)}
          {visible.outcomeCode ? " · " + visible.outcomeCode : ""}
        </p>
      ) : null}
      {visible?.impact ? (
        <>
          <p>
            <Trans
              i18nKey="features.fieldsAddedChangedRemoved"
              values={{
                value0: visible.impact.addedFieldIds.length,
                value1: visible.impact.changedFieldIds.length,
                value2: visible.impact.removedFieldIds.length,
              }}
            />
          </p>
          {visible.impact.blocked ? (
            <p role="alert">{t("features.dependenciesBlockThisOperation")}</p>
          ) : null}
          {visible.impact.owners.some((owner) => owner.dependencies.length > 0) ? (
            <ul aria-label={t("features.affectedRulesDashboardsAndGrants")}>
              {visible.impact.owners.flatMap((owner) =>
                owner.dependencies.map((dependency) => (
                  <li key={`${owner.owner}/${dependency.kind}/${dependency.id}`}>
                    {dependencyLabels[dependency.kind] ?? dependency.kind} ·{" "}
                    <code>{dependency.id}</code>
                    {dependency.blocking
                      ? t("features.blocksThisChange")
                      : t("features.reviewBeforeReuse")}
                  </li>
                )),
              )}
            </ul>
          ) : null}
          <details>
            <summary>{t("features.impactDetails")}</summary>
            {visible.reviewDigest ? (
              <p>
                <Trans
                  i18nKey="features.reviewDigest4"
                  values={{ value0: visible.reviewDigest }}
                  components={{ part0: <code /> }}
                />
              </p>
            ) : null}
            <pre>{JSON.stringify(visible.impact, null, 2)}</pre>
          </details>
        </>
      ) : null}
      {visible?.receipt ? (
        <p role="status">
          {visible.receipt.status === NativeMigrationReceiptStatus.ARCHIVED
            ? t("features.tableArchived")
            : t("features.schemaRevisionValueApplied", { value0: visible.receipt.schemaRevision })}
        </p>
      ) : null}
      <div className="action-row">
        {visible &&
        isOneOf(visible.status, [
          NativeReviewStatus.PREPARED,
          NativeReviewStatus.APPLYING,
          NativeReviewStatus.UNKNOWN,
        ]) &&
        !visible.impact?.blocked &&
        !uncertain &&
        !renew ? (
          <button
            type="button"
            className="primary-button"
            disabled={busy || Date.parse(visible.expiresAt) <= Date.now()}
            onClick={() => void run("apply")}
          >
            {visible.impact?.operation === NativeMigrationMode.ARCHIVE
              ? t("features.confirmArchive")
              : t("features.confirmMigration")}
          </button>
        ) : null}
        {savedId ? (
          <button
            type="button"
            className="ghost-button"
            disabled={busy}
            onClick={() => void run("inspect")}
          >
            {t("features.checkSavedOutcome")}
          </button>
        ) : null}
        <button
          type="button"
          className="ghost-button"
          disabled={busy}
          onClick={() => {
            remember(null);
            onClose(visible?.receipt?.status === NativeMigrationReceiptStatus.ARCHIVED);
          }}
        >
          {t("features.backToRecords")}
        </button>
      </div>
    </section>
  );
}
