import { t } from "../i18n";
export function tokenErrorMessage(error: unknown, action: string) {
  const message = error instanceof Error ? error.message : "";
  if (/expired/i.test(message)) return t("auth.thisTokenHasExpiredRequestANewTokenAnd");
  if (/invalid|not.found|already.used/i.test(message))
    return t("auth.thisTokenIsInvalidOrHasAlreadyBeenUsed");
  return t("auth.couldNotValueRetryOrRequestANewToken", { value0: action });
}
