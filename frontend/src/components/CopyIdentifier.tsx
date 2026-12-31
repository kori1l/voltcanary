import { useTranslation } from "react-i18next";
import { useState } from "react";
export function CopyIdentifier({ value }: { value: string }) {
  const { t } = useTranslation();
  const [message, setMessage] = useState("");
  async function copy() {
    try {
      await navigator.clipboard.writeText(value);
      setMessage(t("components.idCopied"));
    } catch {
      setMessage(t("components.copyFailedSelectTheIdentifierAndCopyItManually"));
    }
  }
  return (
    <>
      <code tabIndex={0}>{value}</code>
      <button type="button" className="ghost-button" onClick={() => void copy()}>
        {t("components.copyId")}
      </button>
      <span role="status">{message}</span>
    </>
  );
}
