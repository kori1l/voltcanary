import { useTriggeredEffect } from "./useTriggeredEffect";
import {
  useState,
  type Dispatch,
  type SetStateAction,
  useCallback,
  useEffectEvent,
  useRef,
} from "react";
import {
  clearScopedDraft,
  readPrivateLegacyDraft,
  readScopedDraft,
  saveScopedDraft,
  scopedDraftKey,
  type DraftScope,
} from "./scopedDrafts";

export function useScopedDraftValue<T extends object>(
  scope: DraftScope | null,
  initial: T,
  decode: (value: Record<string, unknown>) => Partial<T> | null,
  legacyKey?: string,
  allowedFields = Object.keys(initial),
) {
  const key = scope ? scopedDraftKey(scope) : "volatile";
  const restore = () =>
    readScopedDraft(scope, decode) ??
    (legacyKey ? readPrivateLegacyDraft(scope, legacyKey, decode, allowedFields) : null);
  const [stored, setStored] = useState(() => {
    const saved = restore();
    return { key, value: saved ? { ...initial, ...saved } : initial, restored: Boolean(saved) };
  });
  const value = stored.key === key ? stored.value : initial;
  const latestInitial = useRef(initial);
  latestInitial.current = initial;
  const restoreScope = useEffectEvent(() => {
    const saved = restore();
    setStored({ key, value: saved ? { ...initial, ...saved } : initial, restored: Boolean(saved) });
  });
  useTriggeredEffect([key], [], () => restoreScope());
  const persist = useEffectEvent((next: T) => {
    if (stored.key !== key || !scope) return;
    if (JSON.stringify(next) === JSON.stringify(initial)) clearScopedDraft(scope);
    else saveScopedDraft(scope, next, allowedFields);
  });
  useTriggeredEffect([key], [value], () => persist(value));
  const update: Dispatch<SetStateAction<T>> = useCallback(
    (next) =>
      setStored((previous) => ({
        key,
        value:
          typeof next === "function"
            ? next(previous.key === key ? previous.value : latestInitial.current)
            : next,
        restored: previous.key === key && previous.restored,
      })),
    [key],
  );
  const clear = () => {
    clearScopedDraft(scope);
    setStored({ key, value: initial, restored: false });
  };
  return [value, update, clear, stored.key === key && stored.restored] as const;
}
