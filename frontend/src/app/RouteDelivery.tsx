import { t } from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import {
  Component,
  Suspense,
  lazy,
  useMemo,
  useState,
  type ComponentType,
  type ReactNode,
} from "react";

export type RouteLoader = () => Promise<{ default: ComponentType }>;
class DeliveryBoundary extends Component<
  { children: ReactNode; retry: () => void; label: string },
  { failed: boolean }
> {
  state = { failed: false };
  static getDerivedStateFromError() {
    return { failed: true };
  }
  render() {
    return this.state.failed ? (
      <section
        className="panel"
        aria-label={t("app.valueLoadingError", { value0: this.props.label })}
      >
        <p role="alert">
          <Trans
            i18nKey="app.unableToLoadYourRouteAndFiltersArePreserved"
            values={{ value0: this.props.label }}
          />
        </p>
        <button type="button" onClick={this.props.retry}>
          {t("app.retryPageLoading")}
        </button>
        <button className="ghost-button" type="button" onClick={() => window.location.reload()}>
          {t("app.reloadCurrentPage")}
        </button>
      </section>
    ) : (
      this.props.children
    );
  }
}
export function RouteDelivery({ load, label }: { load: RouteLoader; label: string }) {
  const [attempt, setAttempt] = useState(0);
  return (
    <DeliveryAttempt
      key={`${label}:${attempt}`}
      load={load}
      label={label}
      retry={() => setAttempt((value) => value + 1)}
    />
  );
}
/** Mounted anew for each attempt: a rejected import needs a new lazy instance to run again. */
function DeliveryAttempt({
  load,
  label,
  retry,
}: {
  load: RouteLoader;
  label: string;
  retry: () => void;
}) {
  useTranslation();
  const Page = useMemo(() => lazy(load), [load]);
  return (
    <DeliveryBoundary label={label} retry={retry}>
      <Suspense
        fallback={
          <section className="panel" aria-busy="true">
            <p role="status">
              <Trans i18nKey="app.loading2" values={{ value0: label }} />
            </p>
          </section>
        }
      >
        <Page />
      </Suspense>
    </DeliveryBoundary>
  );
}
