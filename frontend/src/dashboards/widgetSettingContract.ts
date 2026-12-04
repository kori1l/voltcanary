import { z } from "zod";

export const WidgetSettingType = {
  BOOLEAN: "BOOLEAN",
  AUTO_BOOLEAN: "AUTO_BOOLEAN",
  TEXT: "TEXT",
  SELECT: "SELECT",
  FIELD_SET: "FIELD_SET",
} as const;
export type WidgetSettingType = (typeof WidgetSettingType)[keyof typeof WidgetSettingType];
export const widgetSettingTypeSchema = z.enum(WidgetSettingType);

export const WidgetSettingSection = {
  GENERAL: "GENERAL",
  APPEARANCE: "APPEARANCE",
} as const;
export type WidgetSettingSection = (typeof WidgetSettingSection)[keyof typeof WidgetSettingSection];
export const widgetSettingSectionSchema = z.enum(WidgetSettingSection);

export const WidgetAutoBooleanValue = { AUTO: "auto", TRUE: "true", FALSE: "false" } as const;
type WidgetAutoBooleanValue = (typeof WidgetAutoBooleanValue)[keyof typeof WidgetAutoBooleanValue];
const autoBooleanValues: Record<WidgetAutoBooleanValue, boolean | undefined> = {
  [WidgetAutoBooleanValue.AUTO]: undefined,
  [WidgetAutoBooleanValue.TRUE]: true,
  [WidgetAutoBooleanValue.FALSE]: false,
};
export const widgetAutoBooleanValueSchema = z
  .enum(WidgetAutoBooleanValue)
  .transform((value) => autoBooleanValues[value]);
