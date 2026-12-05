import { apiRequest } from "../../api/client";

import {
  circlePolicy,
  parseCirclePage,
  circleRequestId,
  circleRequestIdentity,
  circleWriteGeometry,
  parseCircleRevision,
  parseCircleImpact,
  type CircleGeometry,
} from "./nativeCircleContract";
export type { CircleGeometry, CircleRevision, CircleDependency } from "./nativeCircleContract";
const path = (id: string) => `/data/spatial-features/${encodeURIComponent(id)}/circle`;

export function listCircles(after: string | null, signal: AbortSignal) {
  const query = new URLSearchParams({ limit: String(circlePolicy.pageRows) });
  if (after) query.set("after", circleRequestId(after));
  return apiRequest<unknown>(`/data/spatial-features/circles?${query}`, { signal }).then(
    parseCirclePage,
  );
}

export function readCircle(id: string, revision: number, signal: AbortSignal) {
  const expected = circleRequestIdentity(id, revision);
  return apiRequest<unknown>(`${path(expected.id)}?revision=${expected.revision}`, { signal }).then(
    (value) => parseCircleRevision(value, expected.id, expected.revision),
  );
}

export function readCircleDependencies(id: string, revision: number, signal: AbortSignal) {
  const expected = circleRequestIdentity(id, revision);
  return apiRequest<unknown>(
    `/analytics/configurable-rules/circles/${encodeURIComponent(expected.id)}/dependencies?revision=${expected.revision}`,
    { signal },
  ).then((value) => parseCircleImpact(value, expected.id, expected.revision));
}

export function saveCircle(
  id: string,
  expectedRevision: number,
  geometry: CircleGeometry,
  signal: AbortSignal,
) {
  const expected = circleRequestIdentity(id, expectedRevision, true);
  const normalized = circleWriteGeometry(geometry);
  return apiRequest<unknown>(path(expected.id), {
    method: "PUT",
    body: JSON.stringify({ expectedRevision: expected.revision, geometry: normalized }),
    signal,
  }).then((value) =>
    parseCircleRevision(
      value,
      expected.id,
      expected.revision + circlePolicy.revisionStep,
      normalized,
    ),
  );
}
