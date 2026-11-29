import { useTranslation } from "react-i18next";
import { CircleAlert, CircleCheck, HelpCircle, LoaderCircle } from "lucide-react";
import type { SectionResource } from "../components/useSectionResource";

export function SimulatorStatusIcon({
  resource,
}: {
  resource: Pick<SectionResource<unknown>, "status" | "error" | "refreshing">;
}) {
  const { t } = useTranslation();
  const unavailable = ["error", "stale", "no-access"].includes(resource.status);
  const loading = resource.status === "loading" || resource.refreshing;
  const available = ["ready", "empty"].includes(resource.status) && !unavailable;
  const label = unavailable
    ? resource.status === "no-access"
      ? t("simulation.simulatorAccessUnavailable")
      : t("simulation.simulatorUnavailable")
    : loading
      ? t("simulation.checkingSimulator")
      : available
        ? t("simulation.simulatorAvailable")
        : t("simulation.simulatorStatusNotChecked");
  const Icon = unavailable
    ? CircleAlert
    : loading
      ? LoaderCircle
      : available
        ? CircleCheck
        : HelpCircle;
  return (
    <span
      className={`simulator-availability ${unavailable ? "is-unavailable" : available ? "is-available" : "is-unknown"}`}
      role="img"
      aria-label={label}
      title={resource.error ? `${label}: ${resource.error}` : label}
    >
      <Icon size={16} aria-hidden="true" />
    </span>
  );
}
