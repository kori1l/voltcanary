import { t } from "../../../i18n";
import { useTranslation } from "react-i18next";
import type { ReactNode } from "react";
import { Tabs, type TabItem } from "../../../components/Tabs";
export type MlSection =
  "settings" | "datasets" | "import" | "labels" | "training" | "models" | "policies" | "monitoring";
const items: TabItem<MlSection>[] = [
  {
    value: "settings",
    get label() {
      return t("features.predictionPolicy");
    },
  },
  {
    value: "datasets",
    get label() {
      return t("features.datasets");
    },
  },
  {
    value: "import",
    get label() {
      return t("features.import");
    },
  },
  {
    value: "labels",
    get label() {
      return t("features.labels");
    },
  },
  {
    value: "training",
    get label() {
      return t("features.training");
    },
  },
  {
    value: "models",
    get label() {
      return t("features.models");
    },
  },
  {
    value: "policies",
    get label() {
      return t("features.policies");
    },
  },
  {
    value: "monitoring",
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
