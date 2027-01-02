import { codeLabel } from "../../../shared/codeLabel";
import { CommandPhase, useEntityCommands } from "../../../components/useEntityCommands";
import {
  BASELINE_POLICY_SOURCE,
  type MlResolvedPolicy,
  MlDeploymentMode,
  MlDeploymentScope,
} from "../../../analytics/mlDeploymentContract";
import { predictionFallbackLabel } from "../model/predictionPresentation";
import { MlModelStatus, type MlModelVersion } from "../../../analytics/mlModelContract";
import {
  type MlDeploymentPolicy,
  resolveDeploymentPolicy,
  saveDeploymentPolicy,
} from "../../../analytics/mlDeploymentPoliciesApi";
import { MlLifecycleStatusFilter } from "../../../analytics/mlLifecycleContract";
import { Trans, useTranslation } from "react-i18next";
import { FormEvent, useEffect, useRef, useState, useEffectEvent } from "react";
import { safeMlError } from "../../../analytics/mlSettingsApi";
import { Device, DeviceType } from "../../../devices/devicesApi";
import { useActionConfirmation } from "../../../components/useActionConfirmation";
import { CommandFeedback } from "../../../components/CommandFeedback";
import { markWorkflowDraftSaved } from "../../../components/workflowDraftContext";
import { modelOriginLabel } from "../model/mlConsolePresentation";
import { StatusFilterSelect } from "./MlLifecycleFilter";

export function MlPoliciesTab(props: {
  selectedModelId?: string;
  selectedDeviceId?: string | null;
  onModelSelected?: (modelId: string) => void;
  onPolicySelected?: (policyId: string) => void;
  devices: Device[];
  deviceTypes: DeviceType[];
  models: MlModelVersion[];
  policies: MlDeploymentPolicy[];
  policiesAvailable?: boolean;
  statusFilter: MlLifecycleStatusFilter;
  onChanged: () => Promise<void>;
  onConfirmed?: () => void;
  onFilterChange: (value: MlLifecycleStatusFilter) => Promise<void>;
  isLifecyclePending?: (id: string, action: string) => boolean;
  onLifecycle: (policy: MlDeploymentPolicy, action: "disable" | "delete") => Promise<void>;
  setError: (value: string | null) => void;
}) {
  const { t } = useTranslation();
  const deployableModels = props.models.filter(
    (model) =>
      (model.status === MlModelStatus.APPROVED || model.status === MlModelStatus.ACTIVE) &&
      !model.demoModel,
  );
  const [scope, setScope] = useState<MlDeploymentScope>(MlDeploymentScope.ACCOUNT);
  const [mode, setMode] = useState<MlDeploymentMode>(MlDeploymentMode.SHADOW);
  const [modelVersionId, setModelVersionId] = useState("");
  const [deviceId, setDeviceId] = useState("");
  const [deviceType, setDeviceType] = useState("");
  const [canaryPercent, setCanaryPercent] = useState(10);
  const [fallbackEnabled, setFallbackEnabled] = useState(true);
  const [resolved, setResolved] = useState<MlResolvedPolicy | null>(null);
  const confirmation = useActionConfirmation();
  const submittedPolicy = useRef<{
    scope: string;
    deviceId: string;
    deviceType: string;
    modelVersionId: string;
    mode: string;
  } | null>(null);
  const commands = useEntityCommands();
  const saving = commands.isBlocked("policy:save");
  const validPolicy =
    (mode === MlDeploymentMode.DISABLED ||
      deployableModels.some((model) => model.id === modelVersionId)) &&
    (scope !== MlDeploymentScope.DEVICE || Boolean(deviceId)) &&
    (scope !== MlDeploymentScope.DEVICE_TYPE || Boolean(deviceType)) &&
    (mode !== MlDeploymentMode.CANARY ||
      (Number.isFinite(canaryPercent) && canaryPercent >= 0 && canaryPercent <= 100));

  const reportModel = useEffectEvent((id: string) => props.onModelSelected?.(id));
  useEffect(() => {
    if (props.selectedModelId && props.selectedModelId !== modelVersionId) {
      setModelVersionId(props.selectedModelId);
      return;
    }
    if (!modelVersionId && deployableModels[0]) {
      setModelVersionId(deployableModels[0].id);
      reportModel(deployableModels[0].id);
    }
  }, [deployableModels, modelVersionId, props.selectedModelId]);
  useEffect(() => {
    if (props.selectedDeviceId !== undefined) {
      setDeviceId(props.selectedDeviceId ?? "");
      setScope(props.selectedDeviceId ? MlDeploymentScope.DEVICE : MlDeploymentScope.ACCOUNT);
    }
  }, [props.selectedDeviceId]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!validPolicy || saving) return;
    submittedPolicy.current = {
      scope,
      deviceId: scope === MlDeploymentScope.DEVICE ? deviceId : "",
      deviceType: scope === MlDeploymentScope.DEVICE_TYPE ? deviceType : "",
      modelVersionId: mode === MlDeploymentMode.DISABLED ? "" : modelVersionId,
      mode,
    };
    let reason = "";
    await commands.run("policy:save", {
      label: t("features.applyDeploymentPolicy"),
      nonIdempotent: true,
      review: async () => {
        const answer = await confirmation.confirm({
          title: t("features.applyDeploymentPolicy"),
          object: `${scope === MlDeploymentScope.DEVICE ? (props.devices.find((device) => device.id === deviceId)?.name ?? deviceId) : scope === MlDeploymentScope.DEVICE_TYPE ? deviceType : t("features.accountDefaults")} · ${mode}`,
          impact: t("features.valueModelValueBaselineFallbackValueMoreSpecificDevice", {
            value0:
              mode === MlDeploymentMode.SHADOW
                ? t("features.evaluatesTheModelSeparatelyFromThePrimaryServingPath")
                : mode === MlDeploymentMode.CANARY
                  ? t("features.usesTheModelForValueOfTheConfiguredCanary", {
                      value0: canaryPercent,
                    })
                  : mode === MlDeploymentMode.ACTIVE
                    ? t("features.usesThisApprovedModelForEligiblePredictions")
                    : t("features.disablesTheSelectedDeploymentScope"),
            value1:
              mode === MlDeploymentMode.DISABLED
                ? t("features.none2")
                : (deployableModels.find((model) => model.id === modelVersionId)?.modelKey ??
                  modelVersionId),
            value2: fallbackEnabled ? t("features.enabled") : t("features.disabled2"),
          }),
          reasonRequired: true,
        });
        reason = answer ?? "";
        return answer !== null;
      },
      mutate: () =>
        saveDeploymentPolicy({
          scope,
          deviceId: scope === MlDeploymentScope.DEVICE ? deviceId || null : null,
          deviceType: scope === MlDeploymentScope.DEVICE_TYPE ? deviceType || null : null,
          modelVersionId: mode === MlDeploymentMode.DISABLED ? null : modelVersionId || null,
          mode,
          canaryPercent: mode === MlDeploymentMode.CANARY ? canaryPercent : null,
          fallbackEnabled,
          reason,
        }),
      onCommitted: (savedPolicy) => {
        props.onConfirmed?.();
        props.onPolicySelected?.(savedPolicy.id);
        markWorkflowDraftSaved("ml-policy");
      },
      refresh: props.onChanged,
    });
  }

  async function resolve() {
    try {
      const policy = await resolveDeploymentPolicy(deviceId, deviceType);
      setResolved(policy);
    } catch (error) {
      props.setError(safeMlError(error));
    }
  }

  return (
    <div className="ml-workflow-grid">
      {confirmation.dialog}
      <CommandFeedback outcomes={commands.outcomes} onRetryRead={commands.retryRead} />
      {commands.outcomes["policy:save"]?.phase === CommandPhase.UNKNOWN_RESULT ? (
        <div>
          <p>{t("features.reviewDeploymentPoliciesBeforeSubmittingAgain")}</p>
          {props.policies
            .filter(
              (policy) =>
                submittedPolicy.current &&
                policy.scope === submittedPolicy.current.scope &&
                policy.mode === submittedPolicy.current.mode &&
                (policy.deviceId ?? "") === submittedPolicy.current.deviceId &&
                (policy.deviceType ?? "") === submittedPolicy.current.deviceType &&
                (policy.modelVersionId ?? "") === submittedPolicy.current.modelVersionId,
            )
            .map((policy) => (
              <button
                type="button"
                key={policy.id}
                onClick={() => {
                  commands.reconcile("policy:save", policy);
                  props.onPolicySelected?.(policy.id);
                }}
              >
                <Trans
                  i18nKey="features.useMatchingPolicy2"
                  values={{ value0: policy.id, value1: codeLabel(policy.mode) }}
                />
              </button>
            ))}
        </div>
      ) : null}
      <form className="panel ml-workflow-form" data-draft-id="ml-policy" onSubmit={submit}>
        <h2>{t("features.deploymentPolicyEditor")}</h2>
        <div className="ml-control-grid">
          <label>
            {t("features.scope")}{" "}
            <select value={scope} onChange={(e) => setScope(e.target.value as MlDeploymentScope)}>
              <option value="ACCOUNT">{t("features.account")}</option>
              <option value="DEVICE_TYPE">{t("devices.deviceType")}</option>
              <option value="DEVICE">{t("devices.device")}</option>
            </select>
          </label>
          <label>
            {t("features.mode")}{" "}
            <select value={mode} onChange={(e) => setMode(e.target.value as MlDeploymentMode)}>
              <option value="SHADOW">{t("features.shadow")}</option>
              <option value="CANARY">{t("components.canary")}</option>
              <option value="ACTIVE">{t("features.active2")}</option>
              <option value="DISABLED">{t("features.disabled")}</option>
            </select>
          </label>
          <label>
            {t("devices.model")}{" "}
            <select
              value={modelVersionId}
              onChange={(e) => {
                setModelVersionId(e.target.value);
                props.onModelSelected?.(e.target.value);
              }}
            >
              <option value="">{t("features.noModel")}</option>
              {deployableModels.map((model) => (
                <option key={model.id} value={model.id}>
                  <Trans
                    i18nKey="features.v8"
                    values={{
                      value0: model.modelKey,
                      value1: model.version,
                      value2: modelOriginLabel(model),
                    }}
                  />
                </option>
              ))}
            </select>
          </label>
          {scope === MlDeploymentScope.DEVICE && (
            <label>
              {t("devices.device")}{" "}
              <select value={deviceId} onChange={(e) => setDeviceId(e.target.value)}>
                <option value="">{t("features.selectDevice")}</option>
                {props.devices.map((device) => (
                  <option key={device.id} value={device.id}>
                    {deviceLabel(device)}
                  </option>
                ))}
              </select>
            </label>
          )}
          {scope === MlDeploymentScope.DEVICE_TYPE && (
            <label>
              {t("devices.deviceType")}{" "}
              <select value={deviceType} onChange={(e) => setDeviceType(e.target.value)}>
                <option value="">{t("features.selectDeviceType")}</option>
                {props.deviceTypes.map((type) => (
                  <option key={type.code} value={type.code}>
                    {codeLabel(type.code, type.displayName)} / {type.code}
                  </option>
                ))}
              </select>
            </label>
          )}
          {mode === MlDeploymentMode.CANARY && (
            <label>
              {t("features.canaryPercent")}{" "}
              <input
                max="100"
                min="0"
                onChange={(e) => setCanaryPercent(Number(e.target.value))}
                type="number"
                value={canaryPercent}
              />
            </label>
          )}
        </div>
        <label className="checkbox-label">
          <input
            checked={fallbackEnabled}
            onChange={(e) => setFallbackEnabled(e.target.checked)}
            type="checkbox"
          />{" "}
          {t("features.baselineFallbackEnabled")}
        </label>
        <p className="status-note">
          {t("features.shadowRecordsComparisonEvidenceCanaryServesAPercentageActiveServes")}
        </p>
        <div className="action-row action-row-start">
          <button className="primary-button" disabled={!validPolicy || saving}>
            {t("features.savePolicy")}
          </button>
          <button className="ghost-button" onClick={() => void resolve()} type="button">
            {t("features.resolvePolicy")}
          </button>
        </div>
        {resolved && (
          <div className="success-message">
            {codeLabel(resolved.policySource ?? BASELINE_POLICY_SOURCE)} /{" "}
            {codeLabel(resolved.mode)} / {predictionFallbackLabel(resolved.fallbackReason)}
          </div>
        )}
      </form>
      <section className="panel">
        <div className="section-header">
          <div>
            <h2>{t("features.currentPolicies")}</h2>
          </div>
          <StatusFilterSelect
            label={t("features.policyStatusFilter")}
            value={props.statusFilter}
            onChange={props.onFilterChange}
          />
        </div>
        {props.policiesAvailable === false ? (
          <p>{t("features.policyRecordsUnavailableOrLoading")}</p>
        ) : props.policies.length === 0 ? (
          <div className="empty-state">{t("features.noDeploymentPoliciesYet")}</div>
        ) : (
          props.policies.map((policy) => (
            <div className="ml-readout" key={policy.id}>
              <strong>
                {codeLabel(policy.scope)} / {codeLabel(policy.mode)}
              </strong>
              <span>
                <Trans
                  i18nKey="features.fallback3"
                  values={{
                    value0: policy.modelVersionId ?? t("features.baselineFallback"),
                    value1: policy.fallbackEnabled ? t("features.on") : t("features.off"),
                  }}
                />
              </span>
              <div className="action-row action-row-start">
                {policy.mode !== MlDeploymentMode.DISABLED && (
                  <button
                    aria-label={t("features.disablePolicyValueValue", {
                      value0: codeLabel(policy.scope),
                      value1: policy.id,
                    })}
                    className="ghost-button"
                    disabled={props.isLifecyclePending?.(policy.id, "disable")}
                    onClick={() => void props.onLifecycle(policy, "disable")}
                    type="button"
                  >
                    {t("devices.disable")}
                  </button>
                )}
                {policy.mode === MlDeploymentMode.DISABLED && (
                  <button
                    aria-label={t("features.deletePolicyValueValue", {
                      value0: codeLabel(policy.scope),
                      value1: policy.id,
                    })}
                    className="ghost-button"
                    disabled={props.isLifecyclePending?.(policy.id, "delete")}
                    onClick={() => void props.onLifecycle(policy, "delete")}
                    type="button"
                  >
                    {t("devices.delete")}
                  </button>
                )}
              </div>
            </div>
          ))
        )}
      </section>
    </div>
  );
}

function deviceLabel(device: Device) {
  return `${device.name} / ${codeLabel(device.type)} / ${codeLabel(device.status)}`;
}
