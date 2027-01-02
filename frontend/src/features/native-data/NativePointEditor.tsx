import { mapLocale } from "../../shared/mapLocale";
import { nativePointInputSchema } from "./nativeCellDraft";
import { nativeLiteralLimits } from "./nativeLiteralContract";
import { useTranslation } from "react-i18next";
import { useEffect, useRef, useState } from "react";
import type { Map as LibreMap, Marker } from "maplibre-gl";
import workerUrl from "maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url";
import "maplibre-gl/dist/maplibre-gl.css";
import type { CellDraft } from "./nativeDocuments";

const SELECTED_POINT_ZOOM = 13;
const WORLD_ZOOM = 1;
const DEFAULT_MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/bright";
const WORLD_CENTER: Point = [0, 0];

type Point = [longitude: number, latitude: number];

function readPoint(longitude: string, latitude?: string): Point | null {
  const result = nativePointInputSchema.safeParse({ longitude, latitude });
  return result.success ? [result.data.longitude, result.data.latitude] : null;
}

export function NativePointEditor({
  label,
  cell,
  onChange,
}: {
  label: string;
  cell: CellDraft;
  onChange: (value: Partial<CellDraft>) => void;
}) {
  const { t } = useTranslation();
  const [open, setOpen] = useState(false);
  const point = readPoint(cell.value, cell.secondary);
  return (
    <>
      <input
        aria-label={t("nativeEditor.fieldLongitude", { field: label })}
        required
        type="number"
        min={-nativeLiteralLimits.maximumLongitude}
        max={nativeLiteralLimits.maximumLongitude}
        step="any"
        placeholder={t("features.longitude")}
        value={cell.value}
        onChange={(event) => onChange({ value: event.target.value })}
      />
      <input
        aria-label={t("nativeEditor.fieldLatitude", { field: label })}
        required
        type="number"
        min={-nativeLiteralLimits.maximumLatitude}
        max={nativeLiteralLimits.maximumLatitude}
        step="any"
        placeholder={t("features.latitude")}
        value={cell.secondary ?? ""}
        onChange={(event) => onChange({ secondary: event.target.value })}
      />
      <button
        type="button"
        className="ghost-button"
        aria-expanded={open}
        onClick={() => setOpen((value) => !value)}
      >
        {open ? t("features.closeMap") : t("features.chooseOnMap")}
      </button>
      {open ? (
        <PointMap
          label={label}
          point={point}
          onPick={([longitude, latitude]) =>
            onChange({ value: String(longitude), secondary: String(latitude) })
          }
        />
      ) : null}
    </>
  );
}

function PointMap({
  label,
  point,
  onPick,
}: {
  label: string;
  point: Point | null;
  onPick: (point: Point) => void;
}) {
  const { t } = useTranslation();
  const container = useRef<HTMLDivElement>(null);
  const initialPoint = useRef(point);
  const pick = useRef(onPick);
  const [map, setMap] = useState<{ instance: LibreMap; marker: Marker } | null>(null);
  const [error, setError] = useState(false);

  useEffect(() => {
    let active = true;
    let instance: LibreMap | undefined;
    let observer: ResizeObserver | undefined;
    void import("maplibre-gl")
      .then((lib) => {
        if (!active || !container.current) return;
        lib.setWorkerUrl(workerUrl);
        instance = new lib.Map({
          locale: mapLocale(),
          container: container.current,
          style: import.meta.env.VITE_MAP_STYLE_URL || DEFAULT_MAP_STYLE_URL,
          center: initialPoint.current ?? WORLD_CENTER,
          zoom: initialPoint.current ? SELECTED_POINT_ZOOM : WORLD_ZOOM,
        });
        instance.addControl(new lib.NavigationControl({ showCompass: false }), "top-right");
        instance.on("click", ({ lngLat }) => {
          const { lng, lat } = lngLat.wrap();
          if (
            Number.isFinite(lng) &&
            Number.isFinite(lat) &&
            Math.abs(lat) <= nativeLiteralLimits.maximumLatitude
          )
            pick.current([lng, lat]);
        });
        instance.on("error", () => {
          if (active) setError(true);
        });
        observer = new ResizeObserver(() => instance?.resize());
        observer.observe(container.current);
        setMap({ instance, marker: new lib.Marker() });
      })
      .catch(() => {
        if (active) setError(true);
      });
    return () => {
      active = false;
      observer?.disconnect();
      instance?.remove();
    };
  }, []);

  useEffect(() => {
    pick.current = onPick;
  }, [onPick]);
  const longitude = point?.[0];
  const latitude = point?.[1];
  useEffect(() => {
    if (!map) return;
    if (longitude === undefined || latitude === undefined) map.marker.remove();
    else map.marker.setLngLat([longitude, latitude]).addTo(map.instance);
    return () => {
      map.marker.remove();
    };
  }, [map, longitude, latitude]);

  return (
    <section aria-label={t("nativeEditor.fieldMap", { field: label })}>
      <p>{t("features.selectALocationOnTheMapOrEnterCoordinatesAbove")}</p>
      <div className="native-point-map" ref={container} />
      {error ? <p role="status">{t("features.someMapContentCouldNotLoadYouCanEnterThe")}</p> : null}
    </section>
  );
}
