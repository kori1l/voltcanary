import { t } from "../i18n";
import { useTranslation } from "react-i18next";
import { useEffect, useRef, useState } from "react";
import { EntitySelector } from "../components/EntitySelector";
import { SectionFeedback } from "../components/SectionFeedback";
import { useSectionResource } from "../components/useSectionResource";
import { getDevice, type Device } from "./devicesApi";
import { loadDeviceOptions } from "./fleetEntityOptions";
export function DeviceChoiceAdder({
  onAdd,
  label = t("devices.addDeviceToSelection"),
}: {
  onAdd: (device: Device) => void;
  label?: string;
}) {
  const { t } = useTranslation();
  const [selected, setSelected] = useState("");
  const [attempt, setAttempt] = useState(0);
  const resource = useSectionResource<Device>(selected || "none");
  const callback = useRef(onAdd);
  callback.current = onAdd;
  useEffect(() => {
    if (!selected) return;
    const controller = new AbortController();
    void resource
      .load(async () => {
        const result = await getDevice(selected, controller.signal);
        if (result.id !== selected || typeof result.name !== "string")
          throw new Error(t("devices.selectedDeviceDetailsUnavailable"));
        return result;
      })
      .then((device) => {
        if (device && !controller.signal.aborted) {
          callback.current(device);
          setSelected("");
        }
      });
    return () => controller.abort();
  }, [selected, attempt, resource.load]);
  return (
    <div>
      <EntitySelector
        label={label}
        options={[]}
        value={selected}
        onChange={setSelected}
        loadOptions={loadDeviceOptions}
      />
      <SectionFeedback
        resource={resource}
        label={t("devices.selectedDeviceDetails")}
        onRetry={() => setAttempt((value) => value + 1)}
      />
    </div>
  );
}
