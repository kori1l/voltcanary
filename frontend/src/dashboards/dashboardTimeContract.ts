export const DashboardTimeMode = {
  INHERITED: "INHERITED",
  RELATIVE: "RELATIVE",
  CALENDAR: "CALENDAR",
  FIXED: "FIXED",
} as const;
export type DashboardTimeMode = (typeof DashboardTimeMode)[keyof typeof DashboardTimeMode];

export const DashboardTimePreset = {
  LAST_1_HOUR: "LAST_1_HOUR",
  LAST_6_HOURS: "LAST_6_HOURS",
  LAST_24_HOURS: "LAST_24_HOURS",
  LAST_7_DAYS: "LAST_7_DAYS",
  LAST_30_DAYS: "LAST_30_DAYS",
  TODAY: "TODAY",
  WEEK_TO_DATE: "WEEK_TO_DATE",
  MONTH_TO_DATE: "MONTH_TO_DATE",
  NEXT_7_DAYS: "NEXT_7_DAYS",
  NEXT_30_DAYS: "NEXT_30_DAYS",
} as const;
export type DashboardTimePreset = (typeof DashboardTimePreset)[keyof typeof DashboardTimePreset];

export const pastTimePresets: readonly DashboardTimePreset[] = [
  DashboardTimePreset.LAST_1_HOUR,
  DashboardTimePreset.LAST_6_HOURS,
  DashboardTimePreset.LAST_24_HOURS,
  DashboardTimePreset.LAST_7_DAYS,
  DashboardTimePreset.LAST_30_DAYS,
];
export const upcomingTimePresets: readonly DashboardTimePreset[] = [
  DashboardTimePreset.NEXT_7_DAYS,
  DashboardTimePreset.NEXT_30_DAYS,
];
export const calendarTimePresets: readonly DashboardTimePreset[] = [
  DashboardTimePreset.TODAY,
  DashboardTimePreset.WEEK_TO_DATE,
  DashboardTimePreset.MONTH_TO_DATE,
];
