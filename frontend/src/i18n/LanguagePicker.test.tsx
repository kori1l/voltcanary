import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { LoginPage } from "../pages/LoginPage";
import { AssistantProgress } from "../aiAgent/AssistantProgress";
import { apiRequest } from "../api/client";
import i18n from ".";
import ru from "./locales/ru.json";

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("language selection", () => {
  it("switches the login screen immediately, preserves entered credentials and persists the choice", async () => {
    const user = userEvent.setup();
    render(
      <MemoryRouter>
        <LoginPage />
      </MemoryRouter>,
    );
    await user.type(screen.getByLabelText("Email"), "operator@example.test");
    await user.type(screen.getByLabelText(/^Password/), "unsent-password");
    await user.selectOptions(screen.getByRole("combobox", { name: "Language" }), "ru");
    expect(screen.getByRole("heading", { name: ru["pages.signIn"] })).toBeVisible();
    expect(screen.getByLabelText(new RegExp("^" + ru["pages.password"]))).toHaveValue(
      "unsent-password",
    );
    expect(screen.getByLabelText("Email")).toHaveValue("operator@example.test");
    expect(localStorage.getItem("voltcanary.language")).toBe("ru");
    expect(document.documentElement.lang).toBe("ru");
    await user.selectOptions(screen.getByRole("combobox", { name: ru["common.language"] }), "en");
    expect(screen.getByRole("heading", { name: "Sign in" })).toBeVisible();
    expect(screen.getByLabelText(/^Password/)).toHaveValue("unsent-password");
  });

  it("updates a mounted progress message without resetting the work", async () => {
    render(<AssistantProgress phase="reading" />);
    expect(screen.getByRole("status")).toHaveTextContent("Reading data");
    await act(() => i18n.changeLanguage("ru"));
    expect(screen.getByRole("status")).toHaveTextContent(ru["aiAgent.readingData"]);
    expect(screen.getByRole("timer")).toBeVisible();
  });

  it("uses Russian plural rules", async () => {
    await i18n.changeLanguage("ru");
    for (const [count, form] of [
      [1, "one"],
      [2, "few"],
      [5, "many"],
    ] as const) {
      expect(i18n.t("common.observedDeviceCount", { count })).toBe(
        ru[`common.observedDeviceCount_${form}`].replace("{{count}}", String(count)),
      );
    }
  });

  it("sends the selected language to the API", async () => {
    const fetcher = vi
      .fn()
      .mockResolvedValue(new Response("{}", { headers: { "Content-Type": "application/json" } }));
    vi.stubGlobal("fetch", fetcher);
    await i18n.changeLanguage("ru");
    await apiRequest("/language-check");
    expect(new Headers(fetcher.mock.calls[0][1].headers).get("Accept-Language")).toBe("ru");
  });
});
