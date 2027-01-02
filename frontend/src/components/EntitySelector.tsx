import { codeLabel } from "../shared/codeLabel";
import { ResourceStatus } from "./useSectionResource";
import { isOneOf } from "../shared/valueMembership";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState, useSyncExternalStore } from "react";
import { sessionIdentityRevision, subscribeSession } from "../api/client";
import { Field } from "./Field";
import { CopyIdentifier } from "./CopyIdentifier";
import { usePagedEntityOptions, type EntityOptionLoader } from "./usePagedEntityOptions";

export interface EntityOption {
  id: string;
  name: string;
  status?: string;
}

export function EntitySelector({
  label,
  options,
  value,
  onChange,
  loading,
  error,
  required,
  disabled,
  loadOptions,
}: {
  label: string;
  options: EntityOption[];
  value: string;
  onChange: (id: string) => void;
  loading?: boolean;
  error?: string;
  required?: boolean;
  disabled?: boolean;
  loadOptions?: EntityOptionLoader;
}) {
  const { t } = useTranslation();
  const [query, setQuery] = useState("");
  const identity = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  const [pinned, setPinned] = useState<{ identity: number; option: EntityOption } | null>(null);
  const paging = usePagedEntityOptions(query, loadOptions);
  const choices = loadOptions ? (paging.resource.data?.options ?? []) : options;
  const selected =
    loadOptions && paging.resource.status === ResourceStatus.NO_ACCESS
      ? undefined
      : (choices.find((option) => option.id === value) ??
        options.find((option) => option.id === value) ??
        (pinned?.identity === identity && pinned.option.id === value ? pinned.option : undefined));
  useEffect(() => {
    if (paging.resource.status === ResourceStatus.NO_ACCESS) setPinned(null);
  }, [paging.resource.status]);
  const filtered = loadOptions
    ? choices
    : choices.filter((option) =>
        `${option.name} ${option.status ?? ""}`.toLowerCase().includes(query.toLowerCase()),
      );
  const visible =
    selected && !filtered.some((option) => option.id === value)
      ? [selected, ...filtered]
      : filtered;
  return (
    <div className="entity-selector">
      <Field label={t("components.searchValue", { value0: label })}>
        {(props) => (
          <input
            {...props}
            data-evidence-control="true"
            type="search"
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            disabled={disabled || loading}
          />
        )}
      </Field>
      <Field
        label={label}
        required={required}
        error={error || (loadOptions ? (paging.resource.error ?? undefined) : undefined)}
        hint={
          loading ||
          (loadOptions &&
            (paging.resource.refreshing || paging.resource.status === ResourceStatus.IDLE))
            ? t("components.loadingAvailableChoices")
            : choices.length === 0
              ? t("components.noAvailableChoices")
              : undefined
        }
      >
        {(props) => (
          <select
            {...props}
            value={value}
            onChange={(event) => {
              const option = visible.find((option) => option.id === event.target.value);
              setPinned(option ? { identity, option } : null);
              onChange(event.target.value);
            }}
            required={required}
            disabled={
              disabled ||
              loading ||
              !!error ||
              (loadOptions &&
                isOneOf(paging.resource.status, [ResourceStatus.LOADING, ResourceStatus.NO_ACCESS]))
            }
          >
            <option value="">
              <Trans i18nKey="components.select2" values={{ value0: label }} />
            </option>
            {value && !selected ? (
              <option value={value} disabled>
                {t("components.unavailableSelection")}
              </option>
            ) : null}
            {visible.map((option) => (
              <option key={option.id} value={option.id}>
                {option.name}
                {option.status ? ` · ${codeLabel(option.status)}` : ""}
              </option>
            ))}
          </select>
        )}
      </Field>
      {loadOptions ? (
        <div role="status">
          {paging.applyingSearch
            ? t("components.applyingSearch")
            : t("components.valueChoicesLoadedTotalUnknown", { value0: choices.length })}
          {paging.resource.data?.hasMore ? (
            <button
              type="button"
              className="ghost-button"
              disabled={paging.resource.refreshing}
              onClick={paging.loadMore}
            >
              {t("components.loadMoreChoices")}
            </button>
          ) : null}
          {paging.resource.error ? (
            <button type="button" className="ghost-button" onClick={paging.retry}>
              {t("components.retryChoices")}
            </button>
          ) : null}
        </div>
      ) : null}
      {selected ? (
        <details className="technical-details">
          <summary>{t("components.technicalIdentifier")}</summary>
          <CopyIdentifier value={selected.id} />
        </details>
      ) : null}
    </div>
  );
}
