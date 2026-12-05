import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { EntitySelector, type EntityOption } from "../../components/EntitySelector";
import { getDevice, listDataSources } from "../../devices/devicesApi";
import { dashboardDeviceOptions } from "../dashboards/model/dashboardEntityOptions";
import {
  listOperatingSchedules,
  listOperationalFacts,
} from "../dashboards/model/dashboardBusinessApi";
import { listVariables } from "../device-variables/variablesApi";
import {
  referenceResourceKindSchema,
  ReferenceResourceKind,
  referenceResourceLabels,
} from "./nativeReferenceContract";

const deviceResourceKindSchema = referenceResourceKindSchema.extract([
  ReferenceResourceKind.SOURCE,
  ReferenceResourceKind.VARIABLE,
  ReferenceResourceKind.SCHEDULE,
  ReferenceResourceKind.OPERATIONAL_FACT,
]);
type Kind = (typeof deviceResourceKindSchema.enum)[keyof typeof deviceResourceKindSchema.enum];
const MAX_FACT_PERIOD_DAYS = 31;
const MILLISECONDS_PER_DAY = 86_400_000;

export function isDeviceResource(value: string | null): value is Kind {
  return deviceResourceKindSchema.safeParse(value).success;
}

async function options(
  kind: Kind,
  device: string,
  from: string,
  until: string,
  signal: AbortSignal,
): Promise<EntityOption[]> {
  switch (kind) {
    case ReferenceResourceKind.SOURCE:
      return (await listDataSources(device, signal)).map((source) => ({
        id: source.id,
        name: source.externalId,
        status: source.protocol,
      }));
    case ReferenceResourceKind.VARIABLE: {
      const selected = await getDevice(device, signal);
      const variables = await listVariables(selected.type, signal);
      return variables
        .filter((variable) => !variable.archived)
        .map((variable) => ({ id: variable.id, name: variable.label, status: variable.unit }));
    }
    case ReferenceResourceKind.SCHEDULE:
      return (await listOperatingSchedules(device, signal)).flatMap((schedule) =>
        schedule.scheduleId
          ? [
              {
                id: schedule.scheduleId,
                name: `${schedule.effectiveFrom} – ${schedule.effectiveTo}`,
                status: schedule.timezone,
              },
            ]
          : [],
      );
    case ReferenceResourceKind.OPERATIONAL_FACT:
      return (
        await listOperationalFacts(device, from, until, undefined, undefined, signal)
      ).flatMap((fact) =>
        fact.eventId
          ? [
              {
                id: fact.eventId,
                name: `${fact.kind} · ${fact.startAt}`,
                status: fact.completeness,
              },
            ]
          : [],
      );
  }
}

export function NativeDeviceResourcePicker({
  kind,
  onSelect,
}: {
  kind: Kind;
  onSelect: (id: string) => void;
}) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const [device, setDevice] = useState("");
  const [from, setFrom] = useState("");
  const [until, setUntil] = useState("");
  const [items, setItems] = useState<EntityOption[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const start = Date.parse(from);
  const end = Date.parse(until);
  const eligible =
    kind !== ReferenceResourceKind.OPERATIONAL_FACT ||
    (Number.isFinite(start) &&
      end > start &&
      end - start <= MAX_FACT_PERIOD_DAYS * MILLISECONDS_PER_DAY);

  useEffect(() => {
    setItems(null);
    setError(null);
    if (!open || !device || !eligible) return;
    const controller = new AbortController();
    void options(
      kind,
      device,
      from ? `${from}T00:00:00Z` : "",
      until ? `${until}T00:00:00Z` : "",
      controller.signal,
    )
      .then((result) => {
        if (!controller.signal.aborted)
          setItems([...new Map(result.map((item) => [item.id, item])).values()]);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError((failure as Error).message);
      });
    return () => controller.abort();
  }, [open, kind, device, from, until, eligible]);

  const label = t(referenceResourceLabels[kind]);
  if (!open)
    return (
      <button type="button" className="ghost-button" onClick={() => setOpen(true)}>
        <Trans i18nKey="features.browse2" values={{ value0: label }} />
      </button>
    );
  return (
    <section className="form-stack" aria-label={t("features.chooseFromValue", { value0: label })}>
      <EntitySelector
        label={t("features.resourceDevice")}
        options={[]}
        loadOptions={dashboardDeviceOptions}
        value={device}
        onChange={setDevice}
      />
      {kind === ReferenceResourceKind.OPERATIONAL_FACT && device ? (
        <>
          <p>{t("features.chooseAUtcPeriodOfUpTo31Days")}</p>
          <label>
            {t("features.fromDate")}{" "}
            <input type="date" value={from} onChange={(event) => setFrom(event.target.value)} />
          </label>
          <label>
            {t("features.untilDateExclusive")}
            <input type="date" value={until} onChange={(event) => setUntil(event.target.value)} />
          </label>
        </>
      ) : null}
      {device && eligible && items === null && !error ? (
        <p role="status">
          <Trans i18nKey="features.loading" values={{ value0: label }} />
        </p>
      ) : null}
      {error ? <p role="alert">{error}</p> : null}
      {items?.length ? (
        <EntitySelector
          label={t("features.availableValue", { value0: label })}
          options={items}
          value=""
          onChange={(id) => {
            if (!id) return;
            onSelect(id);
            setOpen(false);
          }}
        />
      ) : items ? (
        <p>
          <Trans i18nKey="features.noAvailableForTheSelection" values={{ value0: label }} />
        </p>
      ) : null}
      <button type="button" className="ghost-button" onClick={() => setOpen(false)}>
        {t("features.closeResourcePicker")}
      </button>
    </section>
  );
}
