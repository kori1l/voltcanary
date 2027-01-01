import { useState } from "react";
import { useTranslation } from "react-i18next";
import { Dialog, DialogClose } from "../components/Dialog";
import { CsvImportPreview, inspectImportCsv } from "./CsvImportPreview";
import { importDevicesCsv } from "./devicesApi";

const CSV_COLUMNS = ["name", "type", "locationId", "manufacturer", "model"];
const CSV_HEADER = CSV_COLUMNS.join(",");

/** Imports devices from pasted CSV and reports the rows that the server refused. */
export function DeviceCsvImportDialog({
  onClose,
  onImported,
}: {
  onClose: () => void;
  onImported: () => Promise<unknown>;
}) {
  const { t } = useTranslation();
  const [text, setText] = useState(`${CSV_HEADER}\n`);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const { valid } = inspectImportCsv(text, CSV_COLUMNS);

  async function importRows() {
    if (!valid || busy) return;
    setError(null);
    setMessage(null);
    setBusy(true);
    try {
      const response = await importDevicesCsv(text);
      setMessage(
        response.errors.length > 0
          ? t("devices.importedValueValue", {
              value0: response.importedCount,
              value1: response.errors.join("; "),
            })
          : t("pages.importedValueDevices", { value0: response.importedCount }),
      );
      await onImported();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : t("pages.failedToImportDevices"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog
      title={t("pages.importDevices")}
      onClose={onClose}
      dirty={text.trim() !== CSV_HEADER}
      busy={busy}
      footer={
        <>
          <DialogClose />
          <button
            className="primary-button"
            type="button"
            onClick={() => void importRows()}
            disabled={busy || !valid}
          >
            {busy ? t("pages.importing") : t("pages.importDevices")}
          </button>
        </>
      }
    >
      <p>{t("pages.csvHeaderNameTypeLocationidManufacturerModel")}</p>
      <div className="form-stack">
        <CsvImportPreview
          text={text}
          onChange={setText}
          columns={CSV_COLUMNS}
          example="Kitchen fridge,FRIDGE,replace-with-location-id,Bosch,Example"
          busy={busy}
        />
        {error ? (
          <div className="error-message" role="alert">
            {error}
          </div>
        ) : null}
        {message ? (
          <div className="status-note" role="status">
            {message}
          </div>
        ) : null}
      </div>
    </Dialog>
  );
}
