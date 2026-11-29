import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { listCircles, type CircleRevision } from "./nativeCircleApi";

export function NativeCircleBrowser({ onSelect }: { onSelect: (circle: CircleRevision) => void }) {
  const { t } = useTranslation();
  const [request, setRequest] = useState<{ after: string | null }>({ after: null });
  const [page, setPage] = useState<Awaited<ReturnType<typeof listCircles>> | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setPage(null);
    setError(null);
    void listCircles(request.after, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setPage(result);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError((failure as Error).message);
      });
    return () => controller.abort();
  }, [request]);

  if (error)
    return (
      <div>
        <p role="alert">{error}</p>
        <button type="button" className="ghost-button" onClick={() => setRequest({ after: null })}>
          {t("features.reloadZones")}
        </button>
      </div>
    );
  if (!page) return <p role="status">{t("features.loadingSavedZones")}</p>;
  return (
    <div className="form-stack">
      {page.items.length ? (
        <label>
          {t("features.savedZone")}{" "}
          <select
            value=""
            onChange={(event) => {
              const selected = page.items.find((circle) => circle.id === event.target.value);
              if (selected) onSelect(selected);
            }}
          >
            <option value="" disabled>
              {t("features.selectAZone")}
            </option>
            {page.items.map(({ id, revision, geometry }) => (
              <option key={id} value={id}>
                <Trans
                  i18nKey="features.mRevision2"
                  values={{
                    value0: geometry.latitude,
                    value1: geometry.longitude,
                    value2: geometry.radiusMetres,
                    value3: revision,
                    value4: id,
                  }}
                />
              </option>
            ))}
          </select>
        </label>
      ) : (
        <p>{t("features.noZonesOnThisPage")}</p>
      )}
      {request.after || page.nextAfter ? (
        <div className="action-row">
          {request.after ? (
            <button
              type="button"
              className="ghost-button"
              onClick={() => setRequest({ after: null })}
            >
              {t("features.firstPage")}
            </button>
          ) : null}
          {page.nextAfter ? (
            <button
              type="button"
              className="ghost-button"
              onClick={() => setRequest({ after: page.nextAfter })}
            >
              {t("features.nextZones")}
            </button>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}
