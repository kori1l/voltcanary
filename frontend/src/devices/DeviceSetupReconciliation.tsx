import { codeLabel } from "../shared/codeLabel";
import { useTriggeredEffect } from "../components/useTriggeredEffect";
import { Trans, useTranslation } from "react-i18next";
import { useState, useEffectEvent } from "react";
import { Link } from "react-router-dom";
import { useSectionResource } from "../components/useSectionResource";
import { SectionFeedback } from "../components/SectionFeedback";
import { EntitySelector } from "../components/EntitySelector";
import { getSimulationConfig, getSimulationRuns } from "../simulation/simulationApi";
import { listDataSources, type Device } from "./devicesApi";
import { DeviceChoiceAdder } from "./DeviceChoiceAdder";
import { loadLocationOptions } from "./fleetEntityOptions";
import type { DeviceSetupProgress } from "./createDeviceFlow";
export function DeviceSetupReconciliation({
  progress,
  externalId,
  onReviewed,
  onDevice,
  onLocation,
}: {
  progress: DeviceSetupProgress;
  externalId: string;
  onReviewed: () => void;
  onDevice: (device: Device) => void;
  onLocation: (id: string) => void;
}) {
  const { t } = useTranslation();
  const stage = progress.unknownStage;
  const [runSelection, setRunSelection] = useState({ deviceId: progress.device?.id, page: 0 });
  const runPage = runSelection.deviceId === progress.device?.id ? runSelection.page : 0;
  const resource = useSectionResource<Array<{ id: string; label: string; accept: () => void }>>(
    `${stage}:${progress.device?.id ?? "unknown"}:${runPage}`,
  );
  const [location, setLocation] = useState("");
  async function readRecords() {
    const deviceId = progress.device?.id;
    if (!deviceId || !["source", "credential", "configuration", "run"].includes(stage ?? ""))
      return;
    await resource.load(
      async () => {
        if (stage === "source")
          return (await listDataSources(deviceId))
            .filter((source) => source.deviceId === deviceId && source.externalId === externalId)
            .map((source) => ({
              id: source.id,
              label: `${source.externalId} · ${source.protocol}`,
              accept: () => {
                progress.dataSource = source;
              },
            }));
        if (stage === "configuration" || stage === "credential") {
          const config = await getSimulationConfig(deviceId);
          return config.deviceId === deviceId &&
            config.dataSourceId === progress.dataSource?.id &&
            config.hasSourceToken
            ? [
                {
                  id: config.id,
                  label: t("devices.savedSimulatorConfigurationValue", { value0: config.profile }),
                  accept: () => {
                    progress.simulationConfig = config;
                  },
                },
              ]
            : [];
        }
        return (await getSimulationRuns(deviceId, runPage)).content.flatMap((run) =>
          run.runId
            ? [
                {
                  id: run.runId,
                  label: t("devices.simulatorRunValue", { value0: codeLabel(run.status) }),
                  accept: () => {
                    progress.simulationRun = run;
                  },
                },
              ]
            : [],
        );
      },
      (records) => !records.length,
    );
  }
  const readScope = useEffectEvent(readRecords);
  useTriggeredEffect([stage, progress.device?.id, runPage], [], () => void readScope());
  function confirm(action: () => void) {
    action();
    progress.unknownStage = undefined;
    onReviewed();
  }
  return (
    <section className="status-note">
      <h3>{t("devices.reconcileSetupResult")}</h3>
      <p>
        <Trans
          i18nKey="devices.theResponseWasNotConfirmedMatchingNamesDoNot"
          values={{ value0: stage }}
        />
      </p>
      {stage === "device" ? (
        <DeviceChoiceAdder
          label={t("devices.reconcileRegisteredDevice")}
          onAdd={(device) =>
            confirm(() => {
              progress.device = device;
              onDevice(device);
            })
          }
        />
      ) : null}
      {stage === "location" ? (
        <EntitySelector
          label={t("devices.reconcileLocation")}
          options={[]}
          value={location}
          loadOptions={loadLocationOptions}
          onChange={(id) => {
            setLocation(id);
            if (id) confirm(() => onLocation(id));
          }}
        />
      ) : null}
      <SectionFeedback
        resource={resource}
        label={t("devices.setupReconciliationRecords")}
        onRetry={() => void readRecords()}
        emptyMessage={t("devices.noMatchingRecordConfirmedRefreshRecordsOrFinishConfiguration")}
      />
      {(resource.data ?? []).map((record) => (
        <div key={record.id}>
          <span>
            {record.label} · {record.id}
          </span>
          <button type="button" className="ghost-button" onClick={() => confirm(record.accept)}>
            {t("devices.useReviewedRecord")}
          </button>
        </div>
      ))}
      {stage === "run" ? (
        <div className="button-row" aria-label={t("devices.reconciliationRunPages")}>
          <button
            type="button"
            disabled={resource.refreshing || runPage === 0}
            onClick={() => setRunSelection({ deviceId: progress.device?.id, page: runPage - 1 })}
          >
            {t("devices.previousRuns")}
          </button>
          <span>
            <Trans i18nKey="devices.page" values={{ value0: runPage + 1 }} />
          </span>
          <button
            type="button"
            disabled={resource.refreshing || (resource.data?.length ?? 0) < 25}
            onClick={() => setRunSelection({ deviceId: progress.device?.id, page: runPage + 1 })}
          >
            {t("devices.nextRuns")}
          </button>
        </div>
      ) : null}
      {progress.device ? (
        <Link to={`/devices/${progress.device.id}?tab=configuration`}>
          {t("devices.reviewExistingDeviceAndCredentialConfiguration")}
        </Link>
      ) : null}
    </section>
  );
}
