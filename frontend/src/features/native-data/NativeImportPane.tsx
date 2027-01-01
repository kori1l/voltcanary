import {
  ImportFormat,
  ImportMode,
  importFormatSchema,
  importModeSchema,
  nativeImportColumnsSchema,
} from "./nativeImportContract";
import { NativeImportStatus } from "./nativeImportStates";
import { t } from "../../i18n";
import i18n from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import { nativeDataApi, type Dataset, type ImportReview } from "./nativeDataApi";
import { importColumns, initialImportMapping, NativeImportMapping } from "./NativeImportMapping";
import { NativeImportReviewDetails } from "./NativeImportReviewDetails";
import { importDocument } from "./nativeImportDocument";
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
      const artifact = await nativeDataApi.uploadImport(file, crypto.randomUUID());
      const result = await nativeDataApi.prepareImport(
        dataset.id,
        crypto.randomUUID(),
        importDocument({ dataset, artifact, capabilities, columns, format, mode, delimiter }),
      );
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
            <NativeImportReviewDetails review={visible} dataset={dataset} uncertain={uncertain} />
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
