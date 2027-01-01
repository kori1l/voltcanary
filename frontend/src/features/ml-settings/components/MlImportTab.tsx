import { CommandPhase, useEntityCommands } from "../../../components/useEntityCommands";
import { type MessageKey } from "../../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useRef, useState } from "react";
import { CommandFeedback } from "../../../components/CommandFeedback";
import { markWorkflowDraftSaved } from "../../../components/workflowDraftContext";
import { importMlDataset } from "../../../analytics/mlDatasetsApi";
import type { MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import { readPreviewRows } from "../model/importPreview";
const mappingFields: readonly (readonly [string, MessageKey, boolean])[] = [
  ["timestampColumn", "features.timestamp", true],
  ["deviceKeyColumn", "features.externalDeviceKey", true],
  ["metricNameColumn", "features.metricName", true],
  ["metricValueColumn", "features.metricValue", true],
  ["unitColumn", "features.unit", false],
  ["labelColumn", "features.label2", false],
  ["existingDeviceIdColumn", "features.existingDeviceId", false],
  ["deviceTypeColumn", "devices.deviceType", false],
];
export function MlImportTab({
  onImported,
  setError,
  existingDatasets = [],
  refreshRecords,
}: {
  existingDatasets?: MlDatasetSummary[];
  refreshRecords?: () => Promise<unknown>;
  onImported: (summary: string) => Promise<void>;
  setError: (value: string | null) => void;
}) {
  const { t } = useTranslation();
  const commands = useEntityCommands();
  const submitted = useRef<{ name: string; ids: Set<string> } | null>(null);
  const summary = useRef<string | null>(null);
  const [kind, setKind] = useState<"csv" | "jsonl">("csv");
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<ReturnType<typeof readPreviewRows> | null>(null);
  const [mappingText, setMappingText] = useState(
    JSON.stringify(
      { mappingVersion: "ui-mapping-v1", allowPartialAcceptance: true, metadataColumns: [] },
      null,
      2,
    ),
  );
  const [error, setLocalError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const pending = useRef(false);
  useEffect(() => {
    let live = true;
    setPreview(null);
    if (!file) return;
    file
      .slice(0, 262144)
      .text()
      .then((text) => {
        if (!live) return;
        const bounded = file.size > 262144 ? text.slice(0, text.lastIndexOf("\n")) : text;
        setPreview(readPreviewRows(bounded, kind));
        setLocalError(null);
      })
      .catch((error) => {
        if (live) setLocalError(safeMlError(error));
      });
    return () => {
      live = false;
    };
  }, [file, kind]);
  let mapping: Record<string, unknown> | null = null;
  try {
    const parsed: unknown = JSON.parse(mappingText);
    if (parsed && typeof parsed === "object" && !Array.isArray(parsed))
      mapping = parsed as Record<string, unknown>;
  } catch {
    /* keep invalid draft */
  }
  const missing = mappingFields.filter(
    ([key, , required]) =>
      required &&
      (!mapping ||
        typeof mapping[key] !== "string" ||
        !preview?.columns.includes(mapping[key] as string)),
  );
  return (
    <form
      className="panel form-stack"
      data-draft-id="ml-import"
      onSubmit={async (event) => {
        event.preventDefault();
        if (
          !file ||
          !mapping ||
          missing.length ||
          !preview?.rows.length ||
          pending.current ||
          commands.isBlocked("import:create")
        )
          return;
        pending.current = true;
        setBusy(true);
        setLocalError(null);
        submitted.current = {
          name,
          ids: new Set(existingDatasets.map((dataset) => dataset.datasetVersionId)),
        };
        summary.current = null;
        try {
          await commands.run("import:create", {
            label: t("features.importDataset"),
            nonIdempotent: true,
            mutate: () => importMlDataset(kind, file, mapping, name, description),
            onCommitted: (response) => {
              summary.current = t(
                "features.importedValueRowsValueRejectedReviewRejectedRowDetails",
                {
                  value0: response.acceptedRows,
                  value1: response.rejectedRows,
                  value2: (response.validationMessages ?? []).join("; "),
                },
              );
              markWorkflowDraftSaved("ml-import");
            },
            refresh: async () =>
              summary.current ? onImported(summary.current) : refreshRecords?.(),
          });
        } catch (error) {
          const message = safeMlError(error);
          setLocalError(message);
          setError(message);
        } finally {
          pending.current = false;
          setBusy(false);
        }
      }}
    >
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["import:create"]?.phase === CommandPhase.UNKNOWN_RESULT ? (
        <div>
          <p>{t("features.reviewDatasetVersionsBeforeImportingAgainMatchingNamesDoNot")}</p>
          {existingDatasets
            .filter(
              (dataset) =>
                submitted.current &&
                dataset.name === submitted.current.name &&
                !submitted.current.ids.has(dataset.datasetVersionId),
            )
            .map((dataset) => (
              <button
                type="button"
                key={dataset.datasetVersionId}
                onClick={() =>
                  commands.reconcile("import:create", { id: dataset.datasetVersionId })
                }
              >
                <Trans
                  i18nKey="features.useMatchingDataset2"
                  values={{ value0: dataset.name, value1: dataset.datasetVersionId }}
                />
              </button>
            ))}
        </div>
      ) : null}
      <h2>{t("features.externalDatasetImport")}</h2>
      <p>{t("features.previewReadsAtMost256KibAndShows20Rows")}</p>
      <div className="form-grid-two">
        <label>
          {t("features.fileType")}{" "}
          <select
            value={kind}
            disabled={busy}
            onChange={(event) => setKind(event.target.value as "csv" | "jsonl")}
          >
            <option value="csv">{t("features.csv")}</option>
            <option value="jsonl">{t("features.jsonl")}</option>
          </select>
        </label>
        <label>
          {t("features.datasetName")}{" "}
          <input
            required
            value={name}
            disabled={busy}
            onChange={(event) => setName(event.target.value)}
          />
        </label>
        <label>
          {t("features.description")}{" "}
          <input
            value={description}
            disabled={busy}
            onChange={(event) => setDescription(event.target.value)}
          />
        </label>
        <label>
          {t("features.datasetFile")}{" "}
          <input
            type="file"
            accept=".csv,.jsonl,text/csv,application/x-ndjson"
            disabled={busy}
            onChange={(event) => setFile(event.target.files?.[0] ?? null)}
          />
        </label>
      </div>
      <fieldset>
        <legend>{t("features.columnMapping")}</legend>
        <div className="form-grid-two">
          {mappingFields.map(([key, label, required]) => (
            <label key={key}>
              {t(label)}
              {required ? " *" : ""}
              <select
                value={typeof mapping?.[key] === "string" ? (mapping[key] as string) : ""}
                disabled={!preview || !mapping || busy}
                onChange={(event) => {
                  const next = { ...mapping };
                  if (event.target.value) next[key] = event.target.value;
                  else delete next[key];
                  setMappingText(JSON.stringify(next, null, 2));
                }}
              >
                <option value="">
                  {required ? t("features.chooseColumn") : t("features.notMapped")}
                </option>
                {preview?.columns.map((column) => (
                  <option key={column}>{column}</option>
                ))}
              </select>
            </label>
          ))}
        </div>
      </fieldset>
      {preview ? (
        <div
          className="console-table-region"
          role="region"
          aria-label={t("features.datasetFilePreview")}
          tabIndex={0}
        >
          <table>
            <thead>
              <tr>
                {preview.columns.map((column) => (
                  <th key={column}>{column}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {preview.rows.map((row, index) => (
                <tr key={index}>
                  {preview.columns.map((column) => (
                    <td key={column}>{String(row[column] ?? "")}</td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}
      <details>
        <summary>{t("features.advancedMappingJson")}</summary>
        <label>
          {t("features.schemaMappingJson")}{" "}
          <textarea
            className="ml-json-editor"
            disabled={busy}
            value={mappingText}
            onChange={(event) => setMappingText(event.target.value)}
          />
        </label>
      </details>
      {!mapping ? (
        <p className="error-message">{t("features.mappingMustBeAJsonObject")}</p>
      ) : missing.length ? (
        <p className="status-note">
          <Trans
            i18nKey="features.mapRequiredFields2"
            values={{ value0: missing.map(([, label]) => label).join(", ") }}
          />
        </p>
      ) : null}
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
      <button
        className="primary-button"
        disabled={
          busy ||
          commands.isBlocked("import:create") ||
          !file ||
          !mapping ||
          missing.length > 0 ||
          !preview?.rows.length
        }
      >
        {busy ? t("features.importing") : t("features.importDataset")}
      </button>
    </form>
  );
}
