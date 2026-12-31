import { ModelProviderAuthType } from "./agentToolContract";
import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import { ModelProvider, rotateModelProviderSecret } from "./modelProvidersApi";
import { useActionConfirmation } from "../components/useActionConfirmation";
export function ProviderSecretRotation({
  provider,
  onChanged,
}: {
  provider: ModelProvider;
  onChanged: () => Promise<void>;
}) {
  const { t } = useTranslation();
  const [key, setKey] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const confirmation = useActionConfirmation();
  if (provider.authType === ModelProviderAuthType.NONE)
    return <p className="status-note">{t("aiAgent.thisProviderDoesNotRequireAnApiCredential")}</p>;
  return (
    <section className="form-stack">
      {confirmation.dialog}
      <h3>{t("aiAgent.providerCredential")}</h3>
      <p>
        <Trans
          i18nKey="aiAgent.replacementIsHeldOnlyInThisFormUntilSubmission2"
          values={{
            value0: provider.maskedSecretHint
              ? t("aiAgent.credentialConfigured")
              : t("aiAgent.credentialMissing"),
          }}
        />
      </p>
      <label>
        {t("aiAgent.replacementApiKey")}{" "}
        <input
          type="password"
          autoComplete="off"
          value={key}
          disabled={busy}
          onChange={(event) => {
            setKey(event.target.value);
            setSaved(false);
          }}
        />
      </label>
      <button
        className="ghost-button"
        type="button"
        disabled={busy || !key.trim()}
        onClick={async () => {
          if (
            (await confirmation.confirm({
              title: t("aiAgent.rotateProviderCredential"),
              object: provider.name,
              impact: t("aiAgent.replacesTheStoredProviderCredentialForSubsequentRequestsExisting"),
            })) === null
          )
            return;
          setBusy(true);
          setError(null);
          try {
            await rotateModelProviderSecret(provider.id, key);
            setKey("");
            setSaved(true);
            await onChanged();
          } catch (error) {
            setError(error instanceof Error ? error.message : t("aiAgent.rotationFailed"));
          } finally {
            setBusy(false);
          }
        }}
      >
        {busy ? t("aiAgent.rotating") : t("aiAgent.reviewCredentialRotation")}
      </button>
      {saved ? (
        <p role="status">{t("aiAgent.credentialRotatedRunAProviderConnectionTest")}</p>
      ) : null}
      {error ? (
        <p className="error-message" role="alert">
          {error}
        </p>
      ) : null}
    </section>
  );
}
