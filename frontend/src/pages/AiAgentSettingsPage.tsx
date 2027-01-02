import { useTranslation } from "react-i18next";
import { ModelForm, ProviderModelForm } from "../aiAgent/ProviderModelForm";
import { useActionConfirmation } from "../components/useActionConfirmation";
import { ProviderConnectionForm, ProviderForm } from "../aiAgent/ProviderConnectionForm";
import { ModelProviderDetail } from "../aiAgent/ModelProviderDetail";
import { FormEvent, useEffect, useState, useEffectEvent } from "react";
import { Link } from "react-router-dom";
import {
  createModelConfig,
  createModelProvider,
  listModelProviderCapabilities,
  listModelProviders,
  ModelProvider,
  ModelProviderCapability,
} from "../aiAgent/modelProvidersApi";
import { codeLabel } from "../shared/codeLabel";

const EMPTY_PROVIDER_FORM: ProviderForm = {
  name: "",
  providerType: "OPENAI",
  baseUrl: "",
  apiKey: "",
  modelId: "gpt-5.4-mini",
  modelDisplayName: "GPT-5.4 Mini",
  temperature: "0.2",
  maxOutputTokens: "1800",
  timeoutMs: "30000",
  supportsJson: true,
  supportsTools: true,
  makeDefault: true,
};

const EMPTY_MODEL_FORM: ModelForm = {
  displayName: "",
  modelId: "",
  temperature: "0.2",
  maxOutputTokens: "1800",
  timeoutMs: "30000",
  supportsJson: true,
  supportsTools: false,
};

export function AiAgentSettingsPage() {
  const { t } = useTranslation();
  const [capabilities, setCapabilities] = useState<ModelProviderCapability[]>([]);
  const [providers, setProviders] = useState<ModelProvider[]>([]);
  const [selectedProviderId, setSelectedProviderId] = useState("");
  const [providerForm, setProviderForm] = useState<ProviderForm>(EMPTY_PROVIDER_FORM);
  const [modelForm, setModelForm] = useState<ModelForm>(EMPTY_MODEL_FORM);
  const confirmation = useActionConfirmation();
  const [loaded, setLoaded] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isBusy, setIsBusy] = useState(false);

  const selectedCapability = capabilities.find(
    (item) => item.providerType === providerForm.providerType,
  );
  const selectedProvider =
    providers.find((provider) => provider.id === selectedProviderId) ?? providers[0] ?? null;

  const loadInitial = useEffectEvent(load);
  useEffect(() => {
    void loadInitial();
  }, []);

  useEffect(() => {
    if (!selectedProviderId && providers[0]) {
      setSelectedProviderId(providers[0].id);
    }
  }, [providers, selectedProviderId]);

  async function load() {
    setError(null);
    try {
      const [capabilityResponse, providerResponse] = await Promise.all([
        listModelProviderCapabilities(),
        listModelProviders(),
      ]);
      setCapabilities(capabilityResponse);
      setProviders(providerResponse);
      setLoaded(true);
      if (capabilityResponse[0] && capabilities.length === 0) {
        applyCapability(capabilityResponse[0], EMPTY_PROVIDER_FORM);
      }
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("pages.failedToLoadModelSettings"),
      );
    }
  }

  function applyCapability(capability: ModelProviderCapability, base: ProviderForm = providerForm) {
    const firstModel = capability.suggestedModels[0];
    setProviderForm({
      ...base,
      apiKey: "",
      providerType: capability.providerType,
      baseUrl: capability.defaultBaseUrl,
      modelId: firstModel?.modelId ?? base.modelId,
      modelDisplayName: firstModel?.displayName ?? firstModel?.modelId ?? base.modelDisplayName,
      supportsJson: capability.supportsJson,
      supportsTools: capability.supportsTools,
    });
  }

  async function submitProvider(event: FormEvent) {
    event.preventDefault();
    if (isBusy || !selectedCapability) return;
    setIsBusy(true);
    setError(null);
    setMessage(null);
    try {
      const created = await createModelProvider({
        name: providerForm.name,
        providerType: providerForm.providerType,
        baseUrl: providerForm.baseUrl,
        apiKey: selectedCapability.apiKeyRequired ? providerForm.apiKey : undefined,
        modelId: providerForm.modelId,
        modelDisplayName: providerForm.modelDisplayName || providerForm.modelId,
        temperature: numberOrUndefined(providerForm.temperature),
        maxOutputTokens: integerOrUndefined(providerForm.maxOutputTokens),
        timeoutMs: integerOrUndefined(providerForm.timeoutMs),
        supportsJson: providerForm.supportsJson && selectedCapability.supportsJson,
        supportsTools: providerForm.supportsTools && selectedCapability.supportsTools,
        makeDefault: providerForm.makeDefault,
      });
      setMessage(t("pages.providerSaved"));
      setProviderForm({ ...providerForm, apiKey: "" });
      await load();
      setSelectedProviderId(created.id);
    } catch (requestError) {
      setError(
        requestError instanceof Error ? requestError.message : t("pages.failedToSaveProvider"),
      );
    } finally {
      setIsBusy(false);
    }
  }

  async function submitModel(event: FormEvent) {
    event.preventDefault();
    if (!selectedProvider || isBusy) return;
    setIsBusy(true);
    setError(null);
    setMessage(null);
    try {
      await createModelConfig(selectedProvider.id, {
        displayName: modelForm.displayName || modelForm.modelId,
        modelId: modelForm.modelId,
        enabled: true,
        makeDefault: selectedProvider.models.length === 0,
        temperature: numberOrUndefined(modelForm.temperature),
        maxOutputTokens: integerOrUndefined(modelForm.maxOutputTokens),
        timeoutMs: integerOrUndefined(modelForm.timeoutMs),
        supportsJson:
          modelForm.supportsJson &&
          Boolean(
            capabilities.find((item) => item.providerType === selectedProvider.providerType)
              ?.supportsJson,
          ),
        supportsTools:
          modelForm.supportsTools &&
          Boolean(
            capabilities.find((item) => item.providerType === selectedProvider.providerType)
              ?.supportsTools,
          ),
      });
      setModelForm(EMPTY_MODEL_FORM);
      setMessage(t("pages.modelAdded"));
      await load();
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : t("pages.failedToAddModel"));
    } finally {
      setIsBusy(false);
    }
  }

  async function providerAction(
    action: () => Promise<unknown>,
    success: string,
    review?: { object: string; impact: string },
  ) {
    if (
      isBusy ||
      (review &&
        (await confirmation.confirm({
          title: success.replace(/ updated| deleted/, ""),
          ...review,
        })) === null)
    )
      return;
    setIsBusy(true);
    setError(null);
    setMessage(null);
    try {
      await action();
      setMessage(success);
      await load();
    } catch (requestError) {
      setError(requestError instanceof Error ? requestError.message : t("pages.actionFailed"));
    } finally {
      setIsBusy(false);
    }
  }

  return (
    <>
      {confirmation.dialog}
      <header className="page-header page-header-row">
        <div>
          <h1>{t("pages.aiModelSettings")}</h1>
          <p>{t("pages.configureDirectModelProvidersForTheAiAgent")}</p>
        </div>
        <Link className="ghost-button button-link" to="/ai-agent">
          {t("pages.backToAgent")}
        </Link>
      </header>

      {error ? <div className="error-message">{error}</div> : null}
      {message ? <div className="success-message">{message}</div> : null}

      <section className="agent-settings-layout">
        <aside className="panel agent-provider-list">
          <div className="section-header">
            <div>
              <h2>{t("pages.providers")}</h2>
              <p>
                {loaded
                  ? t("features.valueConfigured", { value0: providers.length })
                  : t("pages.providerCountUnavailable")}
              </p>
            </div>
          </div>
          {loaded && providers.length === 0 ? (
            <div className="empty-state">
              <strong>{t("pages.noModelProviders")}</strong>
              <span>{t("pages.addOpenaiDeepseekOrAnotherOpenaiCompatibleEndpoint")}</span>
            </div>
          ) : null}
          {providers.map((provider) => (
            <button
              className={`agent-provider-card${selectedProvider?.id === provider.id ? " agent-provider-card-active" : ""}`}
              type="button"
              key={provider.id}
              onClick={() => setSelectedProviderId(provider.id)}
            >
              <span>{codeLabel(provider.providerType)}</span>
              <strong>{provider.name}</strong>
              <em>
                {provider.models.find((model) => model.isDefault)?.modelId ??
                  t("pages.noDefaultModel")}
              </em>
              {provider.isDefault ? <small>{t("features.default2")}</small> : null}
            </button>
          ))}
        </aside>

        <div className="agent-settings-main">
          <ProviderConnectionForm
            draft={providerForm}
            capabilities={capabilities}
            onChange={(update) => setProviderForm((current) => ({ ...current, ...update }))}
            onCapability={applyCapability}
            onSubmit={submitProvider}
            busy={isBusy}
          />

          {selectedProvider ? (
            <ModelProviderDetail
              provider={selectedProvider}
              busy={isBusy}
              onAction={providerAction}
              onChanged={load}
            >
              <ProviderModelForm
                draft={modelForm}
                capability={capabilities.find(
                  (item) => item.providerType === selectedProvider.providerType,
                )}
                busy={isBusy}
                onChange={setModelForm}
                onSubmit={submitModel}
              />
            </ModelProviderDetail>
          ) : null}
        </div>
      </section>
    </>
  );
}

function numberOrUndefined(value: string) {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : undefined;
}

function integerOrUndefined(value: string) {
  const parsed = Number.parseInt(value, 10);
  return Number.isFinite(parsed) ? parsed : undefined;
}
