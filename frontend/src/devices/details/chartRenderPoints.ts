import { ChartPoint } from "../../telemetry/telemetryApi";

export type RenderChartPoint = ChartPoint & { synthetic?: boolean };

export function buildChartRenderPoints(
  points: ChartPoint[],
  maxPoints: number,
  timeRange?: { from: string; to: string } | null,
): RenderChartPoint[] {
  const sortedPoints = [...points].sort(
    (first, second) => new Date(first.timestamp).getTime() - new Date(second.timestamp).getTime(),
  );
  if (!timeRange) {
    return sampleChartPoints(sortedPoints, maxPoints);
  }

  const fromMs = new Date(timeRange.from).getTime();
  const toMs = new Date(timeRange.to).getTime();
  if (!Number.isFinite(fromMs) || !Number.isFinite(toMs) || fromMs >= toMs) {
    return sampleChartPoints(sortedPoints, maxPoints);
  }

  const bucketCount = Math.max(2, maxPoints);
  const bucketSizeMs = (toMs - fromMs) / (bucketCount - 1);
  const buckets = Array.from({ length: bucketCount }, (_, index) => {
    const timestampMs = index === bucketCount - 1 ? toMs : fromMs + index * bucketSizeMs;
    return {
      timestamp: new Date(timestampMs).toISOString(),
      value: 0,
      synthetic: true,
      sourceCount: 0,
    };
  });

  for (const point of sortedPoints) {
    const pointMs = new Date(point.timestamp).getTime();
    if (!Number.isFinite(pointMs) || pointMs < fromMs || pointMs > toMs) {
      continue;
    }
    const index = Math.min(
      bucketCount - 1,
      Math.max(0, Math.round((pointMs - fromMs) / bucketSizeMs)),
    );
    const bucket = buckets[index];
    if (bucket.sourceCount === 0) {
      bucket.value = point.value;
    } else {
      bucket.value = (bucket.value * bucket.sourceCount + point.value) / (bucket.sourceCount + 1);
    }
    bucket.timestamp = point.timestamp;
    bucket.synthetic = false;
    bucket.sourceCount += 1;
  }

  return buckets.map(({ sourceCount: _sourceCount, ...point }) => point);
}

function sampleChartPoints(points: ChartPoint[], maxPoints: number): RenderChartPoint[] {
  if (points.length <= maxPoints) {
    return points;
  }

  const lastIndex = points.length - 1;
  const maxIndex = points.reduce(
    (currentIndex, point, index) =>
      point.value > points[currentIndex].value ? index : currentIndex,
    0,
  );
  const indexes = new Set<number>([0, lastIndex, maxIndex]);
  for (let index = 1; index < maxPoints - 1; index += 1) {
    indexes.add(Math.round((index / (maxPoints - 1)) * lastIndex));
  }

  return [...indexes]
    .sort((first, second) => first - second)
    .map((sourceIndex) => points[sourceIndex]);
}
