import { AlertSeverity } from "../../alerts/alertRuleContract";
import {
  NotificationChannelType,
  type NotificationPreferenceRequest,
  type NotificationPreferenceResponse,
} from "../../alerts/notificationsApi";
import { draftScope } from "../../components/scopedDrafts";

/** Values of the preference form. A cleared quiet-hours time is an empty string. */
export interface NotificationPreferenceFields {
  enabled: boolean;
  severities: string[];
  channelTypes: string[];
  quietHoursStart: string;
  quietHoursEnd: string;
  timezone: string;
  criticalBypassQuietHours: boolean;
  configurableRuleAlertsEnabled: boolean;
}

export const DEFAULT_TIMEZONE = "UTC";
const DRAFT_ENTITY_ID = "notification-preferences";
const REVISION_BEFORE_FIRST_SAVE = "legacy";

/** Types that the server accepts in a preference but cannot deliver to yet. */
const undeliverableChannelTypes = ["SLACK", "SMS", "PUSH"];
export const deliverableChannelTypes: readonly string[] = Object.values(NotificationChannelType);
export const channelTypeOptions: readonly string[] = [
  ...deliverableChannelTypes,
  ...undeliverableChannelTypes,
];
export const severityOptions: readonly string[] = [
  AlertSeverity.WARNING,
  AlertSeverity.HIGH,
  AlertSeverity.CRITICAL,
];

export const initialPreferenceFields: NotificationPreferenceFields = {
  enabled: true,
  severities: [],
  channelTypes: [],
  quietHoursStart: "",
  quietHoursEnd: "",
  timezone: DEFAULT_TIMEZONE,
  criticalBypassQuietHours: true,
  configurableRuleAlertsEnabled: false,
};

export function preferenceDraftScope(preference: NotificationPreferenceResponse) {
  return draftScope(
    preference.accountId,
    preference.id ?? DRAFT_ENTITY_ID,
    preference.updatedAt ?? REVISION_BEFORE_FIRST_SAVE,
  );
}

export function preferenceFields(
  preference: NotificationPreferenceResponse,
): NotificationPreferenceFields {
  return {
    enabled: preference.enabled,
    severities: preference.severities ?? [],
    channelTypes: preference.channelTypes ?? [],
    quietHoursStart: preference.quietHoursStart ?? "",
    quietHoursEnd: preference.quietHoursEnd ?? "",
    timezone: preference.timezone || DEFAULT_TIMEZONE,
    criticalBypassQuietHours: preference.criticalBypassQuietHours,
    configurableRuleAlertsEnabled: preference.configurableRuleAlertsEnabled ?? false,
  };
}

/** The rule-alert flag is sent only when it changes, because older preferences do not have it. */
export function preferenceRequest(
  fields: NotificationPreferenceFields,
  saved: NotificationPreferenceResponse,
): NotificationPreferenceRequest {
  const { configurableRuleAlertsEnabled, ...common } = fields;
  return {
    ...common,
    quietHoursStart: fields.quietHoursStart || null,
    quietHoursEnd: fields.quietHoursEnd || null,
    timezone: fields.timezone.trim() || DEFAULT_TIMEZONE,
    ...(configurableRuleAlertsEnabled !== (saved.configurableRuleAlertsEnabled ?? false)
      ? { configurableRuleAlertsEnabled }
      : {}),
  };
}

export function isKnownTimezone(timezone: string) {
  try {
    new Intl.DateTimeFormat(undefined, { timeZone: timezone });
    return true;
  } catch {
    return false;
  }
}

/** Reads a draft from browser storage. Null means that it is damaged and must not be used. */
export function parsePreferenceDraft(
  value: Record<string, unknown>,
  saved: NotificationPreferenceResponse,
): NotificationPreferenceFields | null {
  if (
    typeof value.enabled !== "boolean" ||
    typeof value.criticalBypassQuietHours !== "boolean" ||
    !isSubset(value.severities, severityOptions) ||
    !isSubset(value.channelTypes, channelTypeOptions) ||
    typeof value.timezone !== "string" ||
    !isKnownTimezone(value.timezone)
  )
    return null;
  return {
    enabled: value.enabled,
    criticalBypassQuietHours: value.criticalBypassQuietHours,
    severities: value.severities,
    channelTypes: value.channelTypes,
    timezone: value.timezone,
    quietHoursStart: typeof value.quietHoursStart === "string" ? value.quietHoursStart : "",
    quietHoursEnd: typeof value.quietHoursEnd === "string" ? value.quietHoursEnd : "",
    configurableRuleAlertsEnabled:
      typeof value.configurableRuleAlertsEnabled === "boolean"
        ? value.configurableRuleAlertsEnabled
        : (saved.configurableRuleAlertsEnabled ?? false),
  };
}

function isSubset(value: unknown, options: readonly string[]): value is string[] {
  return (
    Array.isArray(value) &&
    value.every((item) => typeof item === "string" && options.includes(item))
  );
}
