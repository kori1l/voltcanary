import { useTranslation } from "react-i18next";
import { FormEvent } from "react";
import { ModelProviderCapability } from "./modelProvidersApi";

export type ModelForm = {
  displayName: string;
  modelId: string;
  temperature: string;
  maxOutputTokens: string;
  timeoutMs: string;
  supportsJson: boolean;
  supportsTools: boolean;
};
export function ProviderModelForm({
  draft,
  capability,
  busy,
  onChange,
  onSubmit,
}: {
  draft: ModelForm;
  capability?: ModelProviderCapability;
  busy: boolean;
  onChange: (value: ModelForm) => void;
  onSubmit: (event: FormEvent) => void;
}) {
  const { t } = useTranslation();
  const patch = (value: Partial<ModelForm>) => onChange({ ...draft, ...value });
  return (
    <form className="form-stack" onSubmit={onSubmit}>
      <h3>{t("aiAgent.addModel")}</h3>
      <div className="form-grid-two">
        <label>
          {t("aiAgent.modelId")}{" "}
          <input
            required
            value={draft.modelId}
            onChange={(event) => patch({ modelId: event.target.value })}
          />
        </label>
        <label>
          {t("aiAgent.modelLabel")}{" "}
          <input
            value={draft.displayName}
            onChange={(event) => patch({ displayName: event.target.value })}
          />
        </label>
      </div>
      <details>
        <summary>{t("aiAgent.advancedModelSettings")}</summary>
        <div className="form-grid-three">
          <label>
            {t("aiAgent.temperature")}{" "}
            <input
              type="number"
              min="0"
              max="2"
              step="0.1"
              value={draft.temperature}
              onChange={(event) => patch({ temperature: event.target.value })}
            />
          </label>
          <label>
            {t("aiAgent.maxOutputTokens")}{" "}
            <input
              type="number"
              min="128"
              max="32000"
              value={draft.maxOutputTokens}
              onChange={(event) => patch({ maxOutputTokens: event.target.value })}
            />
          </label>
          <label>
            {t("aiAgent.connectionTimeoutSeconds")}
            <input
              type="number"
              min="1"
              max="120"
              value={Number(draft.timeoutMs) / 1000}
              onChange={(event) => patch({ timeoutMs: String(Number(event.target.value) * 1000) })}
            />
          </label>
        </div>
        <label>
          <input
            type="checkbox"
            disabled={!capability?.supportsJson}
            checked={draft.supportsJson && Boolean(capability?.supportsJson)}
            onChange={(event) => patch({ supportsJson: event.target.checked })}
          />{" "}
          {t("aiAgent.jsonResponsesSupportedByProvider")}
        </label>
        <label>
          <input
            type="checkbox"
            disabled={!capability?.supportsTools}
            checked={draft.supportsTools && Boolean(capability?.supportsTools)}
            onChange={(event) => patch({ supportsTools: event.target.checked })}
          />{" "}
          {t("aiAgent.toolsSupportedByProvider")}
        </label>
      </details>
      <button className="primary-button" disabled={busy || !draft.modelId.trim() || !capability}>
        {t("aiAgent.addModel")}
      </button>
    </form>
  );
}
