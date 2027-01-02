import { afterEach, expect, it, vi } from "vitest";
import i18n from "../i18n";
import { apiRequest } from "./client";
import { HttpStatus } from "./httpStatus";

afterEach(async () => {
  vi.unstubAllGlobals();
  await i18n.changeLanguage("en");
});

const answer = (code: string, message: string) =>
  vi.stubGlobal(
    "fetch",
    vi.fn(
      async () =>
        new Response(JSON.stringify({ code, message }), { status: HttpStatus.SERVICE_UNAVAILABLE }),
    ),
  );

it("explains an error of the gateway in the selected language", async () => {
  await i18n.changeLanguage("de");
  answer("downstream_unavailable", "Downstream service is unavailable");

  await expect(apiRequest("/devices")).rejects.toThrow(
    "Ein Dienst der Plattform ist nicht verfügbar.",
  );
});

it("keeps the text of a service, which is already translated", async () => {
  await i18n.changeLanguage("de");
  answer("device_not_found", "Gerät nicht gefunden.");

  await expect(apiRequest("/devices/1")).rejects.toThrow("Gerät nicht gefunden.");
});
