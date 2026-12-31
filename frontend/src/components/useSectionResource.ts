import { isOneOf } from "../shared/valueMembership";
import { HttpStatus } from "../api/httpStatus";
import { useTranslation } from "react-i18next";
import { t } from "../i18n";
import { useCallback, useRef, useState, useSyncExternalStore } from "react";
import { ApiError, sessionIdentityRevision, subscribeSession } from "../api/client";
import { useTriggeredEffect } from "./useTriggeredEffect";

/** Loading state of one section of a page. */
export const ResourceStatus = {
  IDLE: "idle",
  WAITING_DEPENDENCY: "waiting-dependency",
  LOADING: "loading",
  READY: "ready",
  EMPTY: "empty",
  ERROR: "error",
  STALE: "stale",
  NO_ACCESS: "no-access",
} as const;
export type ResourceStatus = (typeof ResourceStatus)[keyof typeof ResourceStatus];

export interface SectionResource<T> {
  data: T | null;
  status: ResourceStatus;
  error: string | null;
  receivedAt: string | null;
  refreshing: boolean;
}
export const initialResource = <T>(
  status: SectionResource<T>["status"] = ResourceStatus.IDLE,
): SectionResource<T> => ({ data: null, status, error: null, receivedAt: null, refreshing: false });
export function failedResource<T>(
  previous: SectionResource<T>,
  error: unknown,
): SectionResource<T> {
  const denied =
    error instanceof ApiError &&
    isOneOf(error.status, [HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN]);
  return {
    ...(denied ? initialResource<T>() : previous),
    status: denied
      ? ResourceStatus.NO_ACCESS
      : previous.data === null
        ? ResourceStatus.ERROR
        : ResourceStatus.STALE,
    error: error instanceof Error ? error.message : t("components.couldNotLoadThisSection"),
    refreshing: false,
  };
}
const initial = initialResource;

export function useSectionResource<T>(scope = "default") {
  useTranslation();
  const identity = useSyncExternalStore(subscribeSession, sessionIdentityRevision);
  scope = `${identity}:${scope}`;
  const [stored, setStored] = useState<{ scope: string; state: SectionResource<T> }>({
    scope,
    state: initial<T>(),
  });
  const request = useRef(0);
  useTriggeredEffect([scope], [], () => () => {
    request.current += 1;
  });
  const load = useCallback(
    async (
      loader: () => Promise<T>,
      isEmpty: (data: T) => boolean = () => false,
    ): Promise<T | null> => {
      const generation = ++request.current;
      setStored((previous) => {
        const state = previous.scope === scope ? previous.state : initial<T>();
        return {
          scope,
          state: {
            ...state,
            status: state.data === null ? ResourceStatus.LOADING : state.status,
            error: null,
            refreshing: true,
          },
        };
      });
      try {
        const data = await loader();
        if (generation !== request.current) return null;
        setStored({
          scope,
          state: {
            data,
            status: isEmpty(data) ? ResourceStatus.EMPTY : ResourceStatus.READY,
            error: null,
            receivedAt: new Date().toISOString(),
            refreshing: false,
          },
        });
        return data;
      } catch (error) {
        if (generation !== request.current) return null;
        if (error instanceof DOMException && error.name === "AbortError") {
          setStored((previous) =>
            previous.scope === scope
              ? {
                  scope,
                  state: {
                    ...previous.state,
                    status:
                      previous.state.status === ResourceStatus.LOADING
                        ? ResourceStatus.IDLE
                        : previous.state.status,
                    refreshing: false,
                  },
                }
              : previous,
          );
          return null;
        }
        setStored((previous) => ({
          scope,
          state: failedResource(previous.scope === scope ? previous.state : initial<T>(), error),
        }));
        return null;
      }
    },
    [scope],
  );
  const update = useCallback(
    (mutator: (data: T) => T) => {
      setStored((previous) =>
        previous.scope === scope && previous.state.data !== null
          ? { scope, state: { ...previous.state, data: mutator(previous.state.data) } }
          : previous,
      );
    },
    [scope],
  );
  const progress = useCallback(
    (data: T) => {
      setStored((previous) =>
        previous.scope === scope
          ? {
              scope,
              state: { ...previous.state, data, status: ResourceStatus.READY, refreshing: true },
            }
          : previous,
      );
    },
    [scope],
  );
  const waitForDependency = useCallback(
    (error: string | null = null) => {
      request.current += 1;
      setStored({
        scope,
        state: {
          ...initial<T>(error ? ResourceStatus.ERROR : ResourceStatus.WAITING_DEPENDENCY),
          error,
        },
      });
    },
    [scope],
  );
  const setData = useCallback(
    (value: T | ((previous: T) => T)) => {
      request.current += 1;
      setStored((previous) => {
        if (
          typeof value === "function" &&
          (previous.scope !== scope || previous.state.data === null)
        )
          return previous;
        const data =
          typeof value === "function"
            ? (value as (previous: T) => T)(previous.state.data as T)
            : value;
        return {
          scope,
          state: {
            data,
            status: ResourceStatus.READY,
            error: null,
            receivedAt: new Date().toISOString(),
            refreshing: false,
          },
        };
      });
    },
    [scope],
  );
  return {
    ...(stored.scope === scope ? stored.state : initial<T>()),
    load,
    update,
    progress,
    setData,
    waitForDependency,
  };
}
