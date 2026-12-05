import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import i18n from "../../i18n";
import { NativeCircleEditor } from "./NativeCircleEditor";
import { listCircles, readCircle, readCircleDependencies, saveCircle } from "./nativeCircleApi";
import {
  circleIds,
  circleRevisionFixture,
  circleImpactFixture,
} from "../../test/nativeCircleFixtures";

vi.mock("./nativeCircleApi", () => ({
  listCircles: vi.fn(),
  readCircle: vi.fn(),
  readCircleDependencies: vi.fn(),
  saveCircle: vi.fn(),
}));

beforeEach(() => {
  vi.resetAllMocks();
  vi.mocked(listCircles).mockResolvedValue({ items: [circleRevisionFixture], nextAfter: null });
  vi.mocked(readCircleDependencies).mockResolvedValue(circleImpactFixture);
});
afterEach(cleanup);

it("rejects a radius just beyond the exact maximum before requesting dependencies", async () => {
  render(<NativeCircleEditor />);
  fireEvent.change(await screen.findByLabelText("Saved zone"), {
    target: { value: circleIds.circle },
  });
  fireEvent.change(screen.getByLabelText("Radius (metres)"), {
    target: { value: "20100000.000000000001" },
  });
  expect(screen.getByRole("button", { name: "Review zone" })).toBeDisabled();
  expect(readCircleDependencies).not.toHaveBeenCalled();
  expect(saveCircle).not.toHaveBeenCalled();
});

it("inspects the same revision after a lost save response without creating another effect", async () => {
  vi.mocked(saveCircle).mockRejectedValue(new Error("Lost response"));
  vi.mocked(readCircle).mockResolvedValue({
    ...circleRevisionFixture,
    revision: 2,
    geometry: { ...circleRevisionFixture.geometry, radiusMetres: "200" },
  });
  render(<NativeCircleEditor />);
  fireEvent.change(await screen.findByLabelText("Saved zone"), {
    target: { value: circleIds.circle },
  });
  fireEvent.change(screen.getByLabelText("Radius (metres)"), { target: { value: "200" } });
  fireEvent.click(screen.getByRole("button", { name: "Review zone" }));
  fireEvent.click(await screen.findByRole("button", { name: "Confirm and save zone" }));
  await screen.findByText("Lost response");
  const inspect = screen.getByRole("button", { name: "Check revision" });
  await waitFor(() => expect(inspect).toBeEnabled());
  fireEvent.click(inspect);
  expect(await screen.findByText(/revision 2\./)).toBeVisible();
  expect(saveCircle).toHaveBeenCalledTimes(1);
  expect(readCircle).toHaveBeenCalledWith(circleIds.circle, 2, expect.any(AbortSignal));
});

it.each(["en", "ru"])(
  "localizes dependency states without changing reviewed geometry in %s",
  async (language) => {
    await i18n.changeLanguage(language);
    const t = i18n.getFixedT(language);
    render(<NativeCircleEditor />);
    fireEvent.change(await screen.findByLabelText(t("features.savedZone")), {
      target: { value: circleIds.circle },
    });
    fireEvent.click(screen.getByRole("button", { name: t("features.reviewZone") }));
    expect(
      await screen.findByRole("list", { name: t("features.rulesUsingTheCurrentZoneRevision") }),
    ).toHaveTextContent(t("nativeCircle.active"));
    expect(readCircleDependencies).toHaveBeenCalledWith(
      circleIds.circle,
      1,
      expect.any(AbortSignal),
    );
    expect(saveCircle).not.toHaveBeenCalled();
  },
);

it("reviews the pinned rule dependencies before saving revised geometry", async () => {
  const id = circleIds.circle;
  const geometry = circleRevisionFixture.geometry;
  vi.mocked(listCircles).mockResolvedValue({
    items: [circleRevisionFixture],
    nextAfter: null,
  });
  vi.mocked(readCircleDependencies).mockResolvedValue(circleImpactFixture);
  vi.mocked(saveCircle).mockResolvedValue({
    ...circleRevisionFixture,
    id,
    revision: 2,
    geometry: { ...geometry, radiusMetres: "200" },
    digest: "d".repeat(64),
  });
  render(<NativeCircleEditor />);
  fireEvent.change(await screen.findByLabelText("Saved zone"), { target: { value: id } });
  fireEvent.change(screen.getByLabelText("Radius (metres)"), { target: { value: "200" } });
  fireEvent.click(screen.getByRole("button", { name: "Review zone" }));
  expect(
    await screen.findByRole("list", { name: "Rules using the current zone revision" }),
  ).toHaveTextContent(circleIds.rule);
  expect(readCircleDependencies).toHaveBeenCalledWith(id, 1, expect.any(AbortSignal));
  expect(saveCircle).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole("button", { name: "Confirm and save zone" }));
  expect(await screen.findByText(/revision 2\./)).toBeVisible();
  expect(saveCircle).toHaveBeenCalledWith(
    id,
    1,
    { ...geometry, radiusMetres: "200" },
    expect.any(AbortSignal),
  );
});
