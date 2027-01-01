import { useState } from "react";
import { useTranslation } from "react-i18next";
import { nativeDataApi, type Dataset } from "./nativeDataApi";
import { capabilitiesMatchHead, type DatasetCapabilities } from "./nativeCapabilityContract";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";

/** Locale refreshes only presentation metadata and preserves the active row editor. */
export function useNativeDatasetCapabilities(
  dataset: Dataset | null,
  enabled: boolean,
  refresh: number,
) {
  const { t, i18n } = useTranslation();
  const [capabilities, setCapabilities] = useState<DatasetCapabilities | null>(null);
  const [error, setError] = useState<string | null>(null);
  const id = dataset?.id;
  const schemaRevision = dataset?.schemaRevision;
  const generation = dataset?.generation;
  useTriggeredEffect(
    [refresh, i18n.resolvedLanguage],
    [id, schemaRevision, generation, enabled, t],
    () => {
      setCapabilities(null);
      setError(null);
      if (!enabled || id === undefined || schemaRevision === undefined || generation === undefined)
        return;
      const controller = new AbortController();
      void nativeDataApi
        .capabilities(id, controller.signal)
        .then((available) => {
          if (controller.signal.aborted) return;
          if (!capabilitiesMatchHead(available, { id, schemaRevision, generation })) {
            setError(t("features.tableCapabilitiesChangedOrAreUnsupportedRefreshRecordsTo"));
            return;
          }
          setCapabilities(available);
        })
        .catch(() => {
          if (!controller.signal.aborted)
            setError(t("features.tableCapabilitiesAreUnavailableRefreshRecordsToRetry"));
        });
      return () => controller.abort();
    },
  );
  return { capabilities, error };
}
