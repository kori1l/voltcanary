import { useTriggeredEffect } from "../../../components/useTriggeredEffect";
import { isOneOf } from "../../../shared/valueMembership";
import { HttpStatus } from "../../../api/httpStatus";
import { useTranslation } from "react-i18next";
import { EditorStatus, editorStatusLabels } from "../model/dashboardUiStates";
import { useEffect, useRef, useState, useCallback, useEffectEvent } from "react";
import { ApiError, sessionIdentityRevision } from "../../../api/client";
import {
  commandKey,
  getDashboardDraft,
  publishDashboard,
  saveDashboardDraft,
  type DashboardDefinition,
  type DashboardDraft,
  type DashboardMetadata,
} from "../../../dashboards/dashboardsApi";
import { useWorkflowDraft } from "../../../components/workflowDraftContext";
import { clearRecovery, readRecovery, writeRecovery } from "../model/dashboardRecovery";

const MAX_UNDO_HISTORY = 20;
const AUTOSAVE_DELAY_MS = 2000;

export function useDashboardEditor(metadata: DashboardMetadata, initial: DashboardDraft) {
  const [definition, setDefinition] = useState(initial.definition);
  const [draft, setDraft] = useState(initial);
  const { t } = useTranslation();
  const [state, setState] = useState<EditorStatus>(EditorStatus.Saved);
  const [detail, setDetail] = useState("");
  function failed(status: EditorStatus, error: unknown) {
    setState(status);
    setDetail(error instanceof Error ? `: ${error.message}` : "");
  }
  const [conflict, setConflict] = useState(false);
  const [denied, setDenied] = useState(false);
  const [latestConflict, setLatestConflict] = useState<DashboardDraft | null>(null);
  const [latestConflictFailed, setLatestConflictFailed] = useState(false);
  const [conflictAttempt, setConflictAttempt] = useState(0);
  const [recovery, setRecovery] = useState(() => readRecovery(metadata, initial.baseRevision));
  const [history, setHistory] = useState<{
    past: DashboardDefinition[];
    future: DashboardDefinition[];
  }>({ past: [], future: [] });
  const current = useRef(definition);
  current.current = definition;
  const canonical = useRef(initial);
  const alive = useRef(true);
  const identity = useRef(sessionIdentityRevision());
  const lock = useRef<Promise<DashboardDraft | null> | null>(null);
  const publishing = useRef(false);
  const publishKey = useRef<{ etag: string; key: string } | null>(null);
  const saved = useRef(JSON.stringify(initial.definition));
  const dirty = JSON.stringify(definition) !== saved.current;
  const valid = useCallback(
    () => alive.current && identity.current === sessionIdentityRevision(),
    [],
  );
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);
  function discard() {
    clearRecovery(metadata, canonical.current.baseRevision);
    setDefinition(canonical.current.definition);
    setRecovery(null);
    setHistory({ past: [], future: [] });
  }
  useWorkflowDraft(dirty, discard);
  function edit(next: DashboardDefinition) {
    if (publishing.current || denied) return;
    if (JSON.stringify(next) === JSON.stringify(current.current)) return;
    const before = current.current;
    current.current = next;
    setHistory((previous) => ({
      past: [...previous.past, before].slice(-MAX_UNDO_HISTORY),
      future: [],
    }));
    setDefinition(next);
    setState(JSON.stringify(next) === saved.current ? EditorStatus.Saved : EditorStatus.Unsaved);
    writeRecovery(metadata, canonical.current.baseRevision, next);
  }
  function undo() {
    const prior = history.past[history.past.length - 1];
    if (!prior) return;
    setHistory({
      past: history.past.slice(0, -1),
      future: [definition, ...history.future].slice(0, MAX_UNDO_HISTORY),
    });
    setDefinition(prior);
    if (JSON.stringify(prior) === saved.current)
      clearRecovery(metadata, canonical.current.baseRevision);
    else writeRecovery(metadata, canonical.current.baseRevision, prior);
    setState(JSON.stringify(prior) === saved.current ? EditorStatus.Saved : EditorStatus.Unsaved);
  }
  function redo() {
    const next = history.future[0];
    if (!next) return;
    setHistory({
      past: [...history.past, definition].slice(-MAX_UNDO_HISTORY),
      future: history.future.slice(1),
    });
    setDefinition(next);
    if (JSON.stringify(next) === saved.current)
      clearRecovery(metadata, canonical.current.baseRevision);
    else writeRecovery(metadata, canonical.current.baseRevision, next);
    setState(JSON.stringify(next) === saved.current ? EditorStatus.Saved : EditorStatus.Unsaved);
  }
  async function save(): Promise<DashboardDraft | null> {
    if (lock.current) return lock.current;
    if (conflict || denied || !valid()) return null;
    const snapshot = current.current;
    if (JSON.stringify(snapshot) === saved.current) return canonical.current;
    setState(EditorStatus.Saving);
    const operation = (async () => {
      try {
        const response = await saveDashboardDraft(canonical.current, snapshot);
        if (!valid()) return null;
        canonical.current = response;
        saved.current = JSON.stringify(snapshot);
        setDraft(response);
        const same = JSON.stringify(current.current) === saved.current;
        setState(same ? EditorStatus.Saved : EditorStatus.Unsaved);
        if (same) clearRecovery(metadata, response.baseRevision);
        else writeRecovery(metadata, response.baseRevision, current.current);
        return response;
      } catch (error) {
        if (valid()) {
          failed(EditorStatus.SaveFailed, error);
          if (error instanceof ApiError && error.status === HttpStatus.CONFLICT) setConflict(true);
          if (
            error instanceof ApiError &&
            isOneOf(error.status, [
              HttpStatus.UNAUTHORIZED,
              HttpStatus.FORBIDDEN,
              HttpStatus.NOT_FOUND,
            ])
          ) {
            clearRecovery(metadata, canonical.current.baseRevision);
            setRecovery(null);
            setDenied(true);
          }
        }
        return null;
      } finally {
        lock.current = null;
      }
    })();
    lock.current = operation;
    return operation;
  }
  const autosave = useEffectEvent(save);
  useTriggeredEffect([definition, draft.etag], [conflict, denied, recovery, dirty], () => {
    if (!dirty || conflict || denied || recovery || publishing.current) return;
    const timer = window.setTimeout(() => void autosave(), AUTOSAVE_DELAY_MS);
    return () => window.clearTimeout(timer);
  });
  useTriggeredEffect([conflictAttempt], [conflict, metadata.id, valid], () => {
    if (!conflict) return;
    const controller = new AbortController();
    setLatestConflictFailed(false);
    void getDashboardDraft(metadata.id, controller.signal)
      .then((latest) => {
        if (valid() && !controller.signal.aborted) setLatestConflict(latest);
      })
      .catch(() => {
        if (valid() && !controller.signal.aborted) setLatestConflictFailed(true);
      });
    return () => controller.abort();
  });
  async function publish() {
    if (publishing.current || conflict || denied || recovery) return false;
    publishing.current = true;
    setState(EditorStatus.Publishing);
    try {
      if (lock.current) await lock.current;
      const latest = await save();
      if (!latest || !valid()) return false;
      if (!publishKey.current || publishKey.current.etag !== latest.etag)
        publishKey.current = { etag: latest.etag, key: commandKey() };
      await publishDashboard(latest, publishKey.current.key);
      if (!valid()) return false;
      const fresh = await getDashboardDraft(metadata.id);
      if (!valid()) return false;
      canonical.current = fresh;
      saved.current = JSON.stringify(fresh.definition);
      setDefinition(fresh.definition);
      setDraft(fresh);
      setHistory({ past: [], future: [] });
      clearRecovery(metadata, latest.baseRevision);
      setState(EditorStatus.Published);
      publishKey.current = null;
      return true;
    } catch (error) {
      if (valid()) {
        failed(EditorStatus.PublishFailed, error);
        if (error instanceof ApiError && error.status === HttpStatus.CONFLICT) setConflict(true);
        if (
          error instanceof ApiError &&
          isOneOf(error.status, [
            HttpStatus.UNAUTHORIZED,
            HttpStatus.FORBIDDEN,
            HttpStatus.NOT_FOUND,
          ])
        ) {
          clearRecovery(metadata, canonical.current.baseRevision);
          setDenied(true);
        }
      }
      return false;
    } finally {
      publishing.current = false;
    }
  }
  async function resolve(keepLocal: boolean) {
    if (lock.current || publishing.current || denied || (keepLocal && !latestConflict)) return;
    try {
      const fresh = await getDashboardDraft(metadata.id);
      if (!valid()) return;
      if (keepLocal && latestConflict?.etag !== fresh.etag) {
        setLatestConflict(fresh);
        setState(EditorStatus.RevisionChanged);
        return;
      }
      clearRecovery(metadata, canonical.current.baseRevision);
      canonical.current = fresh;
      saved.current = JSON.stringify(fresh.definition);
      setDraft(fresh);
      setConflict(false);
      setLatestConflict(null);
      setRecovery(null);
      setHistory({ past: [], future: [] });
      if (!keepLocal) setDefinition(fresh.definition);
      else writeRecovery(metadata, fresh.baseRevision, current.current);
      setState(keepLocal ? EditorStatus.Reapplication : EditorStatus.Saved);
    } catch (error) {
      if (valid()) failed(EditorStatus.Unavailable, error);
    }
  }
  return {
    definition,
    draft,
    state,
    status: t(editorStatusLabels[state], { detail }),
    dirty,
    conflict,
    denied,
    latestConflict,
    latestConflictFailed,
    retryLatestConflict: () => setConflictAttempt((value) => value + 1),
    recovery,
    edit,
    save,
    publish,
    resolve,
    discard,
    undo,
    redo,
    canUndo: history.past.length > 0,
    canRedo: history.future.length > 0,
    restoreRecovery: () => {
      if (recovery) {
        edit(recovery);
        setRecovery(null);
      }
    },
    dismissRecovery: () => {
      clearRecovery(metadata, draft.baseRevision);
      setRecovery(null);
    },
  };
}

export type DashboardEditorState = ReturnType<typeof useDashboardEditor>;
