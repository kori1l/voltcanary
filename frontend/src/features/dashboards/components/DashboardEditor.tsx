import { ResourceStatus } from "../../../components/useSectionResource";
import { DashboardPermission } from "../../../dashboards/dashboardAccessContract";
import { EditorStatus } from "../model/dashboardUiStates";

import { Trans, useTranslation } from "react-i18next";
import { DashboardEditorToolbar } from "./DashboardEditorToolbar";
import { DashboardSettingsDialog } from "./DashboardSettingsDialog";
import { DashboardWidgetConfigurationDialog } from "./DashboardWidgetConfigurationDialog";
import type { Visualization } from "../model/dashboardVisualization";
import { resizeScreenGrid } from "../model/dashboardGridResize";
import { workingGrid } from "../model/dashboardGrid";
import { compactGridLayout } from "../model/dashboardGridCompaction";
import { useEffect, useRef, useState } from "react";
import { Pencil } from "lucide-react";
import { Link, useNavigate } from "react-router-dom";
import { SidebarToggle } from "../../../components/NavigationVisibility";
import { Dialog } from "../../../components/Dialog";
import { useConsoleQuery } from "../../../app/useConsoleQuery";
import { sessionIdentityRevision } from "../../../api/client";
import { useDashboardQuery } from "../../../dashboards/useDashboardQuery";
import { validateDashboardQuery } from "../../../dashboards/dashboardQueriesApi";
import {
  commandKey,
  createDashboard,
  type DashboardDefinition,
  type DashboardDraft,
  type DashboardMetadata,
  type Placement,
  type DashboardGrid,
} from "../../../dashboards/dashboardsApi";
import { useDashboardEditor } from "../hooks/useDashboardEditor";
import { widgetDefaultSize } from "../model/widgetSizes";
import {
  dashboardScreens,
  replaceScreenContent,
  screenDefinition,
} from "../model/dashboardScreens";
import {
  availableWidgetTypes,
  MAX_DASHBOARD_WIDGETS,
  newWidget,
} from "../model/newDashboardWidget";
import { useEditorInteractiveTime } from "../hooks/useEditorInteractiveTime";
import { useWidgetCatalog } from "../hooks/useWidgetCatalog";
import { useWindowBreakpoint } from "../hooks/useWindowBreakpoint";
import { DashboardConflictPanel } from "./DashboardConflictPanel";
import { DashboardPublicationDialog } from "./DashboardPublicationDialog";
import { DashboardWidgetPalette } from "./DashboardWidgetPalette";
import { insertWidget } from "../model/dashboardWidgetInsertion";
import { DashboardGridSettings } from "./DashboardGridSettings";
import { DashboardCanvas } from "./DashboardCanvas";
import { runtimeFromUrl } from "./DashboardRuntimeControls";
import { DashboardScreenNavigation } from "./DashboardScreenNavigation";

export function DashboardEditor({
  metadata,
  initial,
  definitionReadyAt,
  permissions,
}: {
  metadata: DashboardMetadata;
  initial: DashboardDraft;
  definitionReadyAt?: number;
  permissions?: DashboardPermission[];
}) {
  const { t } = useTranslation();
  const interactiveMs = useEditorInteractiveTime(definitionReadyAt);
  const editor = useDashboardEditor(metadata, initial),
    navigate = useNavigate(),
    query = useConsoleQuery();
  const canPublish = permissions === undefined || permissions.includes(DashboardPermission.PUBLISH);
  const { manifests, catalogError } = useWidgetCatalog(metadata.id);
  const [screenToolbar, setScreenToolbar] = useState<HTMLDivElement | null>(null);
  const [dragVisualization, setDragVisualization] = useState<Visualization | undefined>();
  const [paletteOpen, setPaletteOpen] = useState(false),
    [dragType, setDragType] = useState<string | null>(null);
  const [gridOpen, setGridOpen] = useState(false),
    [showGuides, setShowGuides] = useState(true);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [configured, setConfigured] = useState<string | null>(null);
  const [publishOpen, setPublishOpen] = useState(false),
    [confirmationBusy, setConfirmationBusy] = useState(false),
    [commandError, setCommandError] = useState<string | null>(null);
  const [breakpoint, setBreakpoint] = useWindowBreakpoint();
  const [textScale, setTextScale] = useState("100"),
    [announcement, setAnnouncement] = useState("");
  const copyLock = useRef(false),
    copyKey = useRef<{ body: string; key: string } | null>(null);
  const screenFocus = useRef<{ id: string; screenId: string } | null>(null);
  const screens = dashboardScreens(editor.definition),
    requestedScreen = query.params.get("screenId"),
    active = screens.find((screen) => screen.id === requestedScreen) ?? screens[0];
  const canvas = screenDefinition(editor.definition, active.id),
    runtime = runtimeFromUrl(query.params, editor.definition.defaultContext);
  useEffect(() => {
    const pending = screenFocus.current;
    if (pending && pending.screenId === active.id && active.widgetIds.includes(pending.id)) {
      screenFocus.current = null;
      document.querySelector<HTMLElement>(`[data-dashboard-widget="${pending.id}"]`)?.focus();
    }
  }, [active.id, active.widgetIds]);
  const evidence = useDashboardQuery(
    metadata.id,
    {
      draftEtag: editor.draft.etag,
      runtimeContext: runtime,
      widgetIds: canvas.widgets.map((widget) => widget.id),
    },
    canvas.widgets.length > 0 &&
      !editor.dirty &&
      !editor.recovery &&
      !editor.conflict &&
      !editor.denied,
    active.id,
  );
  const busy = editor.state === EditorStatus.Saving || confirmationBusy,
    locked = busy || editor.conflict || !!editor.recovery;
  const available = availableWidgetTypes(manifests, editor.definition.defaultContext),
    limitReached = editor.definition.widgets.length >= MAX_DASHBOARD_WIDGETS;
  function editCanvas(next: DashboardDefinition) {
    editor.edit(replaceScreenContent(editor.definition, active.id, next));
  }
  function focusWidget(id: string) {
    window.requestAnimationFrame(() =>
      document.querySelector<HTMLElement>(`[data-dashboard-widget="${id}"]`)?.focus(),
    );
  }
  function addFromPalette(
    type: string,
    drop?: { positions: Placement[]; temporaryId: string; sectionId?: string },
    visualization?: Visualization,
  ) {
    if (locked || limitReached || !available.some((item) => item.type === type)) return;
    const chosen = available.find((m) => m.type === type && m.supported);
    if (!chosen) return;
    const added = newWidget(chosen, editor.definition.defaultContext, visualization);
    editCanvas(insertWidget(canvas, added, breakpoint, drop));
    setDragType(null);
    setPaletteOpen(false);
    setConfigured(added.id);
    setAnnouncement(
      t("features.addedValueOnValue", { value0: chosen.title, value1: active.title }),
    );
  }
  function resizeGrid(settings: DashboardGrid) {
    if (!locked) editCanvas(resizeScreenGrid(canvas, breakpoint, settings));
  }
  function compactLayout() {
    if (!locked) editCanvas(compactGridLayout(canvas, breakpoint));
  }
  async function reviewPublication() {
    if (!canPublish || locked || editor.dirty) return;
    setConfirmationBusy(true);
    setCommandError(null);
    const identity = sessionIdentityRevision();
    try {
      const validation = await validateDashboardQuery(metadata.id, {
        draftEtag: editor.draft.etag,
        runtimeContext: runtime,
      });
      if (identity !== sessionIdentityRevision()) return;
      if (!Array.isArray(validation.panels))
        throw new Error(t("features.publicationValidationIsUnavailable"));
      const blocked = validation.panels.filter((panel) =>
        ["invalid", "no_access", "unavailable"].includes(panel.status),
      );
      if (blocked.length)
        throw new Error(
          t("features.valueWidgetsAcrossTheScreensNeedConfigurationOrRenewed", {
            value0: blocked.length,
          }),
        );
      setPublishOpen(true);
    } catch (error) {
      if (identity === sessionIdentityRevision())
        setCommandError(
          error instanceof Error ? error.message : t("features.publicationValidationFailed"),
        );
    } finally {
      setConfirmationBusy(false);
    }
  }
  async function copyLocal() {
    if (copyLock.current) return;
    copyLock.current = true;
    setCommandError(null);
    const identity = sessionIdentityRevision();
    try {
      const definition = {
          ...editor.definition,
          name: t("features.valueRecoveredCopy", { value0: editor.definition.name.slice(0, 65) }),
        },
        body = JSON.stringify(definition);
      if (copyKey.current?.body !== body) copyKey.current = { body, key: commandKey() };
      const copy = await createDashboard(definition, copyKey.current.key);
      if (identity === sessionIdentityRevision()) {
        editor.discard();
        window.requestAnimationFrame(() => {
          if (identity === sessionIdentityRevision()) navigate(`/dashboards/${copy.id}/edit`);
        });
      }
    } catch (error) {
      if (identity === sessionIdentityRevision())
        setCommandError(error instanceof Error ? error.message : t("features.copyFailed"));
    } finally {
      copyLock.current = false;
    }
  }
  const widget = editor.definition.widgets.find((item) => item.id === configured),
    manifest =
      widget &&
      manifests.find(
        (item) => item.type === widget.type && item.typeVersion === widget.typeVersion,
      );
  if (editor.denied)
    return (
      <>
        <SidebarToggle />
        <p role="alert">{t("features.dashboardAccessIsUnavailableLocalRecoveryWasCleared")}</p>
        <Link to="/dashboards">{t("features.allDashboards")}</Link>
      </>
    );
  return (
    <div
      data-editor-interactive-ms={interactiveMs?.toFixed(2)}
      className={
        textScale === "200" ? "dashboard-editor dashboard-editor-large" : "dashboard-editor"
      }
    >
      <DashboardEditorToolbar
        editor={editor}
        dashboardId={metadata.id}
        screenId={active.id}
        locked={locked}
        catalogAvailable={manifests.length > 0}
        paletteOpen={paletteOpen}
        canPublish={canPublish}
        confirmationBusy={confirmationBusy}
        publicationBlocked={!!evidence.error || (canvas.widgets.length > 0 && !evidence.data)}
        setScreenToolbar={setScreenToolbar}
        onGridSettings={() => setGridOpen(true)}
        onTogglePalette={() => setPaletteOpen((open) => !open)}
        onSettings={() => setSettingsOpen(true)}
        reviewPublication={reviewPublication}
      />
      {commandError || catalogError ? <p role="alert">{commandError ?? catalogError}</p> : null}
      {requestedScreen && active.id !== requestedScreen ? (
        <p role="status">
          <Trans
            i18nKey="features.requestedScreenIsUnavailableShowing2"
            values={{ value0: active.title }}
          />
        </p>
      ) : null}
      {editor.recovery ? (
        <section className="panel">
          <h2>{t("features.recoverUnsavedMetadata")}</h2>
          <p>{t("features.aSafeDraftForThisUserAccountDashboardAndBase")}</p>
          <button className="ghost-button" onClick={editor.restoreRecovery}>
            {t("features.reviewRecoveredDraft")}
          </button>
          <button className="ghost-button" onClick={editor.dismissRecovery}>
            {t("features.discardRecoveredDraft")}
          </button>
        </section>
      ) : null}
      {editor.conflict ? <DashboardConflictPanel editor={editor} onCopy={copyLocal} /> : null}

      {evidence.error ? (
        <p role="alert">
          {t("features.previewUnavailable2")} {evidence.error}
          <button className="ghost-button" onClick={() => void evidence.refresh()}>
            {t("features.retryPreview")}
          </button>
        </p>
      ) : null}
      <div aria-live="polite" className="sr-only">
        {announcement}
      </div>
      <div className={`dashboard-editor-canvas-row ${paletteOpen ? "dashboard-palette-open" : ""}`}>
        <div className="dashboard-editor-canvas-main">
          <DashboardScreenNavigation
            definition={editor.definition}
            activeId={active.id}
            onSelect={(screenId) => query.update({ screenId })}
            onEdit={editor.edit}
            disabled={locked}
            toolbarTarget={screenToolbar}
          >
            <h2 className="sr-only">{active.title}</h2>
            {!canvas.widgets.length ? (
              <div className="dashboard-empty-screen">
                <h3>
                  <Trans
                    i18nKey="features.buildForTheWorkYouDo"
                    values={{ value0: active.title }}
                  />
                </h3>
                <p>{t("features.addANumberChartTableOrNoteChooseItsPosition")}</p>
              </div>
            ) : null}
            <DashboardCanvas
              showGuides={showGuides}
              paletteType={dragType}
              paletteSize={
                dragType
                  ? widgetDefaultSize(
                      dragType,
                      breakpoint,
                      1,
                      workingGrid(canvas, breakpoint).columns,
                    )
                  : undefined
              }
              onWidgetDrop={(type, positions, temporaryId, sectionId) =>
                addFromPalette(type, { positions, temporaryId, sectionId }, dragVisualization)
              }
              definition={canvas}
              panels={editor.dirty ? [] : (evidence.data?.panels ?? [])}
              stale={evidence.status === ResourceStatus.STALE}
              previewBreakpoint={breakpoint}
              movementDisabled={locked}
              onLayoutCommit={(positions, bp) => {
                const ids = new Set(positions.map((p) => p.widgetId));
                editCanvas({
                  ...canvas,
                  layouts: {
                    ...canvas.layouts,
                    [bp]: [
                      ...(canvas.layouts[bp] ?? []).filter((p) => !ids.has(p.widgetId)),
                      ...positions,
                    ],
                  },
                });
                setAnnouncement(
                  t("features.updatedValueLayoutOnValue", { value0: bp, value1: active.title }),
                );
              }}
              onRetry={() => void evidence.refresh()}
              tools={(id) => {
                const item = canvas.widgets.find((value) => value.id === id);
                if (!item) return null;
                const supported = manifests.find(
                  (value) => value.type === item.type && value.typeVersion === item.typeVersion,
                )?.supported;
                return (
                  <fieldset className="dashboard-widget-tools" disabled={locked}>
                    <legend className="sr-only">
                      {t("features.editing")} {item.title}
                    </legend>
                    <div className="action-row">
                      <button
                        className="ghost-button"
                        onClick={() => setConfigured(id)}
                        aria-label={t("features.configureValue2", { value0: item.title })}
                        title={t("features.editPanel")}
                      >
                        <Pencil size={16} /> {t("features.edit")}
                      </button>
                    </div>
                    {!supported ? (
                      <p>
                        {manifests.length
                          ? t(
                              "features.unsupportedPanelRetainedLayoutAndManagementRemainAvailableIn",
                            )
                          : t("features.loadingWidgetCatalog")}
                      </p>
                    ) : null}
                  </fieldset>
                );
              }}
            />
          </DashboardScreenNavigation>
        </div>
        {paletteOpen ? (
          <DashboardWidgetPalette
            manifests={available}
            disabled={locked}
            limitReached={limitReached}
            onClose={() => {
              setPaletteOpen(false);
              setDragType(null);
            }}
            onAdd={(type, visualization) => addFromPalette(type, undefined, visualization)}
            onDragType={(type, visualization) => {
              setDragType(type);
              setDragVisualization(visualization);
            }}
          />
        ) : null}
      </div>
      {gridOpen ? (
        <Dialog title={t("features.gridSettings")} side onClose={() => setGridOpen(false)}>
          <DashboardGridSettings
            key={`${active.id}:${breakpoint}`}
            settings={workingGrid(canvas, breakpoint)}
            onSettings={resizeGrid}
            breakpoint={breakpoint}
            guides={showGuides}
            disabled={locked}
            onBreakpoint={setBreakpoint}
            onGuides={setShowGuides}
            onCompact={compactLayout}
          />
        </Dialog>
      ) : null}
      {settingsOpen ? (
        <DashboardSettingsDialog
          editor={editor}
          metadata={metadata}
          permissions={permissions}
          active={active}
          canvas={canvas}
          breakpoint={breakpoint}
          setBreakpoint={setBreakpoint}
          textScale={textScale}
          setTextScale={setTextScale}
          runtime={runtime}
          locked={locked}
          editCanvas={editCanvas}
          onError={setCommandError}
          onClose={() => setSettingsOpen(false)}
        />
      ) : null}
      {widget && manifest ? (
        <DashboardWidgetConfigurationDialog
          editor={editor}
          canvas={canvas}
          widget={widget}
          manifest={manifest}
          breakpoint={breakpoint}
          screens={screens}
          active={active}
          locked={locked}
          editCanvas={editCanvas}
          setConfigured={setConfigured}
          focusWidget={focusWidget}
          onScreenChange={(screenId) => query.update({ screenId })}
        />
      ) : null}
      {publishOpen ? (
        <DashboardPublicationDialog
          editor={editor}
          asOf={evidence.data?.asOf}
          busy={confirmationBusy}
          onClose={() => setPublishOpen(false)}
          onConfirm={() => {
            setConfirmationBusy(true);
            void editor
              .publish()
              .then((success) => {
                if (success) {
                  setPublishOpen(false);
                  navigate(`/dashboards/${metadata.id}?screenId=${active.id}`);
                }
              })
              .finally(() => setConfirmationBusy(false));
          }}
        />
      ) : null}
    </div>
  );
}
