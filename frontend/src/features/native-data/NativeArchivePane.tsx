import { useTranslation } from "react-i18next";
import { useState } from "react";
import { nativeDataApi, type Summary } from "./nativeDataApi";
import { NativeHistoryPane } from "./NativeHistoryPane";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";

export function NativeArchivePane({ revision }: { revision: number }) {
  const { t } = useTranslation();
  const [tables, setTables] = useState<Summary[] | null>(null);
  const [selected, setSelected] = useState("");
  const [error, setError] = useState<string | null>(null);

  useTriggeredEffect([revision], [], () => {
    const controller = new AbortController();
    setError(null);
    void nativeDataApi
      .archived(controller.signal)
      .then((result) => {
        if (controller.signal.aborted) return;
        setTables(result);
        setSelected((previous) => (result.some((table) => table.id === previous) ? previous : ""));
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message);
      });
    return () => controller.abort();
  });

  return (
    <section className="panel form-stack" aria-label={t("features.archivedTables")}>
      <h2>{t("features.archivedTables")}</h2>
      {error ? <p role="alert">{error}</p> : null}
      {!tables && !error ? <p role="status">{t("features.loadingArchivedTables")}</p> : null}
      {tables?.length === 0 ? <p>{t("features.noArchivedTables")}</p> : null}
      {tables?.length ? (
        <label>
          {t("features.archivedTable")}{" "}
          <select value={selected} onChange={(event) => setSelected(event.target.value)}>
            <option value="">{t("features.selectTable")}</option>
            {tables.map((table) => (
              <option key={table.id} value={table.id}>
                {table.label}
              </option>
            ))}
          </select>
        </label>
      ) : null}
      {selected ? <NativeHistoryPane key={selected} id={selected} /> : null}
    </section>
  );
}
