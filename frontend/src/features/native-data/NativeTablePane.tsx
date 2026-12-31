import { NativeStorageMode } from "./nativeFieldContract";
import {
  NativeDatasetAction,
  nativeDatasetActionSchema,
  capabilitiesMatchHead,
} from "./nativeCapabilityContract";
import { useNativeDatasetCapabilities } from "./useNativeDatasetCapabilities";
import { NativeFieldKind } from "./nativeFieldKind";
import { RowMutationOperation } from "./nativeRowMutationContract";
import { QueryCompleteness } from "./nativeQueryContract";
import { Trans, useTranslation } from "react-i18next";
import { t as translate } from "../../i18n";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import {
  nativeDataApi,
  type Dataset,
  type DatasetCapabilities,
  type Page,
  type Row,
  type RowFilter,
} from "./nativeDataApi";
import { displayLiteral, editableTypes, type CellDraft } from "./nativeDocuments";
import { RowForm } from "./RowForm";
import { NativeHistoryPane } from "./NativeHistoryPane";
import { NativeImportPane } from "./NativeImportPane";
import { NativeMigrationPane } from "./NativeMigrationPane";
import { NativeSharingPane } from "./NativeSharingPane";
import { NativeTemporalPane } from "./NativeTemporalPane";
import { NativeRowFilter } from "./NativeRowFilter";
import { NativeDashboardDraft } from "./NativeDashboardDraft";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";

export type RowIntent = {
  dataset: Dataset;
  row?: Row;
  operation: RowMutationOperation;
  cells: Record<string, CellDraft>;
};
export function NativeTablePane({
  id,
  blocked,
  onPrepare,
  onEditingChange,
  onArchive,
}: {
  id: string;
  blocked: boolean;
  onPrepare: (intent: RowIntent) => Promise<void>;
  onEditingChange: (editing: boolean) => void;
  onArchive: () => void;
}) {
  const { t } = useTranslation();
  const [dataset, setDataset] = useState<Dataset | null>(null);
  const [page, setPage] = useState<Page | null>(null);
  const [cursor, setCursor] = useState<string | null>(null);
  const [filter, setFilter] = useState<RowFilter | null>(null);
  const [refresh, setRefresh] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [editor, setEditor] = useState<{ operation: RowIntent["operation"]; row?: Row } | null>(
    null,
  );
  const [historyOpen, setHistoryOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const [migrationOpen, setMigrationOpen] = useState(false);
  const [sharingOpen, setSharingOpen] = useState(false);
  const [temporalOpen, setTemporalOpen] = useState(false);
  const [dashboardOpen, setDashboardOpen] = useState(false);
  const [params] = useSearchParams();
  const importing = importOpen || params.has("importReview");
  const migrating = migrationOpen || params.has("migrationReview");
  const sharing = sharingOpen || params.has("sharingReview");
  const busyRecords = blocked || importing || migrating || sharing;
  useEffect(() => {
    onEditingChange(Boolean(editor));
    return () => onEditingChange(false);
  }, [editor, onEditingChange]);
  useTriggeredEffect([refresh], [id, cursor, filter], () => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    setPage(null);
    setEditor(null);
    void nativeDataApi
      .describe(id, controller.signal)
      .then(async (description) => {
        if (!description.liveQueryReady)
          throw new Error(translate("features.liveReadingIsUnavailableForThisTable"));
        if (controller.signal.aborted) return;
        setDataset(description);
        const result = await nativeDataApi.query(description, cursor, controller.signal, filter);
        if (controller.signal.aborted) return;
        setDataset({ ...description, dataVersion: result.readManifest.dataVersion });
        setPage(result);
      })
      .catch((error) => {
        if (!controller.signal.aborted) setError(error.message);
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  });
  const { capabilities, error: capabilityError } = useNativeDatasetCapabilities(
    dataset,
    page !== null && !loading,
    refresh,
  );
  const editable = dataset?.definition.fields.every((field) => editableTypes.includes(field.type));
  const can = (action: NativeDatasetAction) =>
    !loading &&
    page !== null &&
    dataset !== null &&
    dataset.id === id &&
    capabilities !== null &&
    capabilitiesMatchHead(capabilities, dataset) &&
    capabilities.actions.includes(action);
  const sourceLabels: Record<DatasetCapabilities["sourceMode"], string> = {
    [NativeStorageMode.NATIVE]: t("features.nativeTable"),
    [NativeStorageMode.EXTERNAL]: t("features.externalTable"),
    [NativeStorageMode.PROJECTED]: t("features.projectedTable"),
  };
  return (
    <section className="panel native-table" aria-label={t("features.tableRecords")}>
      <div className="action-row">
        <h2>{dataset?.definition.label ?? t("features.records2")}</h2>
        <button
          type="button"
          className="ghost-button"
          disabled={loading || busyRecords || Boolean(editor)}
          onClick={() => {
            setCursor(null);
            setRefresh((value) => value + 1);
          }}
        >
          {t("components.refreshRecords")}
        </button>
        <button
          type="button"
          className="primary-button"
          disabled={!editable || !can(NativeDatasetAction.INSERT) || busyRecords || Boolean(editor)}
          onClick={() => setEditor({ operation: RowMutationOperation.INSERT })}
        >
          {t("features.addRow")}
        </button>
        <button
          type="button"
          className="ghost-button"
          disabled={!can(NativeDatasetAction.IMPORT) || busyRecords || Boolean(editor)}
          onClick={() => setImportOpen(true)}
        >
          {t("features.importRecords")}
        </button>
        <button
          type="button"
          className="ghost-button"
          disabled={!can(NativeDatasetAction.MIGRATE) || busyRecords || Boolean(editor)}
          onClick={() => setMigrationOpen(true)}
        >
          {t("features.changeSchema")}
        </button>
        <button
          type="button"
          className="ghost-button"
          disabled={!can(NativeDatasetAction.SHARE) || busyRecords || Boolean(editor)}
          onClick={() => setSharingOpen(true)}
        >
          {t("features.manageAccess")}
        </button>
        <button
          type="button"
          className="ghost-button"
          disabled={!can(NativeDatasetAction.DASHBOARD) || busyRecords || Boolean(editor)}
          aria-expanded={dashboardOpen}
          onClick={() => setDashboardOpen((open) => !open)}
        >
          {t("features.dashboardFromTable")}
        </button>
        <button
          type="button"
          className="ghost-button"
          disabled={!can(NativeDatasetAction.HISTORY)}
          aria-expanded={historyOpen}
          onClick={() => setHistoryOpen((open) => !open)}
        >
          {historyOpen ? t("features.hideHistory") : t("features.viewHistory")}
        </button>
        {dataset?.definition.fields.some((field) => field.type === NativeFieldKind.INTERVAL) ? (
          <button
            type="button"
            className="ghost-button"
            disabled={!can(NativeDatasetAction.TEMPORAL_QUERY)}
            aria-expanded={temporalOpen}
            onClick={() => setTemporalOpen((open) => !open)}
          >
            {temporalOpen ? t("features.hideEventTimeLookup") : t("features.findByEventTime")}
          </button>
        ) : null}
      </div>
      {loading ? <p role="status">{t("features.loadingRecords")}</p> : null}
      {error ? <p role="alert">{error}</p> : null}
      {capabilityError ? <p role="status">{capabilityError}</p> : null}
      {capabilities ? <p>{sourceLabels[capabilities.sourceMode]}</p> : null}
      {capabilities ? (
        <ul>
          {nativeDatasetActionSchema.options
            .filter(
              (action) =>
                action !== NativeDatasetAction.TEMPORAL_QUERY &&
                capabilities.unavailableReasons[action] !== undefined,
            )
            .map((action) => (
              <li key={action}>{capabilities.unavailableReasons[action]}</li>
            ))}
        </ul>
      ) : null}
      {dataset && dashboardOpen ? (
        <NativeDashboardDraft key={dataset.schemaRevision} dataset={dataset} />
      ) : null}
      {dataset ? (
        <NativeRowFilter
          fields={dataset.definition.fields}
          indexes={dataset.readyIndexedFields}
          capabilities={dataset.queryCapabilities}
          active={filter}
          busy={loading || busyRecords || Boolean(editor)}
          onFilter={(next) => {
            setCursor(null);
            setFilter(next);
          }}
        />
      ) : null}
      {dataset && !editable ? (
        <p>{t("features.theseFieldTypesCanBeReadHereTheirRowEditor")}</p>
      ) : null}
      {dataset && page ? (
        <>
          <div className="native-table-scroll">
            <table>
              <thead>
                <tr>
                  {dataset.definition.fields.map((field) => (
                    <th key={field.id} scope="col">
                      {field.label}
                    </th>
                  ))}
                  <th scope="col">{t("features.actions")}</th>
                </tr>
              </thead>
              <tbody>
                {page.rows.map((row) => (
                  <tr key={row.recordId}>
                    {dataset.definition.fields.map((field) => (
                      <td key={field.id}>{displayLiteral(row.values[field.id])}</td>
                    ))}
                    <td>
                      <div className="action-row">
                        <button
                          type="button"
                          className="ghost-button"
                          disabled={
                            !can(NativeDatasetAction.UPDATE) ||
                            busyRecords ||
                            !editable ||
                            Boolean(editor)
                          }
                          onClick={() => setEditor({ operation: RowMutationOperation.UPDATE, row })}
                        >
                          {t("features.edit")}
                        </button>
                        <button
                          type="button"
                          className="ghost-button"
                          disabled={
                            !can(NativeDatasetAction.DELETE) || busyRecords || Boolean(editor)
                          }
                          onClick={() => setEditor({ operation: RowMutationOperation.DELETE, row })}
                        >
                          {t("devices.delete")}
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {!page.rows.length ? <p>{t("features.noRowsOnThisPage")}</p> : null}
          <p role="status">
            <Trans
              i18nKey="features.rowsOnThisPageTotalUnknown2"
              values={{
                value0: page.rows.length,
                value1:
                  page.completeness === QueryCompleteness.UNKNOWN
                    ? t(
                        "features.dataChangedWhilePagingRefreshBeforeDrawingConclusionsAboutMissing",
                      )
                    : page.nextCursor
                      ? t("features.moreRowsAvailable")
                      : t("features.endOfCurrentLiveTraversal"),
              }}
            />
          </p>
          <button
            type="button"
            className="ghost-button"
            disabled={busyRecords || Boolean(editor) || !page.nextCursor}
            onClick={() => setCursor(page.nextCursor)}
          >
            {t("components.nextPage")}
          </button>
        </>
      ) : null}
      {dataset && editor && !blocked ? (
        <RowForm
          key={`${editor.operation}:${editor.row?.recordId ?? "new"}`}
          dataset={dataset}
          {...editor}
          busy={blocked}
          browseOwnedReferences
          onCancel={() => setEditor(null)}
          onPrepare={(cells) => {
            void onPrepare({ dataset, ...editor, cells })
              .then(() => setEditor(null))
              .catch(() => {
                // The workbench shows the error; the editor stays open with the entered values.
              });
          }}
        />
      ) : null}
      {historyOpen ? <NativeHistoryPane key={id} id={id} /> : null}
      {dataset && temporalOpen ? (
        <NativeTemporalPane key={`${id}:${dataset.schemaRevision}`} dataset={dataset} />
      ) : null}
      {dataset && sharing ? (
        <NativeSharingPane dataset={dataset} onClose={() => setSharingOpen(false)} />
      ) : null}
      {migrating ? (
        <NativeMigrationPane
          id={id}
          dataset={dataset}
          onClose={(archived) => {
            setMigrationOpen(false);
            if (archived) onArchive();
            else {
              setCursor(null);
              setRefresh((value) => value + 1);
            }
          }}
        />
      ) : null}
      {dataset && importing ? (
        <NativeImportPane
          dataset={dataset}
          onChanged={() => {
            setImportOpen(false);
            setCursor(null);
            setRefresh((value) => value + 1);
          }}
        />
      ) : null}
    </section>
  );
}
