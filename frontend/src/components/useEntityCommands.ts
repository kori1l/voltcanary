import { isOneOf } from "../shared/valueMembership";
import { HttpStatus } from "../api/httpStatus";
import { t } from "../i18n";
import { useTranslation } from "react-i18next";
import { useEffect, useRef, useState } from "react";
import { ApiError, sessionIdentityRevision } from "../api/client";

/** State of one command that a person started. */
export const CommandPhase = {
  IDLE: "idle",
  REVIEWING: "reviewing",
  SUBMITTING: "submitting",
  COMMITTED: "committed",
  UNKNOWN_RESULT: "unknown-result",
  FAILED: "failed",
} as const;
export type CommandPhase = (typeof CommandPhase)[keyof typeof CommandPhase];
export interface CommandOutcome {
  phase: CommandPhase;
  label: string;
  result?: unknown;
  error?: string;
  refreshError?: string;
  code?: string;
  fieldErrors?: Record<string, string>;
}
export function commandGuidance(error: unknown) {
  const status = error instanceof ApiError ? error.status : 0;
  if (status === HttpStatus.UNAUTHORIZED)
    return t("components.yourSessionChangedOrExpiredSignInAndReview");
  if (status === HttpStatus.FORBIDDEN)
    return t("components.accessDeniedCheckYourPermissionsForThisResource");
  if (isOneOf(status, [HttpStatus.BAD_REQUEST, HttpStatus.UNPROCESSABLE_ENTITY]))
    return t("components.theServerRejectedTheseValuesReviewTheFormFields");
  if (status === HttpStatus.CONFLICT)
    return t("components.theResourceChangedOrHasBlockingDependenciesRefreshAnd");
  if (status === HttpStatus.TOO_MANY_REQUESTS)
    return t("components.tooManyRequestsWaitBeforeTryingAgain");
  if (status >= HttpStatus.INTERNAL_SERVER_ERROR)
    return t("components.aRequiredServiceIsUnavailableRefreshTheRecordsBefore");
  return t("components.theResponseWasNotConfirmedRefreshAndReviewExisting");
}
export function useEntityCommands() {
  const { t } = useTranslation();
  const [outcomes, setOutcomes] = useState<Record<string, CommandOutcome>>({});
  const locked = useRef(new Set<string>());
  const reads = useRef(new Map<string, () => Promise<unknown>>());
  const active = useRef(true);
  useEffect(() => {
    active.current = true;
    return () => {
      active.current = false;
    };
  }, []);
  function publish(key: string, value: CommandOutcome, identity: number) {
    if (active.current && identity === sessionIdentityRevision())
      setOutcomes((current) => ({ ...current, [key]: value }));
  }
  async function retryRead(key: string) {
    const refresh = reads.current.get(key);
    if (!refresh) return;
    const identity = sessionIdentityRevision();
    try {
      const result = await refresh();
      if (result === false || result === null) throw new Error(t("components.unavailableRead"));
      if (active.current && identity === sessionIdentityRevision())
        setOutcomes((current) =>
          current[key]
            ? { ...current, [key]: { ...current[key], refreshError: undefined } }
            : current,
        );
    } catch {
      if (active.current && identity === sessionIdentityRevision())
        setOutcomes((current) =>
          current[key]
            ? {
                ...current,
                [key]: {
                  ...current[key],
                  refreshError: t("components.recordsUnavailableRetryThisReadTheCommandWillNot"),
                },
              }
            : current,
        );
    }
  }
  async function run<T>(
    key: string,
    options: {
      label: string;
      review?: () => Promise<boolean>;
      mutate: () => Promise<T>;
      onCommitted?: (result: T) => void;
      refresh?: () => Promise<unknown>;
      nonIdempotent?: boolean;
    },
  ): Promise<T | null> {
    if (locked.current.has(key)) return null;
    locked.current.add(key);
    const identity = sessionIdentityRevision();
    let outcome: CommandOutcome = { phase: CommandPhase.REVIEWING, label: options.label };
    let submitted = false;
    publish(key, outcome, identity);
    try {
      if (options.review && !(await options.review())) {
        publish(key, { phase: CommandPhase.IDLE, label: options.label }, identity);
        return null;
      }
      if (!active.current || identity !== sessionIdentityRevision()) return null;
      publish(key, { phase: CommandPhase.SUBMITTING, label: options.label }, identity);
      submitted = true;
      const result = await options.mutate();
      if (!active.current || identity !== sessionIdentityRevision()) return null;
      outcome = { phase: CommandPhase.COMMITTED, label: options.label, result };
      publish(key, outcome, identity);
      options.onCommitted?.(result);
      if (options.refresh) {
        reads.current.set(key, options.refresh);
        try {
          const read = await options.refresh();
          if (read === false || read === null) throw new Error(t("components.unavailableRead"));
        } catch {
          outcome = {
            ...outcome,
            refreshError: t("components.savedButRecordsAreUnavailableRetryTheReadDo"),
          };
          publish(key, outcome, identity);
        }
      }
      return result;
    } catch (error) {
      if (outcome.phase === CommandPhase.COMMITTED) {
        publish(
          key,
          {
            ...outcome,
            refreshError: t("components.savedLocalEvidenceCouldNotBeUpdatedRefreshThe"),
          },
          identity,
        );
        return outcome.result as T;
      }
      const status = error instanceof ApiError ? error.status : 0;
      const unknown =
        submitted &&
        (status === 0 ||
          isOneOf(status, [
            HttpStatus.BAD_GATEWAY,
            HttpStatus.SERVICE_UNAVAILABLE,
            HttpStatus.GATEWAY_TIMEOUT,
          ]));
      outcome = {
        phase: unknown ? CommandPhase.UNKNOWN_RESULT : CommandPhase.FAILED,
        label: options.label,
        error: commandGuidance(error),
        code: error instanceof ApiError ? error.code : undefined,
        fieldErrors: error instanceof ApiError ? error.fieldErrors : undefined,
      };
      publish(key, outcome, identity);
      if (unknown && options.refresh) {
        reads.current.set(key, options.refresh);
        await retryRead(key);
      }
      if (unknown && options.nonIdempotent) return null; // Retain the lock until the owning workflow reconciles a canonical record.
      return null;
    } finally {
      if (!(outcome.phase === CommandPhase.UNKNOWN_RESULT && options.nonIdempotent))
        locked.current.delete(key);
    }
  }
  function reconcile(key: string, result: unknown) {
    locked.current.delete(key);
    setOutcomes((current) =>
      current[key]
        ? {
            ...current,
            [key]: {
              ...current[key],
              label: t("components.existingRecordConfirmed"),
              phase: CommandPhase.COMMITTED,
              result,
              error: undefined,
              refreshError: undefined,
            },
          }
        : current,
    );
  }
  const isPending = (key: string) =>
    isOneOf(outcomes[key]?.phase ?? CommandPhase.IDLE, [
      CommandPhase.REVIEWING,
      CommandPhase.SUBMITTING,
    ]);
  const isBlocked = (key: string) =>
    isPending(key) || outcomes[key]?.phase === CommandPhase.UNKNOWN_RESULT;
  return { outcomes, run, retryRead, reconcile, isPending, isBlocked };
}
