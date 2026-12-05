import { ReferenceResourceKind, referenceResourceLabels } from "./nativeReferenceContract";
import { DeviceStatus } from "../../devices/devicesApi";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { listDevices, listLocations } from "../../devices/devicesApi";

export const BrowsableResource = {
  DEVICE: ReferenceResourceKind.DEVICE,
  LOCATION: ReferenceResourceKind.LOCATION,
} as const;
export type BrowsableResource = (typeof BrowsableResource)[keyof typeof BrowsableResource];
const pageSize = 25;

export function NativeResourcePicker({
  kind,
  field,
  onSelect,
}: {
  kind: BrowsableResource;
  field: string;
  onSelect: (id: string) => void;
}) {
  const { t } = useTranslation();
  const [search, setSearch] = useState("");
  const [request, setRequest] = useState<{ search: string; offset: number } | null>(null);
  const [page, setPage] = useState<{
    items: { id: string; name: string }[];
    hasNext: boolean;
  } | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!request) return;
    const controller = new AbortController();
    const params = { ...request, limit: pageSize };
    const load =
      kind === BrowsableResource.DEVICE
        ? listDevices(params, controller.signal).then((devices) => ({
            items: devices.filter((device) => device.status !== DeviceStatus.DECOMMISSIONED),
            hasNext: devices.length === pageSize,
          }))
        : listLocations(params, controller.signal).then((locations) => ({
            items: locations,
            hasNext: locations.length === pageSize,
          }));
    void load
      .then((result) => {
        if (!controller.signal.aborted) setPage(result);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError((failure as Error).message);
      });
    return () => controller.abort();
  }, [kind, request]);

  function load(value: string, offset: number) {
    setPage(null);
    setError(null);
    setRequest({ search: value, offset });
  }

  const resource = t(referenceResourceLabels[kind]);
  if (!request)
    return (
      <button type="button" className="ghost-button" onClick={() => load(search, 0)}>
        <Trans i18nKey="features.browse2" values={{ value0: resource }} />
      </button>
    );
  return (
    <section
      className="form-stack"
      aria-label={t("features.valueForValue", { value0: resource, value1: field })}
    >
      <label>
        {t("features.search")} {resource}
        <input
          type="search"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          onKeyDown={(event) => {
            if (event.key !== "Enter") return;
            event.preventDefault();
            load(search.trim(), 0);
          }}
        />
      </label>
      <div className="action-row">
        <button type="button" className="ghost-button" onClick={() => load(search.trim(), 0)}>
          {t("features.search")}
        </button>
        <button type="button" className="ghost-button" onClick={() => setRequest(null)}>
          {t("features.closePicker")}
        </button>
      </div>
      {!page && !error ? (
        <p role="status">
          <Trans i18nKey="features.loading" values={{ value0: resource }} />
        </p>
      ) : null}
      {error ? <p role="alert">{error}</p> : null}
      {page?.items.length ? (
        <label>
          {t("features.available")} {resource}
          <select
            value=""
            onChange={(event) => {
              onSelect(event.target.value);
              setRequest(null);
            }}
          >
            <option value="" disabled>
              {t("features.selectAResource")}
            </option>
            {page.items.map((item) => (
              <option key={item.id} value={item.id}>
                {item.name} · {item.id}
              </option>
            ))}
          </select>
        </label>
      ) : page ? (
        <p>
          <Trans i18nKey="features.noAvailableOnThisPage" values={{ value0: resource }} />
        </p>
      ) : null}
      {request.offset > 0 || page?.hasNext ? (
        <div className="action-row">
          {request.offset > 0 ? (
            <button
              type="button"
              className="ghost-button"
              onClick={() => load(request.search, request.offset - pageSize)}
            >
              <Trans i18nKey="features.previous" values={{ value0: resource }} />
            </button>
          ) : null}
          {page?.hasNext ? (
            <button
              type="button"
              className="ghost-button"
              onClick={() => load(request.search, request.offset + pageSize)}
            >
              <Trans i18nKey="features.next" values={{ value0: resource }} />
            </button>
          ) : null}
        </div>
      ) : null}
    </section>
  );
}
