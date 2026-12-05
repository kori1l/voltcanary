import { NativeCellMode, nativeBooleanTokenSchema, NativeBooleanToken } from "./nativeCellDraft";
import { NativeFieldKind } from "./nativeFieldKind";
import {
  AsOfReason,
  AsOfStatus,
  MAX_ASOF_KEY_FIELDS,
  TemporalQueryMode,
  temporalQueryModeSchema,
} from "./nativeQueryContract";
import type { MessageKey } from "../../i18n";
import i18n from "../../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import {
  nativeDataApi,
  type Dataset,
  type SharedTableContext,
  type TemporalMatch,
  type TemporalSegment,
  type TemporalSnapshot,
} from "./nativeDataApi";
import { displayLiteral, literal } from "./nativeDocuments";

const instantPattern = "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}([.][0-9]{1,6})?Z";
const reasonKeys = {
  [AsOfReason.ASOF_MISSING]: "features.noMatchingRecord",
  [AsOfReason.ASOF_AMBIGUOUS]: "features.multipleMatchingRecords",
  [AsOfReason.ASOF_INTERVAL_UNKNOWN]: "features.matchingRecordIntervalUnknown",
} satisfies Record<AsOfReason, MessageKey>;

export function NativeTemporalPane({
  dataset,
  shared,
}: {
  dataset: Dataset;
  shared?: SharedTableContext;
}) {
  const { t } = useTranslation();
  const fields = dataset.definition.fields;
  const intervals = fields.filter((field) => field.type === NativeFieldKind.INTERVAL);
  const keyFields = fields.filter(
    (field) => field.type !== NativeFieldKind.INTERVAL && field.type !== NativeFieldKind.POINT,
  );
  const [interval, setInterval] = useState(intervals[0]?.id ?? "");
  const [keys, setKeys] = useState<string[]>([]);
  const [values, setValues] = useState<Record<string, string>>({});
  const [snapshot, setSnapshot] = useState<TemporalSnapshot | null>(null);
  const [mode, setMode] = useState<TemporalQueryMode>(TemporalQueryMode.POINT);
  const [start, setStart] = useState("");
  const [end, setEnd] = useState("");
  const [result, setResult] = useState<{
    version: number;
    match?: TemporalMatch;
    segments?: TemporalSegment[];
  } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function run(seal: boolean) {
    if (busy) return;
    setError(null);
    setResult(null);
    setBusy(true);
    try {
      if (seal) {
        setSnapshot(null);
        setSnapshot(await nativeDataApi.sealTemporal(dataset, interval, keys, shared));
        return;
      }
      if (!snapshot) return;
      const input = keyFields
        .filter((field) => keys.includes(field.id))
        .map((field) => ({
          fieldId: field.id,
          literal: literal(field, { mode: NativeCellMode.VALUE, value: values[field.id] ?? "" }),
        }));
      if (mode === TemporalQueryMode.POINT) {
        const response = await nativeDataApi.lookupTemporal(
          dataset,
          snapshot.snapshotId,
          interval,
          input,
          start,
          shared,
        );
        setResult({ version: response.readManifest.dataVersion, match: response });
      } else {
        const response = await nativeDataApi.splitTemporal(
          dataset,
          snapshot.snapshotId,
          interval,
          input,
          start,
          end,
          shared,
        );
        setResult({ version: response.readManifest.dataVersion, segments: response.segments });
      }
    } catch (failure) {
      setError((failure as Error).message);
    } finally {
      setBusy(false);
    }
  }

  function display(match: TemporalMatch) {
    return match.status === AsOfStatus.KNOWN ? (
      <dl>
        {fields.map((field) => (
          <div key={field.id}>
            <dt>{field.label}</dt>
            <dd>{displayLiteral(match.row?.values[field.id])}</dd>
          </div>
        ))}
      </dl>
    ) : (
      <p>{t(reasonKeys[match.reason])}</p>
    );
  }

  return (
    <section className="panel form-stack" aria-label={t("features.eventTimeLookup")}>
      <h2>{t("features.eventTimeLookup")}</h2>
      {error ? <p role="alert">{error}</p> : null}
      <fieldset disabled={busy}>
        <label>
          {t("features.effectiveInterval")}{" "}
          <select
            value={interval}
            onChange={(event) => {
              setInterval(event.target.value);
              setSnapshot(null);
              setResult(null);
            }}
          >
            {intervals.map((field) => (
              <option key={field.id} value={field.id}>
                {field.label}
              </option>
            ))}
          </select>
        </label>
        <p>{t("features.selectUpToEightFieldsToMatch")}</p>
        {keyFields.map((field) => (
          <label key={field.id}>
            <input
              type="checkbox"
              checked={keys.includes(field.id)}
              disabled={keys.length >= MAX_ASOF_KEY_FIELDS && !keys.includes(field.id)}
              onChange={(event) => {
                setKeys((current) =>
                  event.target.checked
                    ? [...current, field.id]
                    : current.filter((id) => id !== field.id),
                );
                setSnapshot(null);
                setResult(null);
              }}
            />
            {field.label}
          </label>
        ))}
        <button
          type="button"
          className="ghost-button"
          disabled={!interval || !keys.length}
          onClick={() => void run(true)}
        >
          {snapshot ? t("features.captureANewSnapshot") : t("features.captureSnapshot")}
        </button>
      </fieldset>
      {snapshot ? (
        <form
          className="form-stack"
          onSubmit={(event) => {
            event.preventDefault();
            void run(false);
          }}
        >
          <p role="status">
            <Trans
              i18nKey="features.capturedRecordsExpires2"
              values={{
                value0: snapshot.rowCount,
                value1: new Date(snapshot.expiresAt).toLocaleString(i18n.resolvedLanguage),
              }}
            />
          </p>
          <fieldset disabled={busy}>
            <label>
              {t("features.lookup")}{" "}
              <select
                value={mode}
                onChange={(event) => {
                  setMode(temporalQueryModeSchema.parse(event.target.value));
                  setResult(null);
                }}
              >
                <option value={TemporalQueryMode.POINT}>{t("features.atAnEventTime")}</option>
                <option value={TemporalQueryMode.SPLIT}>{t("features.acrossATimeRange")}</option>
              </select>
            </label>
            {keyFields
              .filter((field) => keys.includes(field.id))
              .map((field) => (
                <label key={field.id}>
                  {field.label}
                  {field.type === NativeFieldKind.BOOLEAN || field.type === NativeFieldKind.ENUM ? (
                    <select
                      value={values[field.id] ?? ""}
                      required
                      onChange={(event) =>
                        setValues((current) => ({ ...current, [field.id]: event.target.value }))
                      }
                    >
                      <option value="">{t("features.selectValue")}</option>
                      {(field.type === NativeFieldKind.BOOLEAN
                        ? nativeBooleanTokenSchema.options
                        : (field.values ?? [])
                      ).map((value) => (
                        <option key={value} value={value}>
                          {field.type === NativeFieldKind.BOOLEAN
                            ? value === NativeBooleanToken.true
                              ? t("features.true")
                              : t("features.false")
                            : value}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <input
                      value={values[field.id] ?? ""}
                      required={field.type !== NativeFieldKind.TEXT}
                      onChange={(event) =>
                        setValues((current) => ({ ...current, [field.id]: event.target.value }))
                      }
                    />
                  )}
                </label>
              ))}
            <label>
              {mode === TemporalQueryMode.POINT
                ? t("features.eventTimeUtc")
                : t("features.startUtc")}
              <input
                required
                pattern={instantPattern}
                placeholder={t("features.20261103t120000z")}
                value={start}
                onChange={(event) => setStart(event.target.value)}
              />
            </label>
            {mode === TemporalQueryMode.SPLIT ? (
              <label>
                {t("features.endUtc")}
                <input
                  required
                  pattern={instantPattern}
                  placeholder={t("features.20261103t130000z")}
                  value={end}
                  onChange={(event) => setEnd(event.target.value)}
                />
              </label>
            ) : null}
            <button type="submit" className="primary-button">
              {t("features.findRecords")}
            </button>
          </fieldset>
        </form>
      ) : null}
      {result ? (
        <>
          <p role="status">
            <Trans i18nKey="features.capturedDataVersion2" values={{ value0: result.version }} />
          </p>
          {result.match ? (
            display(result.match)
          ) : (
            <ol>
              {result.segments?.map((segment) => (
                <li key={segment.start}>
                  <p>
                    {segment.start} – {segment.end}
                  </p>
                  {display(segment)}
                </li>
              ))}
            </ol>
          )}
        </>
      ) : null}
    </section>
  );
}
