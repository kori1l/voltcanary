import { t as translate } from "../../i18n";
import { useTranslation } from "react-i18next";
import { useEffect, useRef, useState, useCallback } from "react";
import {
  type AlertFilters,
  type AlertResponse,
  type AlertPageResponse,
  type AlertSummaryResponse,
  listAlertPage,
  getAlertSummary,
} from "../../alerts/alertsApi";
import { type AlertRule, listAlertRules, alertRulePageSize } from "../../alerts/alertRulesApi";
import {
  type NotificationChannelResponse,
  listNotificationChannels,
} from "../../alerts/notificationsApi";
import { type Device, type Location, listDevices, listLocations } from "../../devices/devicesApi";
import { useSectionResource } from "../../components/useSectionResource";

export function useAlertConsoleData(filters: AlertFilters, page = 0) {
  const { t } = useTranslation();
  const scope = JSON.stringify(filters);
  const pageResource = useSectionResource<AlertPageResponse>(`${scope}:${page}`);
  const alerts = {
    ...pageResource,
    data: pageResource.data?.content ?? null,
    update: (mutate: (data: AlertResponse[]) => AlertResponse[]) =>
      pageResource.update((current) => ({ ...current, content: mutate(current.content) })),
  };
  const summary = useSectionResource<AlertSummaryResponse>(scope);
  const summaryScope = useRef<string | null>(null);
  const request = useRef<AbortController | null>(null);
  const [rulePage, setRulePage] = useState(0);
  const rules = useSectionResource<AlertRule[]>(String(rulePage));
  const channels = useSectionResource<NotificationChannelResponse[]>();
  const devices = useSectionResource<Device[]>();
  const locations = useSectionResource<Location[]>();
  useEffect(() => {
    void Promise.allSettled([
      channels.load(listNotificationChannels, (data) => !data.length),
      devices.load(listDevices, (data) => !data.length),
      locations.load(listLocations, (data) => !data.length),
    ]);
    return () => {
      request.current?.abort();
      summaryScope.current = null;
    };
  }, [channels.load, devices.load, locations.load]);
  const { load: loadRules } = rules;
  const reloadRules = useCallback(
    () =>
      loadRules(
        () => listAlertRules({}, rulePage),
        (data) => {
          if (!Array.isArray(data))
            throw new Error(translate("features.ruleRecordsUnavailableInvalidResponse"));
          return !data.length;
        },
      ),
    [loadRules, rulePage],
  );
  useEffect(() => {
    void reloadRules();
  }, [reloadRules]);
  async function load(refreshSummary = true) {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    const jobs: Array<Promise<unknown>> = [
      pageResource.load(
        async () => {
          const result = await listAlertPage(filters, page, 100, controller.signal);
          if (
            !Array.isArray(result.content) ||
            typeof result.hasNext !== "boolean" ||
            !Number.isFinite(result.totalElements)
          )
            throw new Error(t("features.incidentPageUnavailableInvalidResponse"));
          return result;
        },
        (data) => !data.content.length,
      ),
    ];
    if (refreshSummary || summaryScope.current !== scope) {
      jobs.push(
        summary
          .load(() => getAlertSummary(filters))
          .then((result) => {
            if (result !== null) summaryScope.current = scope;
            return result;
          }),
      );
    }
    const results = await Promise.allSettled(jobs);
    return results.every((result) => result.status === "fulfilled" && result.value !== null);
  }
  return {
    alerts,
    pagination: pageResource.data,
    summary,
    rules,
    reloadRules,
    rulePaging: {
      page: rulePage,
      hasMore: (rules.data?.length ?? 0) === alertRulePageSize,
      size: alertRulePageSize,
      selectPage: (page: number) => setRulePage(Math.max(0, page)),
    },
    channels,
    devices,
    locations,
    load,
  };
}
