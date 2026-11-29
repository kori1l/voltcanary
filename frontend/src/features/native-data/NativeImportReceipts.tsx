import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import { nativeDataApi, type ImportChunk } from "./nativeDataApi";

export function NativeImportReceipts({ id }: { id: string }) {
  const { t } = useTranslation();
  const [page, setPage] = useState<{
    chunks: ImportChunk[];
    nextAfter: number;
    hasMore: boolean;
  } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function load(afterChunk: number) {
    setBusy(true);
    setError(null);
    try {
      setPage(await nativeDataApi.importChunks(id, afterChunk));
    } catch (failure) {
      setError((failure as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <section aria-label={t("features.committedBatchReceipts")} className="form-stack">
      {error ? <p role="alert">{error}</p> : null}
      {page?.chunks.map((chunk) => (
        <details key={chunk.chunkIndex}>
          <summary>
            <Trans
              i18nKey="features.batchCommitted"
              values={{ value0: chunk.chunkIndex + 1, value1: chunk.rows.length }}
            />
          </summary>
          <ul>
            {chunk.rows.map((row) => (
              <li key={row.recordId}>
                <code>{row.recordId}</code>
                {t("features.version")} <code>{row.recordVersion}</code>
              </li>
            ))}
          </ul>
        </details>
      ))}
      {page && !page.chunks.length ? (
        <p>{t("features.noCommittedBatchReceiptsOnThisPage")}</p>
      ) : null}
      <div className="action-row">
        <button
          className="ghost-button"
          type="button"
          disabled={busy}
          onClick={() => void load(-1)}
        >
          {page ? t("features.reloadBatchReceipts") : t("features.showCommittedBatchReceipts")}
        </button>
        {page?.hasMore ? (
          <button
            className="ghost-button"
            type="button"
            disabled={busy}
            onClick={() => void load(page.nextAfter)}
          >
            {t("features.nextReceiptPage")}
          </button>
        ) : null}
      </div>
    </section>
  );
}
