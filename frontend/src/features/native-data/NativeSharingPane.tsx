import { codeLabel } from "../../shared/codeLabel";
import { activeLanguage } from "../../i18n";
import { LoadFailure } from "../../components/LoadFailure";
import {
  NativeAccessAction,
  NativeAccessReviewStatus,
  NativeRowScopeMode,
  nativeAccessActionLabels,
  nativeAccessReviewLabels,
  nativeSubjectLabels,
  optionalNativeAccessActions,
  ResourceSubjectKind,
  resourceSubjectKindSchema,
  sharingPolicy,
  type NativeAccessAction as AccessAction,
} from "./nativeSharingContract";
import { WorkspaceMemberStatus } from "../workspaces/workspaceContract";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import {
  listMembers,
  listTeams,
  listWorkspaces,
  type Member,
  type Team,
  type Workspace,
} from "../workspaces/workspacesApi";
import {
  nativeDataApi,
  type Dataset,
  type SharingGrant,
  type SharingReview,
} from "./nativeDataApi";
import { useTriggeredEffect } from "../../components/useTriggeredEffect";

const SHARING_REVIEW_PARAMETER = "sharingReview";
const INITIAL_REFRESH_REVISION = 0;
const REFRESH_REVISION_STEP = 1;
const SharingCommand = { PREPARE: "prepare", APPLY: "apply", REVOKE: "revoke" } as const;
type SharingCommand = (typeof SharingCommand)[keyof typeof SharingCommand];

export function NativeSharingPane({ dataset, onClose }: { dataset: Dataset; onClose: () => void }) {
  const { t } = useTranslation();
  const actionList = (actions: readonly AccessAction[]) =>
    new Intl.ListFormat(activeLanguage()).format(
      actions.map((action) => t(nativeAccessActionLabels[action])),
    );
  const [params, setParams] = useSearchParams();
  const savedId = params.get(SHARING_REVIEW_PARAMETER);
  const [grants, setGrants] = useState<SharingGrant[]>([]);
  const [review, setReview] = useState<SharingReview | null>(null);
  const [workspace, setWorkspace] = useState("");
  const [workspaces, setWorkspaces] = useState<Workspace[]>([]);
  const [workspacesFailed, setWorkspacesFailed] = useState(false);
  const [workspacesAttempt, setWorkspacesAttempt] = useState(0);
  const [members, setMembers] = useState<Member[] | null>(null);
  const [teams, setTeams] = useState<Team[] | null>(null);
  const [directoryLoading, setDirectoryLoading] = useState(false);
  const [kind, setKind] = useState<ResourceSubjectKind>(ResourceSubjectKind.USER);
  const [subject, setSubject] = useState("");
  const [read, setRead] = useState<string[]>([]);
  const [write, setWrite] = useState<string[]>([]);
  const [actions, setActions] = useState<AccessAction[]>([NativeAccessAction.READ]);
  const [allRows, setAllRows] = useState(false);
  const [rows, setRows] = useState("");
  const [pendingRevoke, setPendingRevoke] = useState<{ grant: SharingGrant; key: string } | null>(
    null,
  );
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [refresh, setRefresh] = useState(INITIAL_REFRESH_REVISION);
  const visible = review?.reviewId === savedId ? review : null;

  useTriggeredEffect([workspacesAttempt], [], () => {
    const controller = new AbortController();
    setWorkspacesFailed(false);
    void listWorkspaces(controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setWorkspaces(result);
      })
      .catch(() => {
        if (!controller.signal.aborted) setWorkspacesFailed(true);
      });
    return () => controller.abort();
  });

  useEffect(() => {
    setMembers(null);
    setTeams(null);
    if (!workspace) {
      setDirectoryLoading(false);
      return;
    }
    const controller = new AbortController();
    setDirectoryLoading(true);
    void Promise.allSettled([
      listMembers(workspace, controller.signal),
      listTeams(workspace, controller.signal),
    ]).then(([users, groups]) => {
      if (controller.signal.aborted) return;
      if (users.status === "fulfilled")
        setMembers(users.value.filter((member) => member.status === WorkspaceMemberStatus.ACTIVE));
      if (groups.status === "fulfilled") setTeams(groups.value);
      setDirectoryLoading(false);
    });
    return () => controller.abort();
  }, [workspace]);

  const recipients =
    kind === ResourceSubjectKind.USER
      ? members?.map((member) => ({ id: member.userId, label: member.userId }))
      : teams?.map((team) => ({ id: team.id, label: team.name }));

  useTriggeredEffect([refresh], [dataset.id], () => {
    const controller = new AbortController();
    void nativeDataApi
      .grants(dataset.id, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setGrants(result);
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message);
      });
    return () => controller.abort();
  });

  useEffect(() => {
    if (!savedId || busy) return;
    const controller = new AbortController();
    void nativeDataApi
      .inspectSharing(dataset.id, savedId, controller.signal)
      .then((result) => {
        if (!controller.signal.aborted) setReview(result);
      })
      .catch((failure: Error) => {
        if (!controller.signal.aborted) setError(failure.message);
      });
    return () => controller.abort();
  }, [dataset.id, savedId, busy]);

  function remember(id: string | null) {
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        if (id) next.set(SHARING_REVIEW_PARAMETER, id);
        else next.delete(SHARING_REVIEW_PARAMETER);
        return next;
      },
      { replace: true },
    );
  }

  async function run(action: SharingCommand) {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      if (action === SharingCommand.PREPARE) {
        const result = await nativeDataApi.prepareSharing(
          dataset.id,
          {
            workspaceId: workspace.trim(),
            subject: { kind, id: subject.trim() },
            policy: {
              readFieldIds: read,
              writeFieldIds: write,
              actions,
              rows: {
                mode: allRows ? NativeRowScopeMode.ALL : NativeRowScopeMode.IDS,
                recordIds: allRows ? [] : [...new Set(rows.split(/[,\s]+/).filter(Boolean))],
              },
            },
          },
          crypto.randomUUID(),
        );
        setReview(result);
        remember(result.reviewId);
      }
      if (action === SharingCommand.APPLY && visible) {
        setReview(await nativeDataApi.applySharing(dataset.id, visible));
        setRefresh((value) => value + REFRESH_REVISION_STEP);
      }
      if (action === SharingCommand.REVOKE && pendingRevoke) {
        await nativeDataApi.revokeSharing(dataset.id, pendingRevoke.grant, pendingRevoke.key);
        setPendingRevoke(null);
        setRefresh((value) => value + REFRESH_REVISION_STEP);
      }
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : t("nativeSharing.invalidDefinition"));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel form-stack" aria-label={t("features.workspaceAccess")}>
      <h2>{t("features.workspaceAccess")}</h2>
      {error ? <p role="alert">{error}</p> : null}
      {grants.length ? (
        <ul>
          {grants.map((grant) => (
            <li key={grant.grantId}>
              {codeLabel(grant.subjectKind)} {grant.subjectId} · {actionList(grant.policy.actions)}{" "}
              · {t("nativeSharing.readableFields", { count: grant.policy.readFieldIds.length })}{" "}
              <button
                type="button"
                className="ghost-button"
                disabled={busy || Boolean(pendingRevoke)}
                onClick={() => setPendingRevoke({ grant, key: crypto.randomUUID() })}
              >
                {t("devices.revoke")}
              </button>
            </li>
          ))}
        </ul>
      ) : null}
      {pendingRevoke ? (
        <div className="action-row">
          <span>
            <Trans
              i18nKey="features.revokeAccessFor2"
              values={{ value0: pendingRevoke.grant.subjectId }}
            />
          </span>
          <button
            type="button"
            className="primary-button"
            disabled={busy}
            onClick={() => void run(SharingCommand.REVOKE)}
          >
            {t("features.confirmRevoke")}
          </button>
          <button
            type="button"
            className="ghost-button"
            disabled={busy}
            onClick={() => setPendingRevoke(null)}
          >
            {t("components.cancel")}
          </button>
        </div>
      ) : null}
      {!savedId ? (
        <form
          className="form-stack"
          onSubmit={(event) => {
            event.preventDefault();
            void run(SharingCommand.PREPARE);
          }}
        >
          <label>
            {t("features.workspace")}{" "}
            <select
              required
              value={workspace}
              disabled={busy}
              onChange={(event) => {
                setWorkspace(event.target.value);
                setSubject("");
              }}
            >
              <option value="">{t("features.selectWorkspace")}</option>
              {workspaces.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.name}
                </option>
              ))}
            </select>
          </label>
          {workspacesFailed ? (
            <LoadFailure
              message={t("features.workspaceListUnavailable")}
              onRetry={() => setWorkspacesAttempt((value) => value + 1)}
            />
          ) : null}
          <label>
            {t("features.recipientType")}{" "}
            <select
              value={kind}
              disabled={busy}
              onChange={(event) => {
                setKind(resourceSubjectKindSchema.parse(event.target.value));
                setSubject("");
              }}
            >
              <option value={ResourceSubjectKind.USER}>{t("features.user2")}</option>
              <option value={ResourceSubjectKind.TEAM}>{t("features.team2")}</option>
            </select>
          </label>
          {recipients ? (
            <label>
              {kind === ResourceSubjectKind.USER ? t("features.member") : t("features.team2")}
              <select
                required
                value={subject}
                disabled={busy || directoryLoading}
                onChange={(event) => setSubject(event.target.value)}
              >
                <option value="">{t("features.selectRecipient")}</option>
                {recipients.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.label}
                  </option>
                ))}
              </select>
            </label>
          ) : (
            <label>
              {kind === ResourceSubjectKind.USER ? t("features.userId") : t("features.teamId")}
              <input
                required
                value={subject}
                disabled={busy || !workspace || directoryLoading}
                onChange={(event) => setSubject(event.target.value)}
              />
            </label>
          )}
          <fieldset disabled={busy}>
            <legend>{t("features.fields")}</legend>
            {dataset.definition.fields.map((field) => (
              <div className="action-row" key={field.id}>
                <label>
                  <input
                    type="checkbox"
                    checked={read.includes(field.id)}
                    onChange={(event) => {
                      setRead((values) =>
                        event.target.checked
                          ? [...values, field.id]
                          : values.filter((id) => id !== field.id),
                      );
                      if (!event.target.checked)
                        setWrite((values) => values.filter((id) => id !== field.id));
                    }}
                  />{" "}
                  {t("features.read")} {field.label}
                </label>
                <label>
                  <input
                    type="checkbox"
                    disabled={!read.includes(field.id)}
                    checked={write.includes(field.id)}
                    onChange={(event) =>
                      setWrite((values) =>
                        event.target.checked
                          ? [...values, field.id]
                          : values.filter((id) => id !== field.id),
                      )
                    }
                  />{" "}
                  {t("features.write")} {field.label}
                </label>
              </div>
            ))}
          </fieldset>
          <fieldset disabled={busy}>
            <legend>{t("features.rowsAndActions")}</legend>
            <label>
              <input
                type="checkbox"
                checked={allRows}
                onChange={(event) => setAllRows(event.target.checked)}
              />{" "}
              {t("features.allRows")}
            </label>
            {!allRows ? (
              <label>
                {t("features.recordIds")}{" "}
                <textarea value={rows} onChange={(event) => setRows(event.target.value)} />
              </label>
            ) : null}
            {optionalNativeAccessActions.map((action) => (
              <label key={action}>
                <input
                  type="checkbox"
                  checked={actions.includes(action)}
                  onChange={(event) =>
                    setActions((values) =>
                      event.target.checked
                        ? [...values, action]
                        : values.filter((value) => value !== action),
                    )
                  }
                />
                {t(nativeAccessActionLabels[action])}
              </label>
            ))}
          </fieldset>
          <button
            type="submit"
            className="primary-button"
            disabled={busy || directoryLoading || !workspace || !subject || !read.length}
          >
            {t("features.reviewAccess")}
          </button>
        </form>
      ) : visible ? (
        <>
          <p role="status">{t(nativeAccessReviewLabels[visible.status])}</p>
          <p>
            <Trans
              i18nKey="features.inWorkspace2"
              values={{
                value0: t(nativeSubjectLabels[visible.definition.subject.kind]),
                value1: visible.definition.subject.id,
                value2: visible.definition.workspaceId,
              }}
            />
          </p>
          <p>
            {actionList(visible.definition.policy.actions)} ·{" "}
            {visible.definition.policy.rows.mode === NativeRowScopeMode.ALL
              ? t("features.allRows")
              : t("nativeSharing.selectedRows", {
                  count: visible.definition.policy.rows.recordIds.length,
                })}
          </p>
          <details>
            <summary>{t("features.fieldAndRowIds")}</summary>
            <pre>
              {JSON.stringify(visible.definition.policy, null, sharingPolicy.jsonIndentation)}
            </pre>
          </details>
          {visible.status === NativeAccessReviewStatus.PREPARED ? (
            <button
              type="button"
              className="primary-button"
              disabled={busy || Date.parse(visible.expiresAt) <= Date.now()}
              onClick={() => void run(SharingCommand.APPLY)}
            >
              {t("features.grantAccess")}
            </button>
          ) : null}
        </>
      ) : (
        <p role="status">{t("features.loadingSavedAccessReview")}</p>
      )}
      <button
        type="button"
        className="ghost-button"
        disabled={busy}
        onClick={() => {
          remember(null);
          onClose();
        }}
      >
        {t("features.backToRecords")}
      </button>
    </section>
  );
}
