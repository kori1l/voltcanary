import { DashboardPermission } from "../../../dashboards/dashboardAccessContract";
import { Trans, useTranslation } from "react-i18next";
import { t as translate } from "../../../i18n";
import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { Dialog } from "../../../components/Dialog";
import {
  commandKey,
  dashboardRevisions,
  rollbackDashboardDraft,
  getDashboardDraft,
  type Breakpoint,
  type DashboardDefinition,
  type DashboardMetadata,
  type DashboardScreen,
  type RuntimeContext,
} from "../../../dashboards/dashboardsApi";
import type { DashboardEditorState } from "../hooks/useDashboardEditor";
import { DashboardManagement } from "./DashboardManagement";
import { DashboardRuntimeControls } from "./DashboardRuntimeControls";

interface Props {
  editor: DashboardEditorState;
  metadata: DashboardMetadata;
  permissions?: DashboardPermission[];
  active: DashboardScreen;
  canvas: DashboardDefinition;
  breakpoint: Breakpoint;
  setBreakpoint: (value: Breakpoint) => void;
  textScale: string;
  setTextScale: (value: string) => void;
  runtime: RuntimeContext;
  locked: boolean;
  editCanvas: (next: DashboardDefinition) => void;
  onError: (message: string) => void;
  onClose: () => void;
}

export function DashboardSettingsDialog({
  editor,
  metadata,
  permissions,
  active,
  canvas,
  breakpoint,
  setBreakpoint,
  textScale,
  setTextScale,
  runtime,
  locked,
  editCanvas,
  onError,
  onClose,
}: Props) {
  const { t } = useTranslation();
  const [revisions, setRevisions] = useState<{ revision: number; publishedAt: string }[]>([]);
  const [historyError, setHistoryError] = useState<string | null>(null);
  useEffect(() => {
    let active = true;
    void dashboardRevisions(metadata.id)
      .then((page) => {
        if (active) setRevisions(page.items);
      })
      .catch(() => {
        if (active)
          setHistoryError(
            translate("features.publishedHistoryIsUnavailableRetryByReopeningSettings"),
          );
      });
    return () => {
      active = false;
    };
  }, [metadata.id]);
  return (
    <Dialog title={t("features.dashboardSettings")} side onClose={onClose}>
      <Link to="/dashboards">{t("features.allDashboards")}</Link>
      {historyError ? <p role="status">{historyError}</p> : null}
      <DashboardManagement
        id={metadata.id}
        name={editor.definition.name}
        published={metadata.publishedRevision > 0}
        disabled={locked || editor.dirty}
        permissions={permissions}
      />
      <p>
        <Trans
          i18nKey="features.savedDraftEditingLayoutPublishUpdatesTheViewingVersion"
          values={{ value0: active.title, value1: breakpoint }}
        />
      </p>{" "}
      <fieldset disabled={locked}>
        <legend>{t("features.dashboardMetadataAndPresentation")}</legend>
        <label>
          {t("features.responsiveLayout")}{" "}
          <select
            value={breakpoint}
            onChange={(event) => setBreakpoint(event.target.value as Breakpoint)}
          >
            <option value="desktop">{t("features.desktop")}</option>
            <option value="tablet">{t("features.tablet")}</option>
            <option value="mobile">{t("features.mobile")}</option>
          </select>
        </label>
        <label>
          {t("features.dashboardName")}{" "}
          <input
            maxLength={80}
            required
            value={editor.definition.name}
            onChange={(event) => editor.edit({ ...editor.definition, name: event.target.value })}
          />
        </label>
        <label>
          {t("features.dashboardDescription")}{" "}
          <textarea
            maxLength={500}
            value={editor.definition.description ?? ""}
            onChange={(event) =>
              editor.edit({ ...editor.definition, description: event.target.value })
            }
          />
        </label>
        <label>
          {t("features.previewTextSize")}{" "}
          <select value={textScale} onChange={(event) => setTextScale(event.target.value)}>
            <option value="100">100%</option>
            <option value="200">200%</option>
          </select>
        </label>
      </fieldset>
      <DashboardRuntimeControls
        key={JSON.stringify(runtime)}
        context={runtime}
        disabled={locked}
        onDefaults={(defaultContext) => editor.edit({ ...editor.definition, defaultContext })}
      />
      <h3>
        <Trans i18nKey="features.sectionsOn2" values={{ value0: active.title }} />
      </h3>
      <fieldset disabled={locked}>
        <button
          className="ghost-button"
          disabled={editor.definition.sections.length >= 24}
          onClick={() =>
            editCanvas({
              ...canvas,
              sections: [
                ...canvas.sections,
                {
                  id: commandKey(),
                  title: t("features.sectionValue", { value0: canvas.sections.length + 1 }),
                  widgetIds: [],
                  screenId: active.id,
                },
              ],
            })
          }
        >
          {t("features.addSection")}
        </button>
        {canvas.sections.map((section) => (
          <div key={section.id}>
            <label>
              {t("features.sectionTitle")}{" "}
              <input
                maxLength={120}
                value={section.title}
                onChange={(event) =>
                  editCanvas({
                    ...canvas,
                    sections: canvas.sections.map((item) =>
                      item.id === section.id ? { ...item, title: event.target.value } : item,
                    ),
                  })
                }
              />
            </label>
            <button
              className="ghost-button"
              onClick={() =>
                editCanvas({
                  ...canvas,
                  sections: canvas.sections.filter((item) => item.id !== section.id),
                })
              }
            >
              <Trans i18nKey="features.removeSection2" values={{ value0: section.title }} />
            </button>
          </div>
        ))}
      </fieldset>{" "}
      {revisions.length ? (
        <details>
          <summary>{t("features.publishedHistoryAndRollbackAsDraft")}</summary>
          {revisions.map((revision) => (
            <button
              className="ghost-button"
              key={revision.revision}
              disabled={locked || editor.dirty}
              onClick={() =>
                void rollbackDashboardDraft(editor.draft, revision.revision)
                  .then(() => getDashboardDraft(metadata.id))
                  .then(() => editor.resolve(false))
                  .catch((error) =>
                    onError(error instanceof Error ? error.message : t("features.rollbackFailed")),
                  )
              }
            >
              <Trans
                i18nKey="features.reviewRevisionAsDraft"
                values={{ value0: revision.revision, value1: revision.publishedAt }}
              />
            </button>
          ))}
        </details>
      ) : null}
      <p>{t("features.dragAPanelHeaderToMoveItOrPullAn")}</p>
    </Dialog>
  );
}
