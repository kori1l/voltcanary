import { useTranslation } from "react-i18next";
import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { Dialog } from "../../components/Dialog";
import { requestDeviceDeletion } from "../devicesApi";

export function DeviceDeletionAction({
  deviceId,
  name,
  disabled = false,
}: {
  deviceId: string;
  name: string;
  disabled?: boolean;
}) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const [open, setOpen] = useState(false),
    [deleteHistory, setDeleteHistory] = useState(false),
    [busy, setBusy] = useState(false),
    [error, setError] = useState<string | null>(null);
  async function remove() {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      await requestDeviceDeletion(deviceId, deleteHistory);
      setOpen(false);
      navigate("/devices/deletions");
    } catch (err) {
      setError(err instanceof Error ? err.message : t("devices.unableToDeleteDeviceTryAgain"));
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      <button
        type="button"
        className="danger-button"
        disabled={disabled || busy}
        onClick={() => {
          setOpen(true);
          setError(null);
          setDeleteHistory(false);
        }}
      >
        {t("devices.deleteDevice")}
      </button>
      {open ? (
        <Dialog
          title={t("devices.deleteDevice")}
          busy={busy}
          onClose={() => setOpen(false)}
          footer={
            <>
              <button
                type="button"
                className="ghost-button"
                disabled={busy}
                onClick={() => setOpen(false)}
              >
                {t("devices.cancel")}
              </button>
              <button
                type="button"
                className="danger-button"
                disabled={busy}
                onClick={() => void remove()}
              >
                {busy
                  ? t("devices.deleting")
                  : deleteHistory
                    ? t("devices.deleteDeviceAndHistory")
                    : t("devices.deleteDeviceKeepHistory")}
              </button>
            </>
          }
        >
          <p>
            <strong>{name}</strong>
          </p>
          <p>{t("devices.theDeviceWillBeRemovedFromTheListAndMap")}</p>
          <fieldset disabled={busy}>
            <legend>{t("devices.whatShouldHappenToTheHistory")}</legend>
            <label>
              <input
                type="radio"
                name="device-history-policy"
                checked={!deleteHistory}
                onChange={() => setDeleteHistory(false)}
              />{" "}
              {t("devices.keepHistoryForTheDeletedDevice")}
            </label>
            <label>
              <input
                type="radio"
                name="device-history-policy"
                checked={deleteHistory}
                onChange={() => setDeleteHistory(true)}
              />{" "}
              {t("devices.deleteHistoryWithTheDevice")}
            </label>
          </fieldset>
          {deleteHistory ? (
            <p className="error-message">
              {t("devices.measurementAndEventHistoryWillBePermanentlyDeleted")}
            </p>
          ) : null}
          {error ? (
            <p role="alert" className="error-message">
              {error}
            </p>
          ) : null}
        </Dialog>
      ) : null}
    </>
  );
}
