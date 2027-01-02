import { codeLabel } from "../../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import type { MlDatasetSummary } from "../../../analytics/mlDatasetContract";
import type { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import { StatusFilterSelect } from "./MlLifecycleFilter";

export interface DatasetPaging {
  page: number;
  hasMore: boolean;
  loading: boolean;
  selectPage: (page: number) => void;
}

/** One page of dataset versions, limited to the selected lifecycle status. */
export function DatasetVersionList({
  datasets,
  available,
  paging,
  statusFilter,
  onFilterChange,
  onSelect,
}: {
  datasets: MlDatasetSummary[];
  available?: boolean;
  paging?: DatasetPaging;
  statusFilter: MlLifecycleStatusFilter;
  onFilterChange: (value: MlLifecycleStatusFilter) => Promise<void>;
  onSelect: (datasetVersionId: string) => Promise<void>;
}) {
  const { t } = useTranslation();
  return (
    <section className="panel">
      <div className="section-header">
        <div>
          <h2>{t("features.datasetVersions")}</h2>
          <p>{t("features.validationStatusLineageAndFeaturePreparation")}</p>
        </div>
        <StatusFilterSelect
          label={t("features.datasetStatusFilter")}
          value={statusFilter}
          onChange={onFilterChange}
        />
      </div>
      {available === false ? (
        <p>{t("features.datasetRecordsUnavailableOrLoading")}</p>
      ) : datasets.length === 0 ? (
        <div className="empty-state">{t("features.noDatasetsHaveBeenCreatedOrImportedYet")}</div>
      ) : (
        <div className="ml-table">
          {datasets.map((dataset) => (
            <button
              className="ml-table-row"
              key={dataset.datasetVersionId}
              onClick={() => void onSelect(dataset.datasetVersionId)}
              type="button"
            >
              <Trans
                i18nKey="features.v6"
                values={{
                  value0: dataset.name,
                  value1: dataset.sourceType,
                  value2: codeLabel(dataset.status),
                  value3: dataset.version,
                }}
                components={{
                  part0: <strong />,
                  part1: <span />,
                  part2: <span />,
                  part3: <span />,
                }}
              />
            </button>
          ))}
        </div>
      )}
      {paging ? (
        <div className="button-row" aria-label={t("features.datasetPages")}>
          <button
            type="button"
            disabled={paging.loading || paging.page === 0}
            onClick={() => paging.selectPage(paging.page - 1)}
          >
            {t("features.previousDatasets")}
          </button>
          <span>
            <Trans i18nKey="features.page" values={{ value0: paging.page + 1 }} />
          </span>
          <button
            type="button"
            disabled={paging.loading || !paging.hasMore}
            onClick={() => paging.selectPage(paging.page + 1)}
          >
            {t("features.nextDatasets")}
          </button>
        </div>
      ) : null}
    </section>
  );
}
