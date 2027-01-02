import { act, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { afterEach, expect, it, vi } from "vitest";
import type { DashboardView } from "../../../dashboards/dashboardsApi";
import i18n, { languages } from "../../../i18n";
import { TestLanguage } from "../../../test/languages";
import { DashboardViewerSettings } from "./DashboardViewerSettings";

afterEach(() => act(() => i18n.changeLanguage(TestLanguage.English)));

it.each(languages)("opens with the data section in %s", async (language) => {
  await act(() => i18n.changeLanguage(language));
  render(
    <MemoryRouter>
      <DashboardViewerSettings
        view={{ dashboard: { status: "ACTIVE" }, definition: null } as unknown as DashboardView}
        context={{}}
        kioskUrl="/kiosk"
        refreshInterval={0}
        onInterval={vi.fn()}
        refreshing={false}
        busy={false}
        onRefresh={vi.fn()}
        onSaveDefaults={vi.fn()}
        onLifecycle={vi.fn()}
        onClose={vi.fn()}
      />
    </MemoryRouter>,
  );
  const section = i18n.t("features.dataAndTime");
  expect(screen.getByRole("heading", { name: section })).toBeInTheDocument();
  expect(screen.getByRole("button", { name: section })).toHaveAttribute("aria-pressed", "true");
});
