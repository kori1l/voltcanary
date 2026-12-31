import { NativeLiteralKind } from "./nativeLiteralContract";
const MAX_FALLBACK_LABEL_FIELDS = 2;
import { NativeFieldKind } from "./nativeFieldKind";
import { QueryCompleteness } from "./nativeQueryContract";
import { useTranslation } from "react-i18next";
import { t as translate } from "../../i18n";
import { useEffect, useState } from "react";
import { nativeDataApi, type Dataset, type Page, type Row } from "./nativeDataApi";
import { displayLiteral } from "./nativeDocuments";

type Candidates = { table: Dataset; page: Page };

export function NativeReferencePicker({
  datasetId,
  fieldLabel,
  onSelect,
}: {
  datasetId: string;
  fieldLabel: string;
  onSelect: (id: string) => void;
}) {
  const { t } = useTranslation();
  const [request, setRequest] = useState<{ cursor: string | null } | null>(null);
  const [candidates, setCandidates] = useState<Candidates | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!request) return;
    const { cursor } = request;
    const controller = new AbortController();
    const { signal } = controller;
    async function load() {
      try {
        const table = await nativeDataApi.describe(datasetId, signal);
        if (!table.liveQueryReady)
          throw new Error(translate("features.theLinkedTableCannotBeReadLive"));
        if (signal.aborted) return;
        const page = await nativeDataApi.query(table, cursor, signal);
        if (!signal.aborted) setCandidates({ table, page });
      } catch (failure) {
        if (!signal.aborted) setError((failure as Error).message);
      }
    }
    void load();
    return () => controller.abort();
  }, [datasetId, request]);

  function browse(cursor: string | null) {
    setCandidates(null);
    setError(null);
    setRequest({ cursor });
  }

  if (!request)
    return (
      <button type="button" className="ghost-button" onClick={() => browse(null)}>
        {t("features.browseRecords")}
      </button>
    );
  return (
    <section aria-label={t("features.recordsForValue", { value0: fieldLabel })}>
      {error ? <p role="alert">{error}</p> : null}
      {!candidates && !error ? <p role="status">{t("features.loadingLinkedRecords")}</p> : null}
      {candidates ? (
        <>
          <p>{candidates.table.definition.label}</p>
          {candidates.page.rows.length ? (
            <ul>
              {candidates.page.rows.map((row) => (
                <li key={row.recordId}>
                  <button
                    type="button"
                    className="ghost-button"
                    onClick={() => {
                      onSelect(row.recordId);
                      setRequest(null);
                    }}
                  >
                    {rowLabel(candidates.table, row)}
                  </button>
                </li>
              ))}
            </ul>
          ) : (
            <p>{t("features.noRecordsOnThisPage")}</p>
          )}
          {candidates.page.completeness === QueryCompleteness.UNKNOWN ? (
            <p role="status">{t("features.theLinkedTableChangedWhilePagingReloadToRefreshThe")}</p>
          ) : candidates.page.nextCursor ? (
            <button
              type="button"
              className="ghost-button"
              onClick={() => browse(candidates.page.nextCursor)}
            >
              {t("features.nextLinkedRecords")}
            </button>
          ) : null}
        </>
      ) : null}
      <div className="action-row">
        {error || request.cursor || candidates?.page.completeness === QueryCompleteness.UNKNOWN ? (
          <button type="button" className="ghost-button" onClick={() => browse(null)}>
            {t("features.reloadLinkedRecords")}
          </button>
        ) : null}
        <button type="button" className="ghost-button" onClick={() => setRequest(null)}>
          {t("features.closeRecordPicker")}
        </button>
      </div>
    </section>
  );
}

function rowLabel(table: Dataset, row: Row) {
  const { fields, keyFieldIds } = table.definition;
  const labelFields = keyFieldIds.length
    ? keyFieldIds
    : fields
        .filter((field) =>
          [NativeFieldKind.TEXT, NativeFieldKind.ENUM].some((kind) => kind === field.type),
        )
        .slice(0, MAX_FALLBACK_LABEL_FIELDS)
        .map((field) => field.id);
  const values = labelFields
    .map((id) => row.values[id])
    .filter((value) => value && value.type !== NativeLiteralKind.NULL && value.value !== "");
  if (!values.length) return row.recordId;
  const label = values.map(displayLiteral).join(" · ");
  return keyFieldIds.length ? label : `${label} · ${row.recordId}`;
}
