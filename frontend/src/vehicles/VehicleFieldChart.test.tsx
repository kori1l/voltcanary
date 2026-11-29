import { russianFixture } from "../test/russianFixtures";
import { cleanup, render, screen } from "@testing-library/react";
import { afterEach, expect, it } from "vitest";
import { recordedFieldPoints, VehicleFieldChart } from "./VehicleFieldChart";

afterEach(cleanup);
it("breaks missing samples and long gaps without treating false or zero as missing", () => {
  const points = recordedFieldPoints([
    { at: "2026-10-23T10:00:00Z", value: false },
    { at: "2026-10-23T10:00:05Z", value: true },
    { at: "2026-10-23T10:00:10Z", value: null },
    { at: "2026-10-23T10:00:15Z", value: 0 },
    { at: "2026-10-23T10:01:15Z", value: 1 },
  ]);
  expect(points.map((point) => [point.value, point.gap])).toEqual([
    [0, true],
    [1, false],
    [0, true],
    [1, true],
  ]);
});
it("renders door observations as a graph with named states and recorded timestamps", () => {
  render(
    <VehicleFieldChart
      title={russianFixture("VehicleFieldChart.sample1")}
      from="2026-10-23T10:00:00Z"
      to="2026-10-23T10:01:00Z"
      samples={[
        { at: "2026-10-23T10:00:00Z", value: false },
        { at: "2026-10-23T10:00:05Z", value: true },
      ]}
      falseLabel={russianFixture("VehicleFieldChart.sample2")}
      trueLabel={russianFixture("VehicleFieldChart.sample3")}
      truncated
    />,
  );
  expect(
    screen.getByRole("img", {
      name: `${russianFixture("VehicleFieldChart.sample1")}: recorded states`,
    }),
  ).toBeInTheDocument();
  expect(screen.getByText(russianFixture("VehicleFieldChart.sample2"))).toBeVisible();
  expect(screen.getByText(russianFixture("VehicleFieldChart.sample3"))).toBeVisible();
  expect(screen.getByText(new RegExp("Showing the latest 1000 observations\\.", ""))).toBeVisible();
  expect(document.querySelectorAll("circle title")).toHaveLength(2);
});
