/**
 * Offline review of the shared preview renderer with the fixtures of the component tests.
 * Open /dashboard-preview-review.html on the design server. No request leaves the page.
 */
import { createRoot } from "react-dom/client";
import { MemoryRouter } from "react-router-dom";
import { languageReady } from "./src/i18n";
import "./src/app/styles.css";
import "./src/features/dashboards/dashboard.css";
import "./src/aiAgent/assistant.css";
import "maplibre-gl/dist/maplibre-gl.css";
import { DashboardDefinitionPreview } from "./src/features/dashboards/components/DashboardDefinitionPreview";
import { answerPreview, previewDefinition } from "./src/test/dashboardPreviewFixtures";

window.fetch = answerPreview;
void languageReady.then(() => {
  createRoot(document.getElementById("root")!).render(
    <MemoryRouter>
      <DashboardDefinitionPreview definition={previewDefinition} />
    </MemoryRouter>,
  );
});
