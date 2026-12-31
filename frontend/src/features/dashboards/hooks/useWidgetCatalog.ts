import { useState } from "react";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";
import { listWidgetTypes, type WidgetManifest } from "../../../dashboards/dashboardQueriesApi";
import { t as translate } from "../../../i18n";
import { registerManifestSizes } from "../model/widgetSizes";

/** Widget types that the dashboard service offers; loaded again for each dashboard. */
export function useWidgetCatalog(dashboardId: string) {
  const [manifests, setManifests] = useState<WidgetManifest[]>([]);
  const [catalogError, setCatalogError] = useState<string | null>(null);
  useTriggeredEffect([dashboardId], [], () => {
    const controller = new AbortController();
    void listWidgetTypes(controller.signal)
      .then((items) => {
        if (!controller.signal.aborted) {
          registerManifestSizes(items);
          setManifests(items);
        }
      })
      .catch((error) => {
        if (!controller.signal.aborted)
          setCatalogError(
            error instanceof Error ? error.message : translate("features.catalogUnavailable"),
          );
      });
    return () => controller.abort();
  });
  return { manifests, catalogError };
}
