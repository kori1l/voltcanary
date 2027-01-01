import {
  DashboardCapability,
  DashboardRecipientKind,
  dashboardRecipientKindSchema,
} from "../../../dashboards/dashboardAccessContract";
import { HttpStatus } from "../../../api/httpStatus";
import { useTranslation } from "react-i18next";
import { t as translate } from "../../../i18n";
import { useRef, useState } from "react";
import { Link } from "react-router-dom";
import { ApiError } from "../../../api/client";
import { listWorkspaces, type Workspace } from "../../workspaces/workspacesApi";
import * as api from "../model/dashboardSharingApi";
import { useTriggeredEffect } from "../../../components/useTriggeredEffect";

const capabilities = Object.values(DashboardCapability);
export function DashboardSharingSettings({ id }: { id: string }) {
  const { t } = useTranslation();
  const [audience, setAudience] = useState<api.DashboardAudience | null>(null),
    [workspaces, setWorkspaces] = useState<Workspace[]>([]),
    [workspace, setWorkspace] = useState("");
  const [subject, setSubject] = useState(""),
    [subjectKind, setSubjectKind] = useState<DashboardRecipientKind>(DashboardRecipientKind.USER),
    [selected, setSelected] = useState<DashboardCapability[]>([DashboardCapability.VIEW]),
    [reviewed, setReviewed] = useState(false);
  const [preview, setPreview] = useState<Awaited<
      ReturnType<typeof api.previewDashboardAudience>
    > | null>(null),
    [error, setError] = useState<string | null>(null),
    [busy, setBusy] = useState(false),
    [reload, setReload] = useState(0);
  const lock = useRef(false);
  useTriggeredEffect([reload], [id], () => {
    const c = new AbortController();
    setAudience(null);
    setPreview(null);
    void api
      .dashboardAudience(id, c.signal)
      .then((v) => {
        if (!c.signal.aborted) {
          setAudience(v);
          setWorkspace(v.workspaceId);
        }
      })
      .catch((e) => {
        if (!c.signal.aborted && !(e instanceof ApiError && e.status === HttpStatus.NOT_FOUND))
          setError(e instanceof Error ? e.message : translate("features.sharingUnavailable"));
      });
    void listWorkspaces(c.signal)
      .then((v) => {
        if (!c.signal.aborted) setWorkspaces(v);
      })
      .catch((e) => {
        if (!c.signal.aborted)
          setError(e instanceof Error ? e.message : translate("features.workspaceListUnavailable"));
      });
    return () => c.abort();
  });
  async function command(task: () => Promise<unknown>, refresh = true) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError(null);
    try {
      await task();
      if (refresh) {
        setReload((n) => n + 1);
        setReviewed(false);
      }
    } catch (e) {
      setPreview(null);
      setError(e instanceof Error ? e.message : t("features.sharingCommandFailed"));
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <section className="dashboard-settings-section">
      <h3>{t("features.teamSharing")}</h3>
      <Link to="/workspaces">{t("features.manageWorkspaceResources")}</Link>
      <p>{t("features.sharingGrantsADashboardCapabilityItNeverGrantsAccessTo")}</p>
      <fieldset disabled={busy}>
        <label>
          {t("features.workspace")}{" "}
          <select
            value={workspace}
            disabled={!!audience}
            onChange={(e) => setWorkspace(e.target.value)}
          >
            <option value="">{t("features.chooseWorkspace")}</option>
            {workspaces.map((w) => (
              <option key={w.id} value={w.id}>
                {w.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          <input
            type="checkbox"
            checked={reviewed}
            onChange={(e) => setReviewed(e.target.checked)}
          />{" "}
          {t("features.iReviewedTheWorkspaceRecipientAndExplicitCapabilities")}
        </label>
        {!audience ? (
          <button
            type="button"
            disabled={!reviewed || !workspace}
            onClick={() => void command(() => api.associateDashboardWorkspace(id, workspace))}
          >
            {t("features.associateDashboardWithWorkspace")}
          </button>
        ) : (
          <>
            <label>
              {t("features.recipientKind")}{" "}
              <select
                value={subjectKind}
                onChange={(e) => {
                  setSubjectKind(dashboardRecipientKindSchema.parse(e.target.value));
                  setPreview(null);
                  setReviewed(false);
                }}
              >
                <option value={DashboardRecipientKind.USER}>
                  {t("dashboardSharing.recipient.USER")}
                </option>
                <option value={DashboardRecipientKind.TEAM}>
                  {t("dashboardSharing.recipient.TEAM")}
                </option>
              </select>
            </label>
            <label>
              {t("features.activeWorkspaceRecipientId")}{" "}
              <input
                value={subject}
                onChange={(e) => {
                  setSubject(e.target.value);
                  setPreview(null);
                  setReviewed(false);
                }}
              />
            </label>
            {capabilities.map((capability) => (
              <label key={capability}>
                <input
                  type="checkbox"
                  disabled={capability === DashboardCapability.VIEW}
                  checked={selected.includes(capability)}
                  onChange={(e) => {
                    setSelected((prior) =>
                      e.target.checked
                        ? [...prior, capability]
                        : prior.filter((c) => c !== capability),
                    );
                    setReviewed(false);
                  }}
                />
                {t(`dashboardSharing.capability.${capability}`)}
              </label>
            ))}
            {subjectKind === DashboardRecipientKind.USER ? (
              <button
                type="button"
                disabled={!subject}
                onClick={() =>
                  void command(async () => {
                    setPreview(await api.previewDashboardAudience(id, [subject]));
                  }, false)
                }
              >
                {t("features.previewResourceUsability")}
              </button>
            ) : null}
            {preview ? (
              <ul>
                {preview.recipients.flatMap((r) =>
                  r.widgets.map((w) => (
                    <li key={r.userId + w.widgetId}>
                      {w.widgetId}:{" "}
                      {w.usable
                        ? t("features.hasSomeAuthorizedEvidence")
                        : t("features.resourceEvidenceUnavailable")}
                      {t("features.noResourceAccessGranted")}
                    </li>
                  )),
                )}
              </ul>
            ) : null}
            <button
              type="button"
              disabled={!reviewed || !subject}
              onClick={() =>
                void command(() =>
                  api.saveDashboardAudience(id, {
                    ...audience,
                    audience: [
                      ...audience.audience.filter(
                        (a) => a.subjectId !== subject || a.subjectKind !== subjectKind,
                      ),
                      { subjectId: subject, subjectKind, capabilities: selected },
                    ],
                  }),
                )
              }
            >
              {t("features.saveReviewedDashboardGrant")}
            </button>
            <ul>
              {audience.audience.map((a) => (
                <li key={a.subjectKind + a.subjectId}>
                  {t(`dashboardSharing.recipient.${a.subjectKind}`)} {a.subjectId}:{" "}
                  {a.capabilities
                    .map((capability) => t(`dashboardSharing.capability.${capability}`))
                    .join(", ")}
                  <button
                    type="button"
                    disabled={!reviewed}
                    onClick={() =>
                      void command(() =>
                        api.saveDashboardAudience(id, {
                          ...audience,
                          audience: audience.audience.filter((entry) => entry !== a),
                        }),
                      )
                    }
                  >
                    {t("features.revokeDashboardGrant")}
                  </button>
                </li>
              ))}
            </ul>
            <button
              type="button"
              disabled={!reviewed || subjectKind !== DashboardRecipientKind.USER || !subject}
              onClick={() => void command(() => api.transferDashboardOwner(id, subject))}
            >
              {t("features.transferDashboardOwnership")}
            </button>
          </>
        )}
      </fieldset>
      {error ? (
        <p role="alert">
          {error}
          <button
            type="button"
            onClick={() => {
              setError(null);
              setReload((n) => n + 1);
            }}
          >
            {t("features.reloadSharingBeforeRetry")}
          </button>
        </p>
      ) : null}
    </section>
  );
}
