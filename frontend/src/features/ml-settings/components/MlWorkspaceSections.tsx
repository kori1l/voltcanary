import { t } from "../../../i18n";
import { useTranslation } from "react-i18next";
import type { ReactNode } from "react";
import { Tabs, type TabItem } from "../../../components/Tabs";
export const MlSection = {
  SETTINGS: "settings",
  DATASETS: "datasets",
  IMPORT: "import",
  LABELS: "labels",
  TRAINING: "training",
  MODELS: "models",
  POLICIES: "policies",
  MONITORING: "monitoring",
} as const;
export type MlSection = (typeof MlSection)[keyof typeof MlSection];
const items: TabItem<MlSection>[] = [
  {
    value: MlSection.SETTINGS,
    get label() {
      return t("features.predictionPolicy");
    },
  },
  {
    value: MlSection.DATASETS,
    get label() {
      return t("features.datasets");
    },
  },
  {
    value: MlSection.IMPORT,
    get label() {
      return t("features.import");
    },
  },
  {
    value: MlSection.LABELS,
    get label() {
      return t("features.labels");
    },
  },
  {
    value: MlSection.TRAINING,
    get label() {
      return t("features.training");
    },
  },
  {
    value: MlSection.MODELS,
    get label() {
      return t("features.models");
    },
  },
  {
    value: MlSection.POLICIES,
    get label() {
      return t("features.policies");
    },
  },
  {
    value: MlSection.MONITORING,
    get label() {
      return t("features.monitoring");
    },
  },
];
const id = "ml-workspace-sections";
export function MlSectionPicker({
  value,
  onChange,
}: {
  value: MlSection;
  onChange: (value: MlSection) => void;
}) {
  const { t } = useTranslation();
  return (
    <label className="ml-section-picker">
      {t("features.mlSection")}{" "}
      <select
        value={value}
        aria-controls={`${id}-panel-${value}`}
        onChange={(event) => onChange(event.target.value as MlSection)}
      >
        {items.map((item) => (
          <option key={item.value} value={item.value}>
            {item.label}
          </option>
        ))}
      </select>
    </label>
  );
}
export function MlWorkspaceSections({
  value,
  onChange,
  children,
}: {
  value: MlSection;
  onChange: (value: MlSection) => void;
  children: ReactNode;
}) {
  const { t } = useTranslation();
  return (
    <Tabs
      id={id}
      label={t("features.mlWorkflowTabs")}
      items={items}
      value={value}
      onChange={onChange}
    >
      {children}
    </Tabs>
  );
}
