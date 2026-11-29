import { useTranslation } from "react-i18next";
import { useState } from "react";
import { useActionConfirmation } from "../components/useActionConfirmation";
import type { CreateDefaults } from "./calendarPresentation";
import type { MaintenanceOperationFormRequest } from "./MaintenanceDrawers";
import {
  createMaintenanceOperation,
  updateMaintenanceOperation,
  cancelMaintenanceOperation,
  finishMaintenanceOperationNow,
  type MaintenanceOperation,
} from "./maintenanceApi";

type DrawerMode = "create" | "edit" | null;
export function useMaintenanceCommands({
  reload,
  onSelect,
}: {
  reload: () => Promise<void>;
  onSelect: (id: string | null) => void;
}) {
  const { t } = useTranslation();
  const confirmation = useActionConfirmation();
  const [drawerMode, setDrawerMode] = useState<DrawerMode>(null);
  const [editingOperation, setEditingOperation] = useState<MaintenanceOperation | null>(null);
  const [createDefaults, setCreateDefaults] = useState<CreateDefaults | null>(null);
  const [isBusy, setIsBusy] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  function openCreateDrawer(defaults?: CreateDefaults) {
    onSelect(null);
    setEditingOperation(null);
    setCreateDefaults(defaults ?? null);
    setDrawerMode("create");
  }

  function openEditDrawer(operation: MaintenanceOperation) {
    onSelect(operation.id);
    setEditingOperation(operation);
    setDrawerMode("edit");
  }

  function closeFormDrawer() {
    setDrawerMode(null);
    setEditingOperation(null);
    setCreateDefaults(null);
  }

  async function saveOperation(request: MaintenanceOperationFormRequest) {
    setIsBusy(true);
    setMessage(null);
    setError(null);
    try {
      const wasEditing = Boolean(editingOperation);
      const payload = {
        ...request,
        description: request.description.trim() || null,
        startAt: new Date(request.startAt).toISOString(),
        endAt: new Date(request.endAt).toISOString(),
      };
      const saved = editingOperation
        ? await updateMaintenanceOperation(editingOperation.id, payload)
        : await createMaintenanceOperation(payload);
      setMessage(
        wasEditing
          ? t("maintenance.maintenanceOperationUpdated")
          : t("maintenance.maintenanceOperationScheduled"),
      );
      onSelect(wasEditing ? saved.id : null);
      closeFormDrawer();
      await reload();
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("maintenance.failedToSaveMaintenanceOperation"),
      );
    } finally {
      setIsBusy(false);
    }
  }

  async function cancelOperation(operation: MaintenanceOperation) {
    if (isBusy) return;
    const reason = await confirmation.confirm({
      title: t("maintenance.cancelMaintenance"),
      object: operation.title,
      impact: t("maintenance.cancelTheScheduledWindowsForEveryDeviceInThis"),
      reasonRequired: true,
    });
    if (reason === null) return;
    setIsBusy(true);
    setError(null);
    try {
      const updated = await cancelMaintenanceOperation(operation.id, reason);
      onSelect(updated.id);
      await reload();
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("maintenance.failedToCancelMaintenanceOperation"),
      );
    } finally {
      setIsBusy(false);
    }
  }

  async function finishOperation(operation: MaintenanceOperation) {
    if (
      isBusy ||
      (await confirmation.confirm({
        title: t("maintenance.finishMaintenanceNow"),
        object: operation.title,
        impact: t("maintenance.endAllActiveWindowsInThisOperationAtThe"),
      })) === null
    )
      return;
    setIsBusy(true);
    setError(null);
    try {
      const updated = await finishMaintenanceOperationNow(operation.id);
      onSelect(updated.id);
      await reload();
    } catch (requestError) {
      setError(
        requestError instanceof Error
          ? requestError.message
          : t("maintenance.failedToFinishMaintenanceOperation"),
      );
    } finally {
      setIsBusy(false);
    }
  }

  return {
    drawerMode,
    editingOperation,
    createDefaults,
    isBusy,
    message,
    error,
    openCreateDrawer,
    openEditDrawer,
    closeFormDrawer,
    saveOperation,
    cancelOperation,
    finishOperation,
    dialog: confirmation.dialog,
  };
}
