import { useState } from "react";
import { useTranslation } from "react-i18next";
import { z } from "zod";
import type { DataSource, SourceProfile } from "../devicesApi";
import { Connector, SourceStatus } from "../sourceConnection";

const MODBUS_PORT = 502;
const MAX_PORT = 65535;
const MAX_UNIT = 255;
const MAX_ADDRESS = 65535;
const DEFAULT_UNIT = 1;
const DEFAULT_SECONDS = 5;
const MAX_SECONDS = 4_294_967; // Whole seconds in the connector’s unsigned 32-bit millisecond range.
const GRANT_PATTERN = "(?:credential:|vault://)[A-Za-z0-9][A-Za-z0-9._/\\-]{0,254}";
const grant = z.string().regex(new RegExp("^" + GRANT_PATTERN + "$"));
enum Auth {
  Anonymous = "ANONYMOUS",
  User = "USERNAME",
  Certificate = "CERTIFICATE",
}
enum Policy {
  Secure = "Basic256Sha256",
}
enum RegisterType {
  Unsigned = "UINT16",
  Signed = "INT16",
  Long = "INT32",
  UnsignedLong = "UINT32",
  Float = "FLOAT32",
}
enum RegisterFunction {
  Holding = "HOLDING_REGISTER",
  Input = "INPUT_REGISTER",
}
enum Header {
  Authorization = "Authorization",
  ApiKey = "X-API-Key",
}
const trust = ["applicationCertificate", "applicationPrivateKey", "trustList"];
function keys(auth: Auth) {
  switch (auth) {
    case Auth.User:
      return [...trust, "username", "password"];
    case Auth.Certificate:
      return [...trust, "clientCertificate", "privateKey"];
    case Auth.Anonymous:
      return [];
  }
}
function endpoint(protocol: Connector, address: string) {
  if (protocol === Connector.Modbus) {
    if (!address || /[\s/@?#]/.test(address)) return false;
    const host = new URL("tcp://" + address);
    return !!host.hostname && !host.port;
  }
  const url = new URL(address);
  if (!url.hostname || url.username || url.password || url.hash || url.search || url.port === "0")
    return false;
  return protocol === Connector.Http
    ? /^https?:\/\//i.test(address)
    : /^opc\.tcp:\/\//i.test(address);
}
export function buildProfile(
  protocol: Connector,
  data: FormData,
  source?: DataSource,
): SourceProfile | null {
  const field = (key: string) => String(data.get(key) ?? "").trim();
  const address = field("endpoint");
  try {
    if (!endpoint(protocol, address)) return null;
  } catch {
    return null;
  }
  const config: Record<string, unknown> = { ...source?.adapterConfig };
  delete config.endpoint;
  switch (protocol) {
    case Connector.Http:
      config.url = address;
      break;
    case Connector.Opc:
      config.endpointUrl = address;
      break;
    case Connector.Modbus:
      if (
        !field("port") ||
        !field("unitId") ||
        !z.coerce.number().int().min(1).max(MAX_PORT).safeParse(field("port")).success ||
        !z.coerce.number().int().min(0).max(MAX_UNIT).safeParse(field("unitId")).success
      )
        return null;
      config.host = address;
      config.port = Number(field("port"));
      config.unitId = Number(field("unitId"));
      break;
  }
  if (!source) return { adapterConfig: config };
  const metric = field("metric");
  if (!metric) return null;
  const seconds = Number(field("seconds"));
  if (!Number.isInteger(seconds) || seconds < 1 || seconds > MAX_SECONDS) return null;
  const interval = seconds + "s";
  const mapping = { ...source.mapping };
  const references: Record<string, string> = {};
  if (protocol === Connector.Opc) {
    const auth = z.enum(Auth).parse(field("auth"));
    config.authenticationMode = auth;
    config.publishingInterval = interval;
    if (auth !== Auth.Anonymous) config.securityPolicy = Policy.Secure;
    for (const name of keys(auth)) references[name] = grant.parse(field(name));
    const nodeId = field("nodeId");
    if (!/^(?:ns=\d+;)?(?:i=\d+|[gsb]=.+)$/.test(nodeId)) return null;
    mapping.nodes = [{ metric, nodeId }];
  } else {
    config.pollingInterval = interval;
    if (protocol === Connector.Http) {
      const path = field("path");
      if (path.split(".").some((part) => !part.trim())) return null;
      mapping.metrics = { [metric]: path };
      if (field("reference")) {
        if (!address.startsWith("https://")) return null;
        references.sensor = grant.parse(field("reference"));
        config.credentialHeaders = { [z.enum(Header).parse(field("header"))]: "sensor" };
      }
    } else {
      const dataType = z.enum(RegisterType).parse(field("dataType"));
      const register = Number(field("register"));
      if (
        !field("register") ||
        !Number.isInteger(register) ||
        register < 0 ||
        register > MAX_ADDRESS
      )
        return null;
      if (
        register === MAX_ADDRESS &&
        dataType !== RegisterType.Unsigned &&
        dataType !== RegisterType.Signed
      )
        return null;
      mapping.registers = [
        {
          metric,
          address: register,
          dataType,
          function: z.enum(RegisterFunction).parse(field("function")),
        },
      ];
    }
  }
  return {
    adapterConfig: config,
    mapping,
    credentialReferences: references,
    homeRegion: source.homeRegion,
  };
}

export function ConnectorSetup({
  protocol,
  source,
  busy,
  save,
}: {
  protocol: Connector;
  source?: DataSource;
  busy: boolean;
  save: (profile: SourceProfile) => Promise<void>;
}) {
  const { t } = useTranslation();
  const [auth, setAuth] = useState(Auth.Anonymous);
  const [invalid, setInvalid] = useState(false);
  const config = source?.adapterConfig ?? {};
  const modbus = protocol === Connector.Modbus;
  const http = protocol === Connector.Http;
  // Only complete endpoint drafts. Never replace an existing multi-field mapping.
  if (
    source &&
    (source.status !== SourceStatus.Disabled ||
      Object.keys(source.mapping ?? {}).length ||
      Object.keys(source.credentialReferences ?? {}).length ||
      Object.keys(config).some(
        (key) =>
          !["endpoint", "endpointUrl", "url", "method", "host", "port", "unitId"].includes(key),
      ))
  )
    return null;
  return (
    <form
      className="form-stack"
      autoComplete="off"
      onSubmit={(event) => {
        event.preventDefault();
        let profile;
        try {
          profile = buildProfile(protocol, new FormData(event.currentTarget), source);
        } catch {
          profile = null;
        }
        setInvalid(!profile);
        if (profile) void save(profile);
      }}
    >
      <p>{t(source ? "devices.completeDraft" : "devices.stageDraft")}</p>
      <label>
        {t(modbus ? "devices.modbusHost" : "devices.connectorEndpoint")}
        <input
          required
          name="endpoint"
          defaultValue={String(
            config.url ?? config.endpointUrl ?? config.endpoint ?? config.host ?? "",
          )}
          placeholder={
            modbus
              ? t("devices.modbusHostExample")
              : http
                ? t("devices.httpEndpointExample")
                : t("devices.opcUaEndpointExample")
          }
        />
      </label>
      {modbus && (
        <>
          <label>
            {t("devices.connectorPort")}
            <input
              name="port"
              required
              type="number"
              min={1}
              max={MAX_PORT}
              defaultValue={Number(config.port ?? MODBUS_PORT)}
            />
          </label>
          <label>
            {t("devices.modbusUnit")}
            <input
              name="unitId"
              required
              type="number"
              min={0}
              max={MAX_UNIT}
              defaultValue={Number(config.unitId ?? DEFAULT_UNIT)}
            />
          </label>
        </>
      )}
      {source && (
        <>
          <label>
            {t("devices.metric")}
            <input required name="metric" />
          </label>
          <label>
            {t("devices.intervalSeconds")}
            <input
              required
              name="seconds"
              type="number"
              min={1}
              max={MAX_SECONDS}
              defaultValue={DEFAULT_SECONDS}
            />
          </label>
          {modbus ? (
            <>
              <label>
                {t("devices.registerAddress")}
                <input required type="number" name="register" min={0} max={MAX_ADDRESS} />
              </label>
              <label>
                {t("devices.registerType")}
                <select name="dataType">
                  {Object.values(RegisterType).map((v) => (
                    <option key={v}>{v}</option>
                  ))}
                </select>
              </label>
              <label>
                {t("devices.registerFunction")}
                <select name="function">
                  {Object.values(RegisterFunction).map((v) => (
                    <option key={v}>{v}</option>
                  ))}
                </select>
              </label>
            </>
          ) : (
            <>
              <p>{t("devices.grantHelp", { id: source.id })}</p>
              {http ? (
                <>
                  <label>
                    {t("devices.metricPath")}
                    <input name="path" required placeholder={t("devices.pathExample")} />
                  </label>
                  <label>
                    {t("devices.grantHeader")}
                    <select name="header">
                      {Object.values(Header).map((v) => (
                        <option key={v}>{v}</option>
                      ))}
                    </select>
                  </label>
                  <label>
                    {t("devices.optionalGrant")}
                    <input
                      name="reference"
                      pattern={GRANT_PATTERN}
                      placeholder={t("devices.grantExample")}
                    />
                  </label>
                </>
              ) : (
                <>
                  <label>
                    {t("devices.opcNode")}
                    <input required name="nodeId" placeholder={t("devices.nodeExample")} />
                  </label>
                  <label>
                    {t("devices.opcAuth")}
                    <select
                      name="auth"
                      value={auth}
                      onChange={(e) => setAuth(z.enum(Auth).parse(e.target.value))}
                    >
                      {Object.values(Auth).map((v) => (
                        <option key={v}>{v}</option>
                      ))}
                    </select>
                  </label>
                  {keys(auth).map((key) => (
                    <label key={key}>
                      {t("devices.grantName", { keyName: key })}
                      <input
                        name={key}
                        required
                        pattern={GRANT_PATTERN}
                        placeholder={t("devices.opcExample")}
                      />
                    </label>
                  ))}
                </>
              )}
            </>
          )}
        </>
      )}
      {invalid && <p role="alert">{t("devices.invalidProfile")}</p>}
      <button className="primary-button" disabled={busy} type="submit">
        {t(source ? "devices.saveConfiguration" : "devices.addSource")}
      </button>
    </form>
  );
}
