import { useTranslation } from "react-i18next";
import { Link } from "react-router-dom";
import { openAssistant } from "../aiAgent/assistantWindowState";

/** The route opens the persistent application-level assistant; it does not own a second conversation. */
export function AiAgentPage() {
  const { t } = useTranslation();
  return (
    <>
      <header className="page-header">
        <h1>{t("pages.aiAssistant")}</h1>
        <p>{t("pages.askQuestionsAndCreateDashboardsInASeparateWindowChange")}</p>
      </header>
      <div className="action-row">
        <button className="primary-button" onClick={openAssistant}>
          {t("aiAgent.openAssistant")}
        </button>
        <Link to="/ai-agent/settings">{t("pages.modelAndProviderSettings")}</Link>
      </div>
    </>
  );
}
