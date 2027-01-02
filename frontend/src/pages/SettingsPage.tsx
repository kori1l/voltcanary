import { codeLabel } from "../shared/codeLabel";
import { ResourceStatus, useSectionResource } from "../components/useSectionResource";
import { UserRole } from "../auth/identityStates";
import { UsageAllowance } from "../shared/UsageAllowance";
import { useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { me, MeResponse, requestEmailVerification } from "../auth/authApi";
import { NotificationChannelSettings } from "../features/notifications/NotificationChannelSettings";
import { NotificationPreferenceSettings } from "../features/notifications/NotificationPreferenceSettings";
import { PasswordChangeForm } from "../auth/PasswordChangeForm";
import { SectionFeedback } from "../components/SectionFeedback";
import { PersonalSessionControls } from "../auth/PersonalSessionControls";

export function SettingsPage() {
  const { t } = useTranslation();
  const profileSection = useSectionResource<MeResponse>();
  const profile = profileSection.data;
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);

  useEffect(() => {
    void profileSection.load(me);
  }, [profileSection.load]);

  async function load() {
    await profileSection.load(me);
  }

  async function run(action: () => Promise<void>) {
    setIsBusy(true);
    setMessage(null);
    setError(null);
    try {
      await action();
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : t("pages.requestFailed"));
    } finally {
      setIsBusy(false);
    }
  }

  async function verifyEmail() {
    if (!profile) {
      return;
    }
    await run(async () => {
      const response = await requestEmailVerification(profile.email);
      setMessage(response.message);
    });
  }

  return (
    <>
      <header className="page-header page-header-row">
        <div>
          <h1>{t("app.settings2")}</h1>
          <p>{t("pages.accountSecurityAndNotificationRouting")}</p>
        </div>
        <button
          className="ghost-button"
          type="button"
          onClick={() => void load()}
          disabled={isBusy}
        >
          {t("features.refresh")}
        </button>
      </header>

      {message ? <div className="success-message account-message">{message}</div> : null}
      {error ? <div className="error-message account-message">{error}</div> : null}
      <SectionFeedback
        resource={profileSection}
        label={t("pages.profile")}
        onRetry={() => void load()}
      />

      <UsageAllowance />
      <section className="settings-grid">
        <section className="panel">
          <div className="section-header">
            <div>
              <h2>{t("devices.profile")}</h2>
              <p>
                {profile
                  ? `${profile.email} / ${codeLabel(profile.role)}`
                  : profileSection.status === ResourceStatus.LOADING
                    ? t("pages.loadingProfile")
                    : t("pages.profileUnavailable")}
              </p>
            </div>
          </div>
          <dl className="detail-list">
            <div>
              <dt>{t("pages.email")}</dt>
              <dd>{profile?.email ?? t("aiAgent.unavailable")}</dd>
            </div>
            <div>
              <dt>{t("features.role")}</dt>
              <dd>{profile ? codeLabel(profile.role) : t("devices.unknown")}</dd>
            </div>
            <div>
              <dt>{t("devices.status")}</dt>
              <dd>{profile ? codeLabel(profile.status) : t("devices.unknown")}</dd>
            </div>
            <div>
              <dt>{t("pages.emailVerification")}</dt>
              <dd>
                {profile
                  ? profile.emailVerified
                    ? t("pages.verified")
                    : t("pages.notVerified")
                  : t("aiAgent.unavailable")}
              </dd>
            </div>
          </dl>
          <div className="action-row action-row-start">
            <button
              className="ghost-button"
              type="button"
              onClick={() => void verifyEmail()}
              disabled={isBusy || !profile || profile.emailVerified}
            >
              {t("pages.verifyEmail")}
            </button>
            {profile?.role === UserRole.ADMIN ? (
              <Link className="ghost-button button-link" to="/ai-agent/settings">
                {t("pages.aiModelSettings2")}
              </Link>
            ) : null}
          </div>
        </section>

        <section className="panel">
          <div className="section-header">
            <div>
              <h2>{t("pages.security")}</h2>
              <p>{t("pages.changeYourPassword")}</p>
            </div>
          </div>
          <PasswordChangeForm />
          <PersonalSessionControls />
        </section>

        <section className="panel">
          <div className="section-header">
            <div>
              <h2>{t("pages.machineLearning")}</h2>
              <p>
                {t("pages.datasetsImportsLabelsTrainingRunsModelRegistryDeploymentPoliciesAnd")}
              </p>
            </div>
          </div>
          <div className="detail-list">
            <div>
              <dt>{t("features.workspace")}</dt>
              <dd>{t("pages.productionMlModule")}</dd>
            </div>
            <div>
              <dt>{t("pages.sections")}</dt>
              <dd>{t("pages.settingsDatasetsImportLabelsTrainingModelsPoliciesMonitoring")}</dd>
            </div>
          </div>
          <div className="action-row action-row-start">
            <Link className="primary-button button-link" to="/settings/ml">
              {t("pages.openMlSettings")}
            </Link>
          </div>
        </section>
      </section>

      <NotificationChannelSettings />
      <NotificationPreferenceSettings />
    </>
  );
}
