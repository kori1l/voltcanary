import { ALL_FILTER } from "../../../shared/filterValues";
import type { MessageKey } from "../../../i18n";

export const CatalogTab = {
  All: ALL_FILTER,
  Team: "team",
  Favorites: "favorites",
  Hidden: "hidden",
  Archived: "archived",
} as const;
export type CatalogTab = (typeof CatalogTab)[keyof typeof CatalogTab];
export const catalogTabLabels = {
  all: "features.all",
  team: "features.team",
  favorites: "dashboards.favorites",
  hidden: "dashboards.hidden",
  archived: "features.archived",
} satisfies Record<CatalogTab, MessageKey>;

export const EditorStatus = {
  Saved: "saved",
  Unsaved: "unsaved",
  Saving: "saving",
  Publishing: "publishing",
  Published: "published",
  SaveFailed: "save_failed",
  PublishFailed: "publish_failed",
  RevisionChanged: "revision_changed",
  Reapplication: "reapplication",
  Unavailable: "unavailable",
} as const;
export type EditorStatus = (typeof EditorStatus)[keyof typeof EditorStatus];
export const editorStatusLabels = {
  saved: "devices.saved",
  unsaved: "dashboards.unsaved",
  saving: "dashboards.saving",
  publishing: "dashboards.publishing",
  published: "dashboards.published",
  save_failed: "dashboards.saveFailed",
  publish_failed: "dashboards.publishFailed",
  revision_changed: "dashboards.revisionChanged",
  reapplication: "dashboards.reapplication",
  unavailable: "dashboards.latestDraftUnavailable",
} satisfies Record<EditorStatus, MessageKey>;
