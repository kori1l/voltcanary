import { Trans, useTranslation } from "react-i18next";
export function PageNavigation({
  offset,
  size,
  hasMore,
  loading,
  loaded,
  onChange,
  total,
}: {
  offset: number;
  size: number;
  hasMore: boolean;
  loading: boolean;
  loaded: number;
  onChange: (offset: number) => void;
  total?: number;
}) {
  const { t } = useTranslation();
  return (
    <nav aria-label={t("components.recordPages")} className="action-row">
      <button
        type="button"
        className="ghost-button"
        disabled={offset === 0 || loading}
        onClick={() => onChange(Math.max(0, offset - size))}
      >
        {t("components.previousPage")}
      </button>
      <span role="status">
        <Trans
          i18nKey="components.pageLoaded"
          values={{
            value0: Math.floor(offset / size) + 1,
            value1: loaded,
            value2:
              total === undefined
                ? t("components.totalUnknown")
                : t("components.valueTotal", { value0: total }),
          }}
        />
      </span>
      <button
        type="button"
        className="ghost-button"
        disabled={!hasMore || loading}
        onClick={() => onChange(offset + size)}
      >
        {t("components.nextPage")}
      </button>
    </nav>
  );
}
