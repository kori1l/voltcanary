import { ResourceStatus, type SectionResource } from "../components/useSectionResource";
import { isOneOf } from "../shared/valueMembership";
import { useTranslation } from "react-i18next";
import { CircleAlert, CircleCheck, HelpCircle, LoaderCircle } from "lucide-react";

export function SimulatorStatusIcon({
  resource,
}: {
  resource: Pick<SectionResource<unknown>, "status" | "error" | "refreshing">;
}) {
  const { t } = useTranslation();
  const unavailable = isOneOf(resource.status, [
    ResourceStatus.ERROR,
    ResourceStatus.STALE,
    ResourceStatus.NO_ACCESS,
  ]);
  const loading = resource.status === ResourceStatus.LOADING || resource.refreshing;
  const available =
    isOneOf(resource.status, [ResourceStatus.READY, ResourceStatus.EMPTY]) && !unavailable;
  const label = unavailable
    ? resource.status === ResourceStatus.NO_ACCESS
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
