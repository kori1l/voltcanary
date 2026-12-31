import { Trans, useTranslation } from "react-i18next";
import { LoadFailure } from "../../../components/LoadFailure";
import type { DashboardEditorState } from "../hooks/useDashboardEditor";
import { dashboardScreens } from "../model/dashboardScreens";

const comparedFields = [
  "name",
  "description",
  "widgets",
  "layouts",
  "sections",
  "screens",
  "defaultContext",
] as const;

/** Compares the local draft with the draft that another editor saved, and offers the ways out. */
export function DashboardConflictPanel({
  editor,
  onCopy,
}: {
  editor: DashboardEditorState;
  onCopy: () => Promise<void>;
}) {
  const { t } = useTranslation();
  return (
    <section className="panel" role="alert">
      <h2>{t("features.concurrentRevisionConflict")}</h2>
      <p>{t("features.yourLocalScreensArePreservedReviewTheLatestServerDraft")}</p>
      {editor.latestConflict ? (
        <dl>
          <dt>{t("features.latestServerDraft")}</dt>
          <dd>
            <Trans
              i18nKey="features.baseScreens"
              values={{
                value0: editor.latestConflict.definition.name,
                value1: editor.latestConflict.baseRevision,
                value2: dashboardScreens(editor.latestConflict.definition).length,
              }}
            />
          </dd>
          <dt>{t("features.yourLocalDraft")}</dt>
          <dd>
            <Trans
              i18nKey="features.screens3"
              values={{
                value0: editor.definition.name,
                value1: dashboardScreens(editor.definition).length,
              }}
            />
          </dd>
          <dt>{t("features.changedFields")}</dt>
          <dd>
            {comparedFields
              .filter(
                (field) =>
                  JSON.stringify(editor.definition[field]) !==
                  JSON.stringify(editor.latestConflict?.definition[field]),
              )
              .join(", ") || t("features.none")}
          </dd>
        </dl>
      ) : editor.latestConflictFailed ? (
        <LoadFailure
          message={t("features.latestDraftDidNotLoad")}
          onRetry={editor.retryLatestConflict}
        />
      ) : (
        <p>{t("features.loadingLatestDraftForComparison")}</p>
      )}
      <button className="ghost-button" onClick={() => void editor.resolve(false)}>
        {t("features.loadLatestAndDiscardLocalChanges")}
      </button>
      <button
        className="ghost-button"
        disabled={!editor.latestConflict}
        onClick={() => void editor.resolve(true)}
      >
        {t("features.reapplyReviewedLocalDraftToLatest")}
      </button>
      <button className="ghost-button" onClick={() => void onCopy()}>
        {t("features.createIndependentCopyOfLocalDraft")}
      </button>
    </section>
  );
}
