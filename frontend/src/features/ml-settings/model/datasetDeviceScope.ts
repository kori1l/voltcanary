import type { MlDatasetDetail } from "../../../analytics/mlDatasetContract";

const isDeviceIdList = (value: unknown): value is string[] =>
  Array.isArray(value) && value.every((id) => typeof id === "string");

/** Devices that the dataset was built from, or null when its lineage does not record them. */
export function datasetDeviceScope(detail: MlDatasetDetail): string[] | null {
  try {
    const scopes = detail.lineage.map((lineage): unknown =>
      JSON.parse(lineage.selectedDevicesJson),
    );
    return scopes.length && scopes.every(isDeviceIdList) ? scopes.flat() : null;
  } catch {
    return null; // The scope of a dataset without a readable lineage cannot be verified.
  }
}
