import {
  MoveDirection,
  relativePlacementReason,
  RelativePosition,
} from "../model/dashboardLayoutCommands";
import { Trans, useTranslation } from "react-i18next";
import { useState, useRef } from "react";
import type {
  Breakpoint,
  DashboardDefinition,
  DashboardScreen,
} from "../../../dashboards/dashboardsApi";
import { workingGrid } from "../model/dashboardGrid";
import { resolveLayout } from "../model/dashboardLayout";
import { widgetSize, widgetDefaultSize } from "../model/widgetSizes";

type Props = {
  definition: DashboardDefinition;
  id: string;
  breakpoint: Breakpoint;
  screens: DashboardScreen[];
  screenId: string;
  disabled: boolean;
  limitReached: boolean;
  onMove: (direction: MoveDirection) => void;
  onResize: (w: number, h: number) => void;
  onPlace: (anchor: string, direction: RelativePosition) => void;
  onScreen: (id: string) => void;
  onSection: (id: string) => void;
  onDuplicate: () => void;
  onDelete: () => void;
};
const moveNames = {
  up: "features.moveUp",
  down: "features.moveDown",
  left: "features.moveLeft",
  right: "features.moveRight",
} as const;

const positionNames = {
  above: "features.above",
  below: "features.below",
  left: "aiAgent.left",
  right: "aiAgent.right",
} as const;

export function DashboardPanelLayoutSettings({
  definition,
  id,
  breakpoint,
  screens,
  screenId,
  disabled,
  limitReached,
  onMove,
  onResize,
  onPlace,
  onScreen,
  onSection,
  onDuplicate,
  onDelete,
}: Props) {
  const { t } = useTranslation();
  const widthInput = useRef<HTMLInputElement>(null),
    heightInput = useRef<HTMLInputElement>(null);
  const [anchor, setAnchor] = useState(""),
    [direction, setDirection] = useState<RelativePosition>(RelativePosition.BELOW);
  const widget = definition.widgets.find((w) => w.id === id);
  if (!widget) return <p>{t("features.updatingPanelLocation")}</p>;
  const totalColumns = workingGrid(definition, breakpoint, id).columns;
  const peers =
    definition.sections.find((s) => s.widgetIds.includes(id))?.widgetIds ??
    definition.widgets
      .filter((w) => !definition.sections.some((s) => s.widgetIds.includes(w.id)))
      .map((w) => w.id);
  const positions = resolveLayout(
    definition.widgets.filter((w) => peers.includes(w.id)),
    definition.layouts[breakpoint] ?? [],
    breakpoint,
    totalColumns,
  ).sort((a, b) => a.y - b.y || a.x - b.x);
  const index = positions.findIndex((p) => p.widgetId === id),
    position = positions[index];
  const reason = anchor
    ? relativePlacementReason(definition, id, anchor, direction, breakpoint)
    : null;
  return (
    <fieldset className="dashboard-panel-layout-settings" disabled={disabled}>
      <legend>{t("features.layoutAndPanelActions")}</legend>
      <small>
        <Trans
          i18nKey="features.layoutChangesSaveToTheDraftUseUndoTo"
          values={{ value0: breakpoint }}
        />
      </small>
      <label>
        {t("features.size")}{" "}
        <select
          defaultValue=""
          onChange={(e) => {
            const size = widgetDefaultSize(
              widget.type,
              breakpoint,
              widget.typeVersion,
              totalColumns,
            );
            onResize(
              e.target.value === "wide"
                ? totalColumns
                : e.target.value === "half"
                  ? Math.ceil(totalColumns / 2)
                  : size.w,
              e.target.value === "tall" ? size.h + 3 : size.h,
            );
            e.target.value = "";
          }}
        >
          <option value="">{t("features.chooseSize")}</option>
          <option value="normal">{t("features.default2")}</option>
          <option value="half">{t("features.halfWidth")}</option>
          <option value="wide">{t("features.fullWidth")}</option>
          <option value="tall">{t("features.tall")}</option>
        </select>
      </label>
      <div className="dashboard-grid-numeric">
        <label>
          {t("features.widthColumns")}
          <input
            key={`w:${breakpoint}:${position?.w}`}
            ref={widthInput}
            type="number"
            min={widgetSize(widget.type, breakpoint, widget.typeVersion, totalColumns).w}
            max={totalColumns}
            step={1}
            defaultValue={position?.w}
          />
        </label>
        <label>
          {t("features.heightRows")}
          <input
            key={`h:${breakpoint}:${position?.h}`}
            ref={heightInput}
            type="number"
            min={widgetSize(widget.type, breakpoint, widget.typeVersion, totalColumns).h}
            max={100}
            step={1}
            defaultValue={position?.h}
          />
        </label>
      </div>
      <button
        type="button"
        className="ghost-button"
        onClick={() => {
          if (!widthInput.current?.reportValidity() || !heightInput.current?.reportValidity())
            return;
          const w = Number(widthInput.current.value),
            h = Number(heightInput.current.value);
          if (Number.isInteger(w) && Number.isInteger(h) && w > 0 && h > 0) onResize(w, h);
        }}
      >
        {t("features.applyPanelSize")}
      </button>
      <div
        className="dashboard-settings-movement"
        role="group"
        aria-label={t("features.keyboardMovement")}
      >
        {(
          [MoveDirection.UP, MoveDirection.DOWN, MoveDirection.LEFT, MoveDirection.RIGHT] as const
        ).map((side) => (
          <button
            type="button"
            className="ghost-button"
            key={side}
            disabled={
              side === MoveDirection.UP
                ? index <= 0
                : side === MoveDirection.DOWN
                  ? index < 0 || index === positions.length - 1
                  : side === MoveDirection.LEFT
                    ? !position || position.x === 0
                    : !position || position.x + position.w >= totalColumns
            }
            onClick={() => onMove(side)}
          >
            {t(moveNames[side])}
          </button>
        ))}
      </div>
      <label>
        {t("features.placeBeside")}{" "}
        <select value={anchor} onChange={(e) => setAnchor(e.target.value)}>
          <option value="">{t("features.chooseAnotherPanel")}</option>
          {definition.widgets
            .filter((w) => w.id !== id)
            .map((w) => (
              <option key={w.id} value={w.id}>
                {w.title}
              </option>
            ))}
        </select>
      </label>
      {anchor ? (
        <>
          <label>
            {t("features.position")}{" "}
            <select
              value={direction}
              onChange={(e) => setDirection(e.target.value as RelativePosition)}
            >
              {Object.values(RelativePosition).map((side) => (
                <option value={side} key={side}>
                  {t(positionNames[side])}
                </option>
              ))}
            </select>
          </label>
          {reason ? <small>{reason}</small> : null}
          <button
            type="button"
            className="ghost-button"
            disabled={!!reason}
            onClick={() => onPlace(anchor, direction)}
          >
            {t("features.moveToSelectedPosition")}
          </button>
        </>
      ) : null}
      <label>
        {t("features.screen")}{" "}
        <select
          value={screenId}
          onChange={(e) => {
            setAnchor("");
            onScreen(e.target.value);
          }}
        >
          {screens.map((s) => (
            <option key={s.id} value={s.id}>
              {s.title}
            </option>
          ))}
        </select>
      </label>
      <label>
        {t("features.section")}{" "}
        <select
          value={definition.sections.find((s) => s.widgetIds.includes(id))?.id ?? ""}
          onChange={(e) => {
            setAnchor("");
            onSection(e.target.value);
          }}
        >
          <option value="">{t("features.noSection")}</option>
          {definition.sections.map((s) => (
            <option key={s.id} value={s.id}>
              {s.title}
            </option>
          ))}
        </select>
      </label>
      <div className="action-row">
        <button
          type="button"
          className="ghost-button"
          disabled={limitReached}
          onClick={onDuplicate}
        >
          {t("features.duplicatePanel")}
        </button>
        <button type="button" className="ghost-button dashboard-delete-panel" onClick={onDelete}>
          {t("features.deletePanel")}
        </button>
      </div>
    </fieldset>
  );
}
