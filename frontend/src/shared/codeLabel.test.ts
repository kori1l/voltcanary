import { expect, it } from "vitest";
import i18n, { languages } from "../i18n";
import { codeLabel } from "./codeLabel";

it.each(languages)("names a platform code in %s", async (language) => {
  await i18n.changeLanguage(language);
  expect(codeLabel("POWER_SPIKE")).toBe(i18n.t("code.POWER_SPIKE"));
  expect(codeLabel("power-spike")).toBe(codeLabel("POWER_SPIKE"));
});

it("keeps the given name of a type that the platform does not know", () => {
  expect(codeLabel("ICE_MAKER", "Ice maker 3000")).toBe("Ice maker 3000");
  expect(codeLabel("ICE_MAKER")).toBe("Ice Maker");
});
