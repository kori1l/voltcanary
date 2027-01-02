import { codeLabel } from "../shared/codeLabel";
import { useTranslation } from "react-i18next";
import { DeviceType } from "./devicesApi";
export function DeviceWizardBasics({
  name,
  type,
  manufacturer,
  model,
  deviceTypes,
  setName,
  setType,
  setManufacturer,
  setModel,
}: {
  name: string;
  type: string;
  manufacturer: string;
  model: string;
  deviceTypes: DeviceType[];
  setName: (value: string) => void;
  setType: (value: string) => void;
  setManufacturer: (value: string) => void;
  setModel: (value: string) => void;
}) {
  const { t } = useTranslation();
  return (
    <div className="wizard-panel">
      <div className="form-grid-two">
        <label>
          {t("design.name")}{" "}
          <input
            value={name}
            onChange={(event) => setName(event.target.value)}
            required
            placeholder={t("devices.kitchenFridge")}
          />
        </label>
        <label>
          {t("devices.deviceType")}{" "}
          <select value={type} onChange={(event) => setType(event.target.value)}>
            {deviceTypes.map((deviceType) => (
              <option value={deviceType.code} key={deviceType.code}>
                {codeLabel(deviceType.code, deviceType.displayName)}
              </option>
            ))}
          </select>
        </label>
        <label>
          {t("devices.manufacturer")}{" "}
          <input
            value={manufacturer}
            onChange={(event) => setManufacturer(event.target.value)}
            placeholder={t("devices.bosch")}
          />
        </label>
        <label>
          {t("devices.model")}{" "}
          <input
            value={model}
            onChange={(event) => setModel(event.target.value)}
            placeholder={t("aiAgent.unknown")}
          />
        </label>
      </div>
    </div>
  );
}
