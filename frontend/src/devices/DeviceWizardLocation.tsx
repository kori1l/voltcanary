import { useTranslation } from "react-i18next";
import { EntitySelector } from "../components/EntitySelector";
import type { EntityOptionLoader } from "../components/usePagedEntityOptions";
import { locationLabel } from "./deviceInventoryPresentation";
import type { Location } from "./devicesApi";
import { LocationChoice } from "./deviceContract";
import type { useDeviceCreation } from "./useDeviceCreation";

/** Wizard step that selects an existing location or describes a new one. */
export function DeviceWizardLocation({
  creation,
  locations,
  loadLocations,
}: {
  creation: ReturnType<typeof useDeviceCreation>;
  locations: Location[];
  loadLocations?: EntityOptionLoader;
}) {
  const { t } = useTranslation();
  const {
    selectedLocationId,
    setSelectedLocationId,
    newLocationName,
    setNewLocationName,
    newLocationParentId,
    setNewLocationParentId,
    newLocationBuilding,
    setNewLocationBuilding,
    newLocationFloor,
    setNewLocationFloor,
    newLocationRoom,
    setNewLocationRoom,
    newLocationZone,
    setNewLocationZone,
    newLocationTags,
    setNewLocationTags,
    locationMode,
    setLocationMode,
  } = creation;
  return (
    <div className="wizard-panel">
      <label>
        {t("devices.locationChoice")}{" "}
        <select
          value={locationMode}
          onChange={(event) => setLocationMode(event.target.value as LocationChoice)}
        >
          <option value={LocationChoice.EXISTING}>{t("devices.useExistingLocation")}</option>
          <option value={LocationChoice.NEW}>{t("devices.createNewLocation")}</option>
        </select>
      </label>
      {locationMode === LocationChoice.EXISTING ? (
        <>
          <EntitySelector
            loadOptions={loadLocations}
            label={t("devices.existingLocation")}
            options={locations.map((location) => ({
              id: location.id,
              name: locationLabel(location),
            }))}
            value={selectedLocationId}
            onChange={setSelectedLocationId}
          />
        </>
      ) : (
        <>
          <label>
            {t("devices.newLocation")}{" "}
            <input
              value={newLocationName}
              onChange={(event) => setNewLocationName(event.target.value)}
              placeholder={t("devices.kitchen")}
            />
          </label>
          {newLocationName.trim() ? (
            <details>
              <summary>{t("devices.additionalLocationDetails")}</summary>
              <label>
                {t("devices.parentLocation")}{" "}
                <select
                  value={newLocationParentId}
                  onChange={(event) => setNewLocationParentId(event.target.value)}
                >
                  <option value="">{t("devices.noParent")}</option>
                  {locations.map((location) => (
                    <option value={location.id} key={location.id}>
                      {locationLabel(location)}
                    </option>
                  ))}
                </select>
              </label>
              <div className="form-grid-two">
                <label>
                  {t("devices.building")}{" "}
                  <input
                    value={newLocationBuilding}
                    onChange={(event) => setNewLocationBuilding(event.target.value)}
                    placeholder={t("devices.hq")}
                  />
                </label>
                <label>
                  {t("devices.floor")}{" "}
                  <input
                    value={newLocationFloor}
                    onChange={(event) => setNewLocationFloor(event.target.value)}
                    placeholder="2"
                  />
                </label>
                <label>
                  {t("devices.room")}{" "}
                  <input
                    value={newLocationRoom}
                    onChange={(event) => setNewLocationRoom(event.target.value)}
                    placeholder="204"
                  />
                </label>
                <label>
                  {t("devices.zone")}{" "}
                  <input
                    value={newLocationZone}
                    onChange={(event) => setNewLocationZone(event.target.value)}
                    placeholder={t("devices.north")}
                  />
                </label>
              </div>
              <label>
                {t("devices.tags")}{" "}
                <input
                  value={newLocationTags}
                  onChange={(event) => setNewLocationTags(event.target.value)}
                  placeholder={t("devices.criticalIt")}
                />
              </label>
            </details>
          ) : null}
        </>
      )}
    </div>
  );
}
