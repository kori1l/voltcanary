import { act, cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { LoginPage } from "../pages/LoginPage";
import { AssistantProgress } from "../aiAgent/AssistantProgress";
import { apiRequest } from "../api/client";
import { TimeDisplay } from "../components/TimeDisplay";
import { LanguagePicker } from "./LanguagePicker";
import i18n, { languageNames, languages } from ".";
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
    expect(await screen.findByRole("heading", { name: ru["pages.signIn"] })).toBeVisible();
    expect(screen.getByLabelText(new RegExp("^" + ru["pages.password"]))).toHaveValue(
      "unsent-password",
    );
    expect(screen.getByLabelText("Email")).toHaveValue("operator@example.test");
    expect(localStorage.getItem("voltcanary.language")).toBe("ru");
    expect(document.documentElement.lang).toBe("ru");
    await user.selectOptions(screen.getByRole("combobox", { name: ru["common.language"] }), "en");
    expect(await screen.findByRole("heading", { name: "Sign in" })).toBeVisible();
    expect(screen.getByLabelText(/^Password/)).toHaveValue("unsent-password");
  });

  it("offers every language under its own name", () => {
    render(<LanguagePicker />);
    expect(screen.getAllByRole("option").map((option) => option.textContent)).toEqual(
      languages.map((language) => languageNames[language]),
    );
  });

  it.each(languages)("loads the texts of %s and sends it to the API", async (language) => {
    const fetcher = vi
      .fn()
      .mockResolvedValue(new Response("{}", { headers: { "Content-Type": "application/json" } }));
    vi.stubGlobal("fetch", fetcher);
    await i18n.changeLanguage(language);
    const { default: catalogue } = await import(`./locales/${language}.json`);
    expect(i18n.t("pages.signIn")).toBe(catalogue["pages.signIn"]);
    expect(document.documentElement.lang).toBe(language);
    await apiRequest("/language-check");
    expect(new Headers(fetcher.mock.calls[0][1].headers).get("Accept-Language")).toBe(language);
  });

  it("formats dates in the selected language, not in the browser language", async () => {
    const noon = new Date("2026-03-10T12:00:00Z");
    for (const language of languages) {
      await i18n.changeLanguage(language);
      const { container, unmount } = render(<TimeDisplay value={noon.toISOString()} />);
      expect(container).toHaveTextContent(
        noon.toLocaleDateString(language, { dateStyle: "medium" }),
      );
      unmount();
    }
  });

  it("keeps the capital letter of a German noun inside a sentence", async () => {
    const label = "Status";
    expect(i18n.t("components.select2", { value0: label })).toBe("Select status");
    await i18n.changeLanguage(languages.find((language) => language === "de"));
    expect(i18n.t("components.select2", { value0: label })).toContain(label);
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
});
