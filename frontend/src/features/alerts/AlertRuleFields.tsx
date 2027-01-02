import { codeLabel } from "../../shared/codeLabel";
import { Trans, useTranslation } from "react-i18next";
import {
  AlertRuleConditionType,
  AlertRuleScopeType,
  AlertRuleType,
  AlertSeverity,
  alertRuleConditionSchema,
  alertRuleScopeSchema,
  alertRuleTypeSchema,
  alertSeveritySchema,
} from "../../alerts/alertRuleContract";
import type { AlertRuleRequest } from "../../alerts/alertRulesApi";
import { EntitySelector } from "../../components/EntitySelector";
import type { Device, Location } from "../../devices/devicesApi";
import { DEFAULT_METRIC_DEFINITIONS } from "../telemetry/model/telemetry.constants";
import { getMetricDefinition } from "../telemetry/model/telemetry.utils";
import { ruleRequirements } from "./alertRuleDraftRules";

const conditions = Object.values(AlertRuleConditionType);
const ruleTypes = Object.values(AlertRuleType);

/** Name, condition, severity and scope of an alert rule. */
export function AlertRuleFields({
  draft,
  devices,
  locations,
  onChange,
}: {
  draft: AlertRuleRequest;
  devices: Device[];
  locations: Location[];
  onChange: (values: Partial<AlertRuleRequest>) => void;
}) {
  const { t } = useTranslation();
  const { thresholdRequired, multiplierRequired, pointsRequired } = ruleRequirements(draft);
  return (
    <>
      <div className="form-grid-two">
        <label>
          {t("features.ruleName")}{" "}
          <input
            required
            value={draft.name}
            onChange={(event) => onChange({ name: event.target.value })}
          />
        </label>
        <label>
          {t("features.ruleType")}{" "}
          <select
            value={draft.ruleType}
            onChange={(event) =>
              onChange({ ruleType: alertRuleTypeSchema.parse(event.target.value) })
            }
          >
            {ruleTypes.map((value) => (
              <option key={value} value={value}>
                {t(`alerts.ruleType.${value}`)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("devices.metric")}{" "}
          <select
            value={draft.metric}
            onChange={(event) => onChange({ metric: event.target.value })}
          >
            {!DEFAULT_METRIC_DEFINITIONS.some((metric) => metric.key === draft.metric) ? (
              <option value={draft.metric}>
                <Trans i18nKey="features.savedCustomMetric2" values={{ value0: draft.metric }} />
              </option>
            ) : null}
            {DEFAULT_METRIC_DEFINITIONS.map((metric) => (
              <option key={metric.key} value={metric.key}>
                {metric.name} {metric.unit ? `(${metric.unit})` : ""}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.condition")}{" "}
          <select
            value={draft.conditionType}
            onChange={(event) =>
              onChange({ conditionType: alertRuleConditionSchema.parse(event.target.value) })
            }
          >
            {conditions.map((value) => (
              <option key={value} value={value}>
                {t(`alerts.ruleCondition.${value}`)}
              </option>
            ))}
          </select>
        </label>
        {thresholdRequired ? (
          <label>
            {t("features.threshold")}
            {getMetricDefinition(draft.metric).unit || t("alerts.metricUnits")})
            <input
              required
              type="number"
              step="any"
              value={draft.threshold ?? ""}
              onChange={(event) =>
                onChange({ threshold: event.target.value ? Number(event.target.value) : null })
              }
            />
          </label>
        ) : null}
        {multiplierRequired ? (
          <label>
            {t("features.baselineMultiplier")}{" "}
            <input
              required
              type="number"
              step="0.1"
              min="0.1"
              value={draft.baselineMultiplier ?? ""}
              onChange={(event) => onChange({ baselineMultiplier: Number(event.target.value) })}
            />
          </label>
        ) : null}
        {pointsRequired ? (
          <label>
            {t("features.minimumPoints")}{" "}
            <input
              required
              type="number"
              min="1"
              step="1"
              value={draft.minPoints ?? ""}
              onChange={(event) => onChange({ minPoints: Number(event.target.value) })}
            />
          </label>
        ) : null}
        {draft.conditionType === AlertRuleConditionType.MISSING_TELEMETRY ? (
          <p>{t("features.missingTelemetryIsEvaluatedUsingTheServerOfflineCriteriaNo")}</p>
        ) : null}
        <label>
          {t("devices.severity")}{" "}
          <select
            value={draft.severity}
            onChange={(event) =>
              onChange({ severity: alertSeveritySchema.parse(event.target.value) })
            }
          >
            {Object.values(AlertSeverity).map((value) => (
              <option key={value} value={value}>
                {t(`alerts.severity.${value}`)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("features.scope")}{" "}
          <select
            value={draft.scopeType}
            onChange={(event) =>
              onChange({
                scopeType: alertRuleScopeSchema.parse(event.target.value),
                scopeId: null,
                deviceType: null,
              })
            }
          >
            {Object.values(AlertRuleScopeType).map((value) => (
              <option key={value} value={value}>
                {t(`alerts.ruleScope.${value}`)}
              </option>
            ))}
          </select>
        </label>
      </div>
      {draft.scopeType === AlertRuleScopeType.DEVICE ||
      draft.scopeType === AlertRuleScopeType.LOCATION ? (
        <EntitySelector
          label={
            draft.scopeType === AlertRuleScopeType.DEVICE
              ? t("features.ruleDevice")
              : t("features.ruleLocation")
          }
          value={draft.scopeId || ""}
          onChange={(scopeId) => onChange({ scopeId })}
          options={
            draft.scopeType === AlertRuleScopeType.DEVICE
              ? devices.map((device) => ({ id: device.id, name: device.name }))
              : locations.map((location) => ({ id: location.id, name: location.name }))
          }
        />
      ) : null}
      {draft.scopeType === AlertRuleScopeType.DEVICE_TYPE ? (
        <label>
          {t("devices.deviceType")}{" "}
          <input
            required
            list="rule-device-types"
            value={draft.deviceType ?? ""}
            onChange={(event) => onChange({ deviceType: event.target.value })}
          />
          <datalist id="rule-device-types">
            {Array.from(new Set(devices.map((device) => device.type))).map((type) => (
              <option key={type} value={type}>
                {codeLabel(type)}
              </option>
            ))}
          </datalist>
        </label>
      ) : null}
    </>
  );
}
