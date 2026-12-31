import { Trans, useTranslation } from "react-i18next";
import { Dialog } from "../../../components/Dialog";
import type { DashboardEditorState } from "../hooks/useDashboardEditor";
import { dashboardScreens } from "../model/dashboardScreens";

/** Shows what a publication contains before it becomes the visible revision. */
export function DashboardPublicationDialog({
  editor,
  asOf,
  busy,
  onClose,
  onConfirm,
}: {
  editor: DashboardEditorState;
  asOf?: string;
  busy: boolean;
  onClose: () => void;
  onConfirm: () => void;
}) {
  const { t } = useTranslation();
  const screens = dashboardScreens(editor.definition);
  return (
    <Dialog
      title={
        editor.definition.defaultContext.scope?.workspaceId
          ? t("features.publishTeamDashboard")
          : t("features.publishPrivateDashboard")
      }
      busy={busy}
      onClose={onClose}
    >
      <p>
        <Trans
          i18nKey="features.screensWidgetsEveryScreenWasCheckedForConfigurationAnd"
          values={{
            value0: editor.definition.name,
            value1: screens.length,
            value2: editor.definition.widgets.length,
          }}
        />
      </p>
      <ul>
        {screens.map((screen) => (
          <li key={screen.id}>
            {screen.title} · {screen.widgetIds.length} {t("features.widgets")}
          </li>
        ))}
      </ul>
      <p>
        <Trans
          i18nKey="features.publishCreatesAnImmutableRevisionPreviewSnapshotInactiveScreen"
          values={{ value0: asOf ?? t("features.noActiveScreenMeasurements") }}
        />
      </p>
      <button className="primary-button" disabled={busy || editor.dirty} onClick={onConfirm}>
        {t("features.confirmPublish")}
      </button>
    </Dialog>
  );
}
