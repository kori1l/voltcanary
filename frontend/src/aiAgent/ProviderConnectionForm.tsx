import { useTranslation } from "react-i18next";
import { FormEvent } from "react";
import { ModelProviderCapability } from "./modelProvidersApi";
export type ProviderForm = {
  name: string;
  providerType: string;
  baseUrl: string;
  apiKey: string;
  modelId: string;
  modelDisplayName: string;
  temperature: string;
  maxOutputTokens: string;
  timeoutMs: string;
  supportsJson: boolean;
  supportsTools: boolean;
  makeDefault: boolean;
};
export function ProviderConnectionForm({
  draft,
  capabilities,
  onChange,
  onCapability,
  onSubmit,
  busy,
}: {
  draft: ProviderForm;
  capabilities: ModelProviderCapability[];
  onChange: (update: Partial<ProviderForm>) => void;
  onCapability: (capability: ModelProviderCapability) => void;
  onSubmit: (event: FormEvent) => void;
  busy: boolean;
}) {
  const { t } = useTranslation();
  const capability = capabilities.find((item) => item.providerType === draft.providerType);
  return (
    <form className="panel form-stack" onSubmit={onSubmit}>
      <h2>{t("aiAgent.addProvider")}</h2>
      <fieldset>
        <legend>{t("aiAgent.connection")}</legend>
        <div className="form-grid-two">
          <label>
            {t("aiAgent.provider2")}{" "}
            <select
              value={draft.providerType}
              onChange={(event) => {
                const next = capabilities.find((item) => item.providerType === event.target.value);
                if (next) onCapability(next);
              }}
            >
              {capabilities.map((capability) => (
                <option key={capability.providerType} value={capability.providerType}>
                  {capability.displayName}
                </option>
              ))}
            </select>
          </label>
          <label>
            {t("aiAgent.providerName")}{" "}
            <input
              required
              value={draft.name}
              onChange={(event) => onChange({ name: event.target.value })}
            />
          </label>
          <label>
            {t("aiAgent.baseUrl")}{" "}
            <input
              type="url"
              disabled={!capability?.supportsCustomBaseUrl}
              value={draft.baseUrl}
              onChange={(event) => onChange({ baseUrl: event.target.value })}
            />
          </label>
          {capability?.apiKeyRequired ? (
            <label>
              {t("aiAgent.apiKey")}{" "}
              <input
                type="password"
                autoComplete="off"
                required
                value={draft.apiKey}
                onChange={(event) => onChange({ apiKey: event.target.value })}
              />
            </label>
          ) : (
            <p>{t("aiAgent.thisProviderDoesNotRequireAnApiKey")}</p>
          )}
        </div>
      </fieldset>
      <fieldset>
        <legend>{t("aiAgent.defaultModel")}</legend>
        <div className="form-grid-two">
          <label>
            {t("aiAgent.modelId")}{" "}
            <input
              required
              list="provider-models"
              value={draft.modelId}
              onChange={(event) => onChange({ modelId: event.target.value })}
            />
            <datalist id="provider-models">
              {capability?.suggestedModels.map((model) => (
                <option key={model.modelId} value={model.modelId}>
                  {model.displayName}
                </option>
              ))}
            </datalist>
          </label>
          <label>
            {t("aiAgent.modelLabel")}{" "}
            <input
              value={draft.modelDisplayName}
              onChange={(event) => onChange({ modelDisplayName: event.target.value })}
            />
          </label>
        </div>
      </fieldset>
      <details>
        <summary>{t("aiAgent.advancedModelTuning")}</summary>
        <div className="form-grid-two">
          <label>
            {t("aiAgent.temperature")}{" "}
            <input
              type="number"
              min="0"
              max="2"
              step="0.1"
              value={draft.temperature}
              onChange={(event) => onChange({ temperature: event.target.value })}
            />
          </label>
          <label>
            {t("aiAgent.maximumOutputTokens")}{" "}
            <input
              type="number"
              min="128"
              max="32000"
              value={draft.maxOutputTokens}
              onChange={(event) => onChange({ maxOutputTokens: event.target.value })}
            />
          </label>
          <label>
            {t("aiAgent.connectionTimeoutSeconds")}
            <input
              type="number"
              min="1"
              max="120"
              step="1"
              value={Number(draft.timeoutMs) / 1000}
              onChange={(event) =>
                onChange({ timeoutMs: String(Number(event.target.value) * 1000) })
              }
            />
          </label>
        </div>
        <label className="checkbox-row">
          <input
            type="checkbox"
            disabled={!capability?.supportsJson}
            checked={draft.supportsJson && Boolean(capability?.supportsJson)}
            onChange={(event) => onChange({ supportsJson: event.target.checked })}
          />{" "}
          {t("aiAgent.jsonMode")}{" "}
          {capability?.supportsJson ? t("aiAgent.supported") : t("aiAgent.unsupported")}
        </label>
        <label className="checkbox-row">
          <input
            type="checkbox"
            disabled={!capability?.supportsTools}
            checked={draft.supportsTools && Boolean(capability?.supportsTools)}
            onChange={(event) => onChange({ supportsTools: event.target.checked })}
          />{" "}
          {t("aiAgent.toolSupport")}{" "}
          {capability?.supportsTools ? t("aiAgent.supported") : t("aiAgent.unsupported")}
        </label>
      </details>
      <label className="checkbox-row">
        <input
          type="checkbox"
          checked={draft.makeDefault}
          onChange={(event) => onChange({ makeDefault: event.target.checked })}
        />{" "}
        {t("aiAgent.setAsDefault")}
      </label>
      <button className="primary-button" disabled={busy || !capability}>
        {busy ? t("aiAgent.saving") : t("aiAgent.saveProvider")}
      </button>
    </form>
  );
}
