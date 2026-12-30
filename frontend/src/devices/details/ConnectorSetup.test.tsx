import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, expect, it, vi } from "vitest";
import { Connector, SourceStatus } from "../sourceConnection";
import { ConnectorSetup, buildProfile } from "./ConnectorSetup";
afterEach(cleanup);
const endpoint = "https://meter.example/read";
const draft = {
  id: "meter",
  deviceId: "device",
  protocol: Connector.Http,
  sourceType: "API",
  externalId: "meter",
  status: SourceStatus.Disabled,
  adapterConfig: { url: endpoint },
  homeRegion: "local",
};
function form(values: Record<string, string>) {
  const data = new FormData();
  for (const [name, value] of Object.entries(values)) data.set(name, value);
  return data;
}
it("stages only the endpoint and refuses inline URL credentials", () => {
  expect(buildProfile(Connector.Http, form({ endpoint }))).toEqual({
    adapterConfig: { url: endpoint },
  });
  for (const invalid of ["https://me:secret@meter", "https://meter/?token=x", "file:///meter"]) {
    expect(buildProfile(Connector.Http, form({ endpoint: invalid }))).toBeNull();
  }
});
it("completes the selected draft with a mapped path and a grant reference only", () => {
  const save = vi.fn();
  render(<ConnectorSetup protocol={Connector.Http} source={draft} busy={false} save={save} />);
  const set = (label: RegExp, value: string) =>
    fireEvent.change(screen.getByLabelText(label), { target: { value } });
  set(/^Metric$/, "temperature");
  set(/JSON path/, "data.temp");
  set(/Credential reference/, "inline-secret");
  const button = screen.getByRole("button");
  fireEvent.click(button);
  expect(save).not.toHaveBeenCalled();
  set(/Credential reference/, "credential:sensor");
  fireEvent.click(button);
  expect(save).toHaveBeenCalledWith({
    adapterConfig: {
      url: endpoint,
      pollingInterval: "5s",
      credentialHeaders: { Authorization: "sensor" },
    },
    mapping: { metrics: { temperature: "data.temp" } },
    credentialReferences: { sensor: "credential:sensor" },
    homeRegion: "local",
  });
});
it("requires every OPC UA grant and uses the secure policy", () => {
  const opc = { ...draft, protocol: Connector.Opc, adapterConfig: {} };
  const data = form({
    endpoint: "opc.tcp://meter:4840",
    metric: "power",
    seconds: "5",
    auth: "USERNAME",
    nodeId: "ns=2;s=Power",
  });
  expect(() => buildProfile(Connector.Opc, data, opc)).toThrow();
  for (const name of [
    "username",
    "password",
    "applicationPrivateKey",
    "applicationCertificate",
    "trustList",
  ])
    data.set(name, "credential:" + name);
  expect(buildProfile(Connector.Opc, data, opc)).toMatchObject({
    adapterConfig: { securityPolicy: "Basic256Sha256", publishingInterval: "5s" },
    mapping: { nodes: [{ metric: "power", nodeId: "ns=2;s=Power" }] },
    credentialReferences: { password: "credential:password" },
  });
});
it("keeps Modbus addresses numeric and rejects a two-word overflow", () => {
  const modbus = { ...draft, protocol: Connector.Modbus, adapterConfig: {} };
  const data = form({
    endpoint: "meter",
    port: "502",
    unitId: "0",
    metric: "power",
    seconds: "2",
    register: "65535",
    dataType: "FLOAT32",
    function: "INPUT_REGISTER",
  });
  expect(buildProfile(Connector.Modbus, data, modbus)).toBeNull();
  data.set("register", "0");
  expect(buildProfile(Connector.Modbus, data, modbus)).toMatchObject({
    adapterConfig: { host: "meter", port: 502, unitId: 0 },
    mapping: {
      registers: [{ metric: "power", address: 0, dataType: "FLOAT32", function: "INPUT_REGISTER" }],
    },
  });
});
it("never replaces an existing mapping with a single field", () => {
  render(
    <ConnectorSetup
      protocol={Connector.Http}
      source={{ ...draft, mapping: { metrics: { power: "data.power" } } }}
      busy={false}
      save={vi.fn()}
    />,
  );
  expect(screen.queryByRole("button")).toBeNull();
});
