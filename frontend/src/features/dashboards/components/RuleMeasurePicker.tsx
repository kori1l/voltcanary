import { codeLabel } from "../../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { apiRequest } from "../../../api/client";
import { getCurrentDeviceAccount } from "../../../devices/devicesApi";

type MeasurePage = {
  items: { measure: string; node: string; from: string; until: string; status: string }[];
  nextAfter: string | null;
};

export function RuleMeasurePicker({
  epoch,
  onSelect,
}: {
  epoch: string;
  onSelect: (measure: string) => void;
}) {
  const { t } = useTranslation();
  const [request, setRequest] = useState<{ after: string | null } | null>(null);
  const [result, setResult] = useState<MeasurePage | null>(null);
  const [error, setError] = useState<string | null>(null);
  useEffect(() => {
    if (!request) return;
    const controller = new AbortController();
    void getCurrentDeviceAccount()
      .then((account) => {
        if (controller.signal.aborted) return;
        return apiRequest<MeasurePage>(
          "/analytics/configurable/rule-cutovers/historical-measure-list",
          {
            method: "POST",
            body: JSON.stringify({ account: account.id, epoch, after: request.after }),
            signal: controller.signal,
          },
        );
      })
      .then((page) => {
        if (!controller.signal.aborted && page) setResult(page);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError((failure as Error).message);
      });
    return () => controller.abort();
  }, [epoch, request]);

  function load(after: string | null) {
    setResult(null);
    setError(null);
    setRequest({ after });
  }

  return (
    <div className="form-stack">
      <button type="button" className="ghost-button" onClick={() => load(null)}>
        {t("features.browseSavedMeasures")}
      </button>
      {request && !result && !error ? (
        <p role="status">{t("features.loadingSavedMeasures")}</p>
      ) : null}
      {error ? <p role="alert">{error}</p> : null}
      {result?.items.length ? (
        <label>
          {t("features.savedMeasure")}{" "}
          <select value="" onChange={(event) => onSelect(event.target.value)}>
            <option value="" disabled>
              {t("features.selectAMeasure")}
            </option>
            {result.items.map((item) => (
              <option key={item.measure} value={item.measure}>
                <Trans
                  i18nKey="features.to2"
                  values={{
                    value0: item.node,
                    value1: item.from,
                    value2: item.until,
                    value3: codeLabel(item.status),
                  }}
                />
              </option>
            ))}
          </select>
        </label>
      ) : result ? (
        <p>{t("features.noMeasuresOnThisPage")}</p>
      ) : null}
      {result?.nextAfter ? (
        <button type="button" className="ghost-button" onClick={() => load(result.nextAfter)}>
          {t("features.nextMeasures")}
        </button>
      ) : null}
    </div>
  );
}
