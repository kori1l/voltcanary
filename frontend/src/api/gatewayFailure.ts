import { t } from "../i18n";

/** Codes of the errors that the gateway answers itself, before a service can translate them. */
const GatewayFailure = {
  DOWNSTREAM_UNAVAILABLE: "downstream_unavailable",
  RATE_LIMITED: "rate_limited",
  UNAUTHORIZED: "unauthorized",
  FORBIDDEN: "forbidden",
  PAYLOAD_TOO_LARGE: "payload_too_large",
} as const;

/** The text of a gateway error in the selected language, or nothing for an error of a service. */
export function gatewayFailureMessage(code: unknown): string | undefined {
  switch (code) {
    case GatewayFailure.DOWNSTREAM_UNAVAILABLE:
      return t("api.serviceUnavailable");
    case GatewayFailure.RATE_LIMITED:
      return t("api.tooManyRequests");
    case GatewayFailure.UNAUTHORIZED:
      return t("api.signInRequired");
    case GatewayFailure.FORBIDDEN:
      return t("api.insufficientPermissions");
    case GatewayFailure.PAYLOAD_TOO_LARGE:
      return t("api.requestTooLarge");
    default:
      return undefined;
  }
}
