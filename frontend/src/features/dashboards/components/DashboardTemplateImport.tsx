import { useTranslation } from "react-i18next";
import { useRef, useState } from "react";
import { useNavigate } from "react-router-dom";
import { apiRequest } from "../../../api/client";
import { commandKey, type DashboardMetadata } from "../../../dashboards/dashboardsApi";
export function DashboardTemplateImport() {
  const { t } = useTranslation();
  const [source, setSource] = useState(""),
    [reviewed, setReviewed] = useState(false),
    [busy, setBusy] = useState(false),
    [error, setError] = useState<string | null>(null);
  const lock = useRef(false),
    navigate = useNavigate();
  async function importTemplate() {
    if (lock.current || !reviewed) return;
    lock.current = true;
    setBusy(true);
    try {
      const definition = JSON.parse(source);
      const item = await apiRequest<DashboardMetadata>("/dashboards/import", {
        method: "POST",
        headers: { "Idempotency-Key": commandKey() },
        body: JSON.stringify({ definition, reviewed }),
      });
      navigate(`/dashboards/${item.id}/edit`);
    } catch (e) {
      setError(e instanceof Error ? e.message : t("features.importFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <section>
      <p>
        {t("features.importedWidgetsRequireNewResourceBindingsResourceGrantsTelemetryNavigation")}
      </p>
      <label>
        {t("features.templateJson")}{" "}
        <textarea
          value={source}
          maxLength={500000}
          onChange={(e) => {
            setSource(e.target.value);
            setReviewed(false);
          }}
        />
      </label>
      <label>
        <input type="checkbox" checked={reviewed} onChange={(e) => setReviewed(e.target.checked)} />{" "}
        {t("features.iReviewedThisTemplateAndWillBindMyAuthorizedResources")}
      </label>
      <button
        type="button"
        disabled={busy || !reviewed || !source}
        onClick={() => void importTemplate()}
      >
        {t("features.importPrivateDraft")}
      </button>
      {error ? <p role="alert">{error}</p> : null}
    </section>
  );
}
