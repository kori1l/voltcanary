import type { ReactNode } from "react";
import { Trans, useTranslation } from "react-i18next";
import { ModelProviderAuthType } from "./agentToolContract";
import { codeLabel } from "../shared/codeLabel";
import {
  deleteModelConfig,
  deleteModelProvider,
  setDefaultModelConfig,
  setDefaultModelProvider,
  testModelProvider,
  type ModelProvider,
} from "./modelProvidersApi";
import { ProviderSecretRotation } from "./ProviderSecretRotation";

/** Limits that the agent service applies to a model without its own ones. */
const DEFAULT_MAX_OUTPUT_TOKENS = 1800;
const DEFAULT_TIMEOUT_MS = 30_000;

/** Connection state, secret and models of one provider; children add the form for a new model. */
export function ModelProviderDetail({
  provider,
  busy,
  onAction,
  onChanged,
  children,
}: {
  provider: ModelProvider;
  busy: boolean;
  onAction: (
    action: () => Promise<unknown>,
    success: string,
    review?: { object: string; impact: string },
  ) => Promise<void>;
  onChanged: () => Promise<void>;
  children: ReactNode;
}) {
  const { t } = useTranslation();
  return (
    <section className="panel agent-provider-detail">
      <div className="section-header">
        <div>
          <h2>{provider.name}</h2>
          <p>
            {codeLabel(provider.providerType)} - {provider.baseUrl}
          </p>
        </div>
        <div className="action-row">
          <button
            className="ghost-button"
            type="button"
            onClick={() =>
              void onAction(() => testModelProvider(provider.id), t("pages.providerTestCompleted"))
            }
            disabled={busy}
          >
            {t("pages.test")}
          </button>
          <button
            className="ghost-button"
            type="button"
            onClick={() =>
              void onAction(
                () => setDefaultModelProvider(provider.id),
                t("pages.defaultProviderUpdated"),
              )
            }
            disabled={busy || provider.isDefault}
          >
            {t("pages.setDefault")}
          </button>
          <button
            className="danger-button"
            type="button"
            onClick={() =>
              void onAction(() => deleteModelProvider(provider.id), t("pages.providerDeleted"), {
                object: provider.name,
                impact: t("pages.removeThisProviderAndItsModelConfigurationsFromFuture"),
              })
            }
            disabled={busy}
          >
            {t("devices.delete")}
          </button>
        </div>
      </div>
      <div className="agent-test-result">
        <span>
          <Trans
            i18nKey="pages.key2"
            values={{
              value0:
                provider.authType === ModelProviderAuthType.NONE
                  ? t("features.notRequired")
                  : provider.maskedSecretHint
                    ? t("pages.configured")
                    : t("pages.missing"),
            }}
          />
        </span>
        <span>
          <Trans
            i18nKey="pages.lastTest"
            values={{ value0: provider.lastTestStatus ?? t("aiAgent.providerNotTested") }}
          />
        </span>
        <span>{provider.lastTestMessage ?? t("pages.noTestResultYet")}</span>
      </div>
      <ProviderSecretRotation key={provider.id} provider={provider} onChanged={onChanged} />

      <div className="agent-model-table">
        <div className="agent-model-row agent-model-row-head">
          <span>{t("features.default2")}</span>
          <span>{t("devices.model")}</span>
          <span>{t("app.settings2")}</span>
          <span>{t("features.actions")}</span>
        </div>
        {provider.models.map((model) => (
          <article className="agent-model-row" key={model.id}>
            <span>{model.isDefault ? t("features.yes") : t("design.no")}</span>
            <div>
              <strong>{model.displayName}</strong>
              <small>{model.modelId}</small>
            </div>
            <span>
              <Trans
                i18nKey="pages.tokensConnectionMsResponseWithoutTimeLimit"
                values={{
                  value0: model.maxOutputTokens ?? DEFAULT_MAX_OUTPUT_TOKENS,
                  value1: model.timeoutMs ?? DEFAULT_TIMEOUT_MS,
                }}
              />
            </span>
            <div className="action-row">
              <button
                className="ghost-button"
                type="button"
                onClick={() =>
                  void onAction(
                    () => setDefaultModelConfig(provider.id, model.id),
                    t("pages.defaultModelUpdated"),
                  )
                }
                disabled={model.isDefault || busy}
              >
                {t("features.default2")}
              </button>
              <button
                className="danger-button"
                type="button"
                onClick={() =>
                  void onAction(
                    () => deleteModelConfig(provider.id, model.id),
                    t("pages.modelDeleted"),
                    {
                      object: `${provider.name}: ${model.displayName}`,
                      impact: t("pages.removeThisModelConfigurationFromFutureAssistantRequests"),
                    },
                  )
                }
                disabled={busy}
              >
                {t("devices.delete")}
              </button>
            </div>
          </article>
        ))}
      </div>

      {children}
    </section>
  );
}
