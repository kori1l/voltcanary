import { ApiError } from "../api/client";
import { HttpStatus } from "../api/httpStatus";
import { t } from "../i18n";

/** Explains a refused reset or verification token; the status decides, not the translated text. */
export function tokenErrorMessage(error: unknown) {
  return error instanceof ApiError && error.status === HttpStatus.UNAUTHORIZED
    ? t("auth.thisTokenIsInvalidOrHasAlreadyBeenUsed")
    : t("auth.requestFailedRetryOrRequestANewToken");
}
