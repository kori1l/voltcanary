import { activeLanguage } from "../i18n";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import type { z } from "zod";
import { apiRequest } from "../api/client";
import { allowance, meter, usageMessage } from "../api/usage";

export function UsageAllowance() {
  const { t } = useTranslation();
  const [data, setData] = useState<z.infer<typeof allowance>>();
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  async function refresh() {
    if (busy) return;
    setBusy(true);
    setFailed(false);
    setData(undefined);
    try {
      setData(allowance.parse(await apiRequest<unknown>("/accounts/current/usage")));
    } catch {
      setFailed(true);
    } finally {
      setBusy(false);
    }
  }
  const date = (value: string) => new Date(value).toLocaleString(activeLanguage());
  return (
    <details
      onToggle={(event) => {
        if (event.currentTarget.open) void refresh();
      }}
    >
      <summary>{t("usage.title")}</summary>
      <div aria-live="polite" aria-busy={busy}>
        {failed && (
          <p>
            {t("usage.UNAVAILABLE")} · {t("usage.RETRY_LATER")}
          </p>
        )}
        {data && (
          <>
            <p>
              {data.plan && t(`usage.${data.plan}`)}{" "}
              {data.period && (
                <span>
                  {date(data.period.start)} – {date(data.period.end)}
                </span>
              )}
            </p>
            <p>{usageMessage(data.decision, t) ?? t("usage.AVAILABLE")}</p>
            <dl>
              {meter.options.map(
                (key) =>
                  data.remaining[key] !== undefined && (
                    <div key={key} className="page-header-row">
                      <dt>{t(`usage.${key}`)}</dt>
                      <dd>{data.remaining[key]?.toLocaleString(activeLanguage())}</dd>
                    </div>
                  ),
              )}
            </dl>
          </>
        )}
        <button type="button" onClick={refresh} disabled={busy}>
          {t("usage.refresh")}
        </button>
      </div>
    </details>
  );
}
