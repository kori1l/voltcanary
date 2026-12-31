import { NativeStorageMode } from "./nativeFieldContract";
import {
  ImportFormat,
  ImportMode,
  importFormatSchema,
  importModeSchema,
  nativeImportColumnsSchema,
  IMPORT_ENCODING,
  INITIAL_IMPORT_MAPPING_REVISION,
  MAX_IMPORT_ROW_BYTES,
} from "./nativeImportContract";
import { NativeImportStatus, ImportOutcomeCode } from "./nativeImportStates";
import { t } from "../../i18n";
import i18n from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { nativeDataApi, target, type Dataset, type ImportReview } from "./nativeDataApi";
import { importColumns, initialImportMapping, NativeImportMapping } from "./NativeImportMapping";
import { NativeImportReviewMapping } from "./NativeImportReviewMapping";
import { NativeImportReceipts } from "./NativeImportReceipts";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";

const IMPORT_POLL_INTERVAL_MS = 2000;

const modes: Record<ImportMode, string> = {
  get ATOMIC_INSERT() {
    return t("features.insertNewRows");
  },
  get ATOMIC_UPSERT() {
    return t("features.insertOrUpdateInOneTransaction");
  },
  get CHUNKED_UPSERT() {
    return t("features.insertOrUpdateInBatches");
  },
  get STAGED_REPLACE() {
    return t("features.replaceAllRows");
  },
};
type ImportCapabilities = Awaited<ReturnType<typeof nativeDataApi.importCapabilities>>;
const formats: Record<ImportFormat, string> = { CSV: ".csv", JSONL: ".jsonl,.ndjson" };
const statusLabels: Record<NativeImportStatus, string> = {
  get PREPARED() {
    return t("features.readyForConfirmation");
  },
  get RUNNING() {
    return t("features.importInProgress");
  },
  get SUCCEEDED() {
    return t("features.importComplete");
  },
  get PARTIAL() {
    return t("features.importPartiallyComplete");
  },
  get FAILED() {
    return t("features.importFailed");
  },
  get CANCELLED() {
    return t("features.importCancelled");
  },
  get EXPIRED() {
    return t("features.importReviewExpired");
  },
  get REJECTED() {
    return t("features.validationFailed");
  },
};

export function NativeImportPane({
  dataset,
  onChanged,
}: {
  dataset: Dataset;
  onChanged: () => void;
}) {
  const { t } = useTranslation();
  const [params, setParams] = useSearchParams();
  const reviewId = params.get("importReview");
  const [file, setFile] = useState<File | null>(null);
  const [preferredFormat, setFormat] = useState<ImportFormat>(ImportFormat.CSV);
  const [delimiter, setDelimiter] = useState(",");
  const [preferredMode, setMode] = useState<ImportMode>(ImportMode.ATOMIC_INSERT);
  const [capabilities, setCapabilities] = useState<ImportCapabilities | null>(null);
  const [capabilityError, setCapabilityError] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const [mapping, setMapping] = useState(() => initialImportMapping(dataset.definition.fields));
  const [explicitMapping, setExplicitMapping] = useState<string | null>(null);
  const [review, setReview] = useState<ImportReview | null>(null);
  const [busy, setBusy] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const visible = review?.id === reviewId ? review : null;
  const availableFormats = capabilities?.formats ?? [];
  const availableModes = capabilities?.modes ?? [];
  const format = availableFormats.includes(preferredFormat) ? preferredFormat : availableFormats[0];
  const mode = availableModes.includes(preferredMode) ? preferredMode : availableModes[0];

  useTriggeredEffect([attempt], [reviewId], () => {
    if (reviewId) return;
    const controller = new AbortController();
    async function loadCapabilities() {
      try {
        const result = await nativeDataApi.importCapabilities(controller.signal);
        if (!controller.signal.aborted) setCapabilities(result);
      } catch {
        if (!controller.signal.aborted) setCapabilityError(true);
      }
    }
    void loadCapabilities();
    return () => controller.abort();
  });

  useEffect(() => {
    if (!reviewId || busy) return;
    const savedId = reviewId;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    async function inspect() {
      try {
        const current = await nativeDataApi.inspectImport(dataset.id, savedId, controller.signal);
        if (controller.signal.aborted) return;
        setReview(current);
        if (current.status === NativeImportStatus.RUNNING)
          timer = setTimeout(() => void inspect(), IMPORT_POLL_INTERVAL_MS);
      } catch (failure) {
        if (!controller.signal.aborted) setError((failure as Error).message);
      }
    }
    void inspect();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [dataset.id, reviewId, busy]);

  function remember(id: string | null) {
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        if (id) next.set("importReview", id);
        else next.delete("importReview");
        return next;
      },
      { replace: true },
    );
  }

  async function prepare() {
    if (!file || busy || !capabilities || !format || !mode) return;
    setBusy(true);
    setError(null);
    try {
      let input: unknown;
      if (explicitMapping === null) input = importColumns(mapping, format);
      else {
        try {
          input = JSON.parse(explicitMapping);
        } catch {
          throw new Error(t("features.invalidImportMapping"));
        }
      }
      const parsed = nativeImportColumnsSchema.safeParse(input);
      if (!parsed.success) throw new Error(t("features.invalidImportMapping"));
      const columns = parsed.data;
      const maxBytes = capabilities.maxSourceBytes;
      if (file.size > maxBytes)
        throw new Error(
          t("features.theFileExceedsTheValueByteLimit", {
            value0: maxBytes.toLocaleString(i18n.resolvedLanguage),
          }),
        );
      const rowLimits: Record<ImportMode, number> = {
        ATOMIC_INSERT: capabilities.maxAtomicRows,
        ATOMIC_UPSERT: capabilities.maxAtomicRows,
        STAGED_REPLACE: capabilities.maxReplacementRows,
        CHUNKED_UPSERT: capabilities.maxChunkedRows,
      };
      const artifact = await nativeDataApi.uploadImport(file, crypto.randomUUID());
      const result = await nativeDataApi.prepareImport(dataset.id, crypto.randomUUID(), {
        language: "VCL/1",
        kind: "IMPORT",
        spec: {
          contractVersion: "IMPORT/1",
          artifactId: artifact.id,
          artifactSha256: artifact.sha256,
          target: target(dataset),
          mappingRevision: INITIAL_IMPORT_MAPPING_REVISION,
          mode,
          columns,
          format:
            format === ImportFormat.CSV
              ? {
                  kind: format,
                  encoding: IMPORT_ENCODING,
                  delimiter,
                  header: columns.map((column) => column.sourceColumn),
                }
              : { kind: format, encoding: IMPORT_ENCODING },
          keyFields: dataset.definition.keyFieldIds,
          nullPolicy: "SCHEMA_EXPLICIT",
          conflictPolicy: "REJECT_STALE",
          limits: {
            maxRows: rowLimits[mode],
            maxBytes,
            maxRowBytes: Math.min(maxBytes, MAX_IMPORT_ROW_BYTES),
          },
          provenance: { sourceId: artifact.id, description: t("features.dataTableImport") },
          targetPrecondition: {
            mode: NativeStorageMode.NATIVE,
            generation: dataset.generation,
            dataVersion: dataset.dataVersion,
          },
        },
      });
      setReview(result);
      remember(result.id);
    } catch (failure) {
      setError((failure as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function act(action: "apply" | "inspect" | "cancel") {
    if (!reviewId || busy || (action === "apply" && !visible)) return;
    setBusy(true);
    setError(null);
    if (action !== "inspect") setUncertain(true);
    try {
      const result =
        action === "apply" && visible
          ? await nativeDataApi.applyImport(dataset.id, visible)
          : action === "cancel"
            ? await nativeDataApi.cancelImport(reviewId)
            : await nativeDataApi.inspectImport(dataset.id, reviewId);
      setReview(result);
      setUncertain(false);
    } catch (failure) {
      setError((failure as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel form-stack" aria-label={t("features.importRecords")}>
      <h2>{t("features.importRecords")}</h2>
      {error ? <p role="alert">{error}</p> : null}
      {!reviewId ? (
        format && mode && capabilities ? (
          <form
            className="form-stack"
            aria-label={t("features.importFile")}
            onSubmit={(event) => {
              event.preventDefault();
              void prepare();
            }}
          >
            <label>
              {t("features.file")}{" "}
              <input
                type="file"
                accept={formats[format]}
                required
                disabled={busy}
                onChange={(event) => setFile(event.target.files?.[0] ?? null)}
              />
            </label>
            <p>
              <Trans
                i18nKey="features.maximumFileSizeBytes"
                values={{
                  value0: capabilities.maxSourceBytes.toLocaleString(i18n.resolvedLanguage),
                }}
              />
            </p>
            <label>
              {t("features.format")}{" "}
              <select
                value={format}
                disabled={busy}
                onChange={(event) => setFormat(importFormatSchema.parse(event.target.value))}
              >
                {availableFormats.map((value) => (
                  <option key={value} value={value}>
                    {value}
                  </option>
                ))}
              </select>
            </label>
            {format === ImportFormat.CSV ? (
              <label>
                {t("features.delimiter")}{" "}
                <select
                  value={delimiter}
                  disabled={busy}
                  onChange={(event) => setDelimiter(event.target.value)}
                >
                  <option value=",">{t("features.comma")}</option>
                  <option value=";">{t("features.semicolon")}</option>
                  <option value={"\t"}>{t("features.tab")}</option>
                </select>
              </label>
            ) : null}
            <label>
              {t("features.operation")}{" "}
              <select
                value={mode}
                disabled={busy}
                onChange={(event) => setMode(importModeSchema.parse(event.target.value))}
              >
                {availableModes.map((value) => (
                  <option key={value} value={value}>
                    {modes[value]}
                  </option>
                ))}
              </select>
            </label>
            {explicitMapping === null ? (
              <NativeImportMapping
                mapping={mapping}
                setMapping={setMapping}
                format={format}
                keys={dataset.definition.keyFieldIds}
                busy={busy}
              />
            ) : (
              <label>
                {t("features.columnMappingsJson")}
                <textarea
                  value={explicitMapping}
                  rows={10}
                  required
                  disabled={busy}
                  onChange={(event) => setExplicitMapping(event.target.value)}
                />
              </label>
            )}
            <button
              className="ghost-button"
              type="button"
              disabled={busy}
              onClick={() => {
                setError(null);
                if (explicitMapping !== null) setExplicitMapping(null);
                else {
                  try {
                    setExplicitMapping(JSON.stringify(importColumns(mapping, format), null, 2));
                  } catch {
                    setExplicitMapping("");
                  }
                }
              }}
            >
              {explicitMapping === null
                ? t("features.editMappingAsJson")
                : t("features.discardJsonEditsAndReturnToForm")}
            </button>
            <button
              className="primary-button"
              type="submit"
              disabled={busy || !dataset.definition.keyFieldIds.length}
            >
              {t("features.validateFile")}
            </button>
            <button className="ghost-button" type="button" disabled={busy} onClick={onChanged}>
              {t("features.backToRecords")}
            </button>
            {!dataset.definition.keyFieldIds.length ? (
              <p>{t("features.thisImportRequiresATableWithBusinessKeys")}</p>
            ) : null}
          </form>
        ) : (
          <>
            {capabilityError ? (
              <>
                <p role="alert">{t("features.importCapabilitiesAreUnavailable")}</p>
                <button
                  className="ghost-button"
                  type="button"
                  onClick={() => {
                    setCapabilityError(false);
                    setAttempt((current) => current + 1);
                  }}
                >
                  {t("features.retryLoadingImportCapabilities")}
                </button>
              </>
            ) : (
              <p role="status">
                {capabilities
                  ? t("features.noSupportedImportFormatOrOperationIsAvailable")
                  : t("features.loadingImportCapabilities")}
              </p>
            )}
            <button className="ghost-button" type="button" onClick={onChanged}>
              {t("features.backToRecords")}
            </button>
          </>
        )
      ) : (
        <>
          {visible ? (
            <>
              <p role="status">
                {uncertain
                  ? t("features.importOutcomeUnknownCheckTheSavedOutcomeBeforeContinuing")
                  : statusLabels[visible.status]}
              </p>
              <p>
                <Trans
                  i18nKey="features.validInvalidExamined"
                  values={{
                    value0: visible.validationComplete
                      ? t("features.validationComplete")
                      : t("features.validationIncompleteCountsCoverRecordsExaminedSoFar"),
                    value1: visible.validRows,
                    value2: visible.invalidRows,
                    value3: visible.processedRows,
                  }}
                />
              </p>
              {visible.totalRows === null ? (
                <p>{t("features.totalAndRemainingRecordCountsAreUnknown")}</p>
              ) : null}
              {visible.validationComplete ? (
                <p>
                  <Trans
                    i18nKey="features.reviewedChangesInsertsUpdatesDeletions"
                    values={{
                      value0: visible.typedDiff.inserts,
                      value1: visible.typedDiff.updates,
                      value2: visible.typedDiff.deletes,
                    }}
                  />
                </p>
              ) : null}
              {visible.progress && visible.totalRows !== null ? (
                <p>
                  {visible.progress.committedRows}{" "}
                  {uncertain ? "last confirmed committed" : "committed"}
                  {!uncertain ? (
                    <>
                      {" "}
                      · {visible.totalRows - visible.progress.committedRows}
                      {visible.status === NativeImportStatus.RUNNING
                        ? t("features.pending2")
                        : t("features.uncommitted")}
                    </>
                  ) : (
                    t("features.currentRemainingCountUnknown")
                  )}
                </p>
              ) : null}
              {visible.progress && visible.progress.committedRows > 0 ? (
                <NativeImportReceipts key={visible.id} id={visible.id} />
              ) : null}
              {visible.reviewDigest ? (
                <details>
                  <summary>{t("features.reviewDetails")}</summary>
                  <p>
                    <Trans
                      i18nKey="features.reviewDigest3"
                      values={{ value0: visible.reviewDigest }}
                      components={{ part0: <code /> }}
                    />
                  </p>
                </details>
              ) : null}
              <NativeImportReviewMapping diff={visible.typedDiff} dataset={dataset} />
              {visible.outcomeCode ? (
                <p>
                  {visible.outcomeCode === ImportOutcomeCode.ROW_LIMIT_REACHED
                    ? t("features.validationStoppedAtTheConfiguredRecordLimit")
                    : visible.outcomeCode}
                </p>
              ) : null}
              {visible.errors.length ? (
                <ul>
                  {visible.errors.map((entry, index) => (
                    <li key={index}>
                      {t("features.record")} {entry.recordOrdinal} · {entry.code}
                    </li>
                  ))}
                </ul>
              ) : null}
              {visible.displayedErrorsTruncated ? (
                <p>{t("features.showingTheFirst100ValidationErrors")}</p>
              ) : null}
            </>
          ) : (
            <p role="status">{t("features.loadingSavedImportReview")}</p>
          )}
          <div className="action-row">
            {visible?.status === NativeImportStatus.PREPARED &&
            visible.validationComplete &&
            !uncertain ? (
              <button
                type="button"
                className="primary-button"
                disabled={busy || Date.parse(visible.expiresAt) <= Date.now()}
                onClick={() => void act("apply")}
              >
                {t("features.confirmImport")}
              </button>
            ) : null}
            <button
              type="button"
              className="ghost-button"
              disabled={busy}
              onClick={() => void act("inspect")}
            >
              {t("features.checkSavedOutcome")}
            </button>
            {visible?.status === NativeImportStatus.RUNNING && !uncertain ? (
              <button
                type="button"
                className="ghost-button"
                disabled={busy}
                onClick={() => void act("cancel")}
              >
                {t("features.cancelRemainingBatches")}
              </button>
            ) : null}
            <button
              type="button"
              className="ghost-button"
              disabled={busy}
              onClick={() => {
                remember(null);
                setReview(null);
                setUncertain(false);
                setError(null);
                onChanged();
              }}
            >
              {t("features.backToRecords")}
            </button>
          </div>
        </>
      )}
    </section>
  );
}
