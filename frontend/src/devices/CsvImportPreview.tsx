import { t } from "../i18n";

import { Trans, useTranslation } from "react-i18next";
import { useMemo, useState } from "react";
import { downloadText } from "./details/deviceDetailsFormatting";

export function inspectImportCsv(text: string, columns: string[]) {
  const lines = text.replace(/^\uFEFF/, "").split(/\r?\n/);
  const errors: string[] = [];
  if (lines[0]?.trim() !== columns.join(","))
    errors.push(t("devices.headerMustBeValue", { value0: columns.join(",") }));
  const rows = lines.slice(1).flatMap((line, index) => {
    if (!line.trim()) return [];
    const values = line.split(",");
    const rowErrors: string[] = [];
    if (values.length !== columns.length)
      rowErrors.push(t("devices.expectedValueColumns", { value0: columns.length }));
    if (line.includes('"'))
      rowErrors.push(t("devices.quotedFieldsAreUnsupportedByTheCurrentImportApi"));
    if (!values[0]?.trim()) rowErrors.push(t("devices.valueIsRequired", { value0: columns[0] }));
    if (!values[1]?.trim()) rowErrors.push(t("devices.valueIsRequired", { value0: columns[1] }));
    return [{ line: index + 2, values, errors: rowErrors }];
  });
  if (!rows.length) errors.push(t("devices.addAtLeastOneDataRow"));
  return { rows, errors, valid: errors.length === 0 && rows.every((row) => !row.errors.length) };
}

export function CsvImportPreview({
  text,
  onChange,
  columns,
  example,
  busy = false,
  onValidityChange,
}: {
  text: string;
  onChange: (value: string) => void;
  columns: string[];
  example: string;
  busy?: boolean;
  onValidityChange?: (valid: boolean) => void;
}) {
  const { t } = useTranslation();
  const [fileError, setFileError] = useState<string | null>(null);
  const preview = useMemo(() => inspectImportCsv(text, columns), [text, columns]);
  // Callers use the same pure validator before submitting; preview never changes the payload.
  void onValidityChange;
  return (
    <div className="form-stack">
      <p>{t("devices.previewValidatesTheCurrentApiFormatLocallyImportSendsThese")}</p>
      <button
        type="button"
        className="ghost-button"
        onClick={() =>
          downloadText(`${columns.join(",")}\n${example}\n`, "import-template.csv", "text/csv")
        }
      >
        {t("devices.downloadCsvTemplate")}
      </button>
      <label>
        {t("devices.csvFile")}{" "}
        <input
          type="file"
          accept=".csv,text/csv"
          disabled={busy}
          onChange={async (event) => {
            const file = event.target.files?.[0];
            if (!file) return;
            try {
              if (file.size > 2_000_000) throw new Error(t("devices.chooseACsvSmallerThan2Mb"));
              onChange(await file.text());
              setFileError(null);
            } catch (error) {
              setFileError(error instanceof Error ? error.message : t("devices.cannotReadFile"));
            }
          }}
        />
      </label>
      {fileError ? (
        <p className="error-message" role="alert">
          {fileError}
        </p>
      ) : null}
      <details>
        <summary>{t("devices.advancedPasteOrEditCsv")}</summary>
        <label>
          {t("devices.csvContents")}{" "}
          <textarea
            className="csv-textarea"
            disabled={busy}
            value={text}
            onChange={(event) => onChange(event.target.value)}
          />
        </label>
      </details>
      {preview.errors.map((error) => (
        <p className="status-note" key={error}>
          {error}
        </p>
      ))}
      {preview.rows.length ? (
        <div
          className="console-table-region"
          role="region"
          aria-label={t("devices.csvPreview")}
          tabIndex={0}
        >
          <table>
            <thead>
              <tr>
                <th>{t("devices.line")}</th>
                {columns.map((column) => (
                  <th key={column}>{column}</th>
                ))}
                <th>{t("devices.validation")}</th>
              </tr>
            </thead>
            <tbody>
              {preview.rows.slice(0, 50).map((row) => (
                <tr key={row.line}>
                  <td>{row.line}</td>
                  {columns.map((_, index) => (
                    <td key={index}>{row.values[index] || "—"}</td>
                  ))}
                  <td>{row.errors.join("; ") || t("devices.formatValid")}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <p>
            <Trans
              i18nKey="devices.rowsShowingFirst50ServerChecksReferencesAndPermissions2"
              values={{ value0: preview.rows.length }}
            />
          </p>
        </div>
      ) : null}
    </div>
  );
}
