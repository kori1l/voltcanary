import { languageReady } from "../i18n";
import { Trans, useTranslation } from "react-i18next";
import { useState } from "react";
import { createRoot } from "react-dom/client";
import { BrandLogo } from "../components/BrandLogo";
import { PageHeader } from "../components/PageHeader";
import { Field } from "../components/Field";
import { Dialog } from "../components/Dialog";
import { TimezoneNote } from "../components/TimeDisplay";
import "../app/styles.css";
import "../app/console.css";

const screens = ["Devices", "Telemetry", "Alerts", "Maintenance", "ML Training"];
const states = ["Normal", "Loading", "Empty", "Error", "Stale"];

function ConsoleReference() {
  const { t } = useTranslation();
  const [screen, setScreen] = useState(screens[0]);
  const [state, setState] = useState(states[0]);
  const [dialog, setDialog] = useState(false);
  const [draft, setDraft] = useState("");
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <BrandLogo />
        <nav className="nav nav-open" aria-label={t("design.referenceScreens")}>
          {screens.map((name) => (
            <button
              key={name}
              className={`nav-link${screen === name ? " active" : ""}`}
              onClick={() => setScreen(name)}
            >
              {name}
            </button>
          ))}
        </nav>
        <small>{t("design.designFixturesNoApiRequests")}</small>
      </aside>
      <main className="main-content">
        <PageHeader
          title={screen}
          context={t("design.designReferenceOctober2026")}
          description={t("design.operationalContextReadableObjectsOnePrimaryActionPerTask")}
          actions={
            <button className="primary-button" onClick={() => setDialog(true)}>
              {screen === "Devices"
                ? t("devices.addDevice")
                : screen === "Maintenance"
                  ? t("design.scheduleOperation")
                  : screen === "ML Training"
                    ? t("features.createTrainingRun")
                    : t("design.reviewSelection")}
            </button>
          }
        />
        <div className="tab-row" aria-label={t("design.stateVariants")}>
          {states.map((name) => (
            <button
              key={name}
              className="tab-button"
              aria-pressed={state === name}
              onClick={() => setState(name)}
            >
              {name}
            </button>
          ))}
        </div>
        {state === "Loading" ? (
          <section className="panel" role="status">
            {t("app.loading")} {screen.toLowerCase()}…
          </section>
        ) : state === "Error" ? (
          <section className="panel">
            <div className="error-message" role="alert">
              {t("design.couldNotLoadThisSectionLastSuccessfulValuesRemainAvailable")}
            </div>
            <button className="ghost-button" onClick={() => setState("Normal")}>
              {t("components.retry")}
            </button>
          </section>
        ) : state === "Empty" ? (
          <section className="panel empty-state">
            <strong>
              <Trans i18nKey="design.noYet" values={{ value0: screen }} />
            </strong>
            <span>{t("design.chooseAScopeOrCreateTheFirstItem")}</span>
          </section>
        ) : (
          <>
            {state === "Stale" ? (
              <div className="warning-message" role="status">
                {t("design.showingDataFrom10MinutesAgoRefreshToVerifyCurrent")}
              </div>
            ) : null}
            <section className="content-grid">
              <section className="panel">
                <h2>
                  {screen === "Devices"
                    ? t("design.fleet")
                    : screen === "Telemetry"
                      ? t("design.signals")
                      : screen === "Alerts"
                        ? t("design.needsAttention")
                        : screen === "Maintenance"
                          ? t("design.upcomingOperations")
                          : t("design.trainingInputs")}
                </h2>
                {screen === "ML Training" ? (
                  <form className="form-stack">
                    <div className="ml-control-grid">
                      <Field label={t("design.snapshot")}>
                        {(props) => (
                          <select {...props}>
                            <option value="kitchen-power">
                              {t("design.kitchenPower7DaysReady")}
                            </option>
                          </select>
                        )}
                      </Field>
                      <Field label={t("design.modelFamily")}>
                        {(props) => (
                          <select {...props}>
                            <option value="failure-prediction">
                              {t("design.failurePrediction")}
                            </option>
                          </select>
                        )}
                      </Field>
                      <Field label={t("design.horizonDays")}>
                        {(props) => <input {...props} type="number" defaultValue={7} />}
                      </Field>
                    </div>
                    <label className="checkbox-label">
                      <input type="checkbox" defaultChecked /> {t("design.enforceQualityGates")}
                    </label>
                  </form>
                ) : (
                  <div className="form-stack">
                    {[
                      t("devices.kitchenFridge"),
                      t("design.workshopPump"),
                      t("design.officeServerWithALongDescriptiveName"),
                    ].map((name) => (
                      <article className="panel" key={name}>
                        <strong>{name}</strong>
                        <p>
                          {screen === "Telemetry"
                            ? t("design.power124W360Samples")
                            : screen === "Alerts"
                              ? t("design.highPowerOpenNeedsReview")
                              : screen === "Maintenance"
                                ? t("design.inspectionScheduled10001100")
                                : t("design.activeLatestSignal2MinutesAgo")}
                        </p>
                        <button className="ghost-button">{t("design.viewDetails")}</button>
                      </article>
                    ))}
                  </div>
                )}
              </section>
              <section className="panel">
                <h2>{t("design.selectedContext")}</h2>
                <p>{t("design.kitchenFridgeBuildingAGroundFloor")}</p>
                <dl className="detail-list">
                  <div>
                    <dt>{t("design.dataQuality")}</dt>
                    <dd>{t("design.available360Samples")}</dd>
                  </div>
                  <div>
                    <dt>{t("design.lastRefreshed")}</dt>
                    <dd>{t("design.6October20261002")}</dd>
                  </div>
                </dl>
                <TimezoneNote />
                <details className="technical-details">
                  <summary>{t("design.technicalIdentifiers")}</summary>
                  <code>{t("design.fixtureKitchenFridge")}</code>
                </details>
              </section>
            </section>
          </>
        )}
        {dialog ? (
          <Dialog
            title={t("design.reviewValue", { value0: screen.toLowerCase() })}
            dirty={!!draft}
            onClose={() => setDialog(false)}
            footer={
              <button className="primary-button" onClick={() => setDialog(false)}>
                {t("design.saveFixture")}
              </button>
            }
          >
            <Field label={t("design.name")} required>
              {(props) => (
                <input
                  {...props}
                  value={draft}
                  onChange={(event) => setDraft(event.target.value)}
                />
              )}
            </Field>
            <p>{t("design.changesInThisReferenceStayInMemory")}</p>
          </Dialog>
        ) : null}
      </main>
    </div>
  );
}

void languageReady.then(() => {
  createRoot(document.getElementById("root")!).render(<ConsoleReference />);
});
