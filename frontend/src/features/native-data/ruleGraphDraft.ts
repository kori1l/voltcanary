import { t } from "../../i18n";
import type { PreviewNode } from "./ConfigurableRuleWindowPreview";
import type { Language } from "./nativeDataApi";
import type { NodeSettingsSchema } from "./RuleNodeSettings";
import type { RuleCoverageDraft } from "./RuleSourceCoverage";

export type JsonObject = Record<string, unknown>;
export type DraftNode = {
  key: number;
  id: string;
  method: string;
  /** Port name to the key of the node that feeds it. */
  inputs: Record<string, number>;
  config: string;
};
export type RuleMethod = { ports: string[]; required: string[]; config?: NodeSettingsSchema };
export type RuleMethods = ReadonlyMap<string, RuleMethod>;
export type GraphNode = {
  id: string;
  method: string;
  inputs: Record<string, string>;
  config: JsonObject;
};
type PublishedNode = {
  properties?: {
    method?: { const?: string };
    inputs?: { properties?: JsonObject; required?: string[] };
    config?: NodeSettingsSchema;
  };
};
type PublishedRule = {
  properties?: { nodes?: { items?: { oneOf?: PublishedNode[] } } };
};

/** Published methods that the editor itself has to recognize. All others come from the registry. */
const RuleGraphMethod = {
  READ_STREAM: "read_stream",
  WINDOW_AGGREGATE: "window_aggregate",
  INTERVAL_UNION_WINDOW: "interval_union_window",
  ABSENT_WITHIN: "absent_within",
  ZONE_SESSION: "zone_session",
} as const;
const windowMethods: readonly string[] = [
  RuleGraphMethod.WINDOW_AGGREGATE,
  RuleGraphMethod.INTERVAL_UNION_WINDOW,
];

export const emptyRuleSettings = JSON.stringify(
  {
    ruleId: "",
    revision: 1,
    name: "",
    executionGrantId: "",
    coverage: {},
    decimalPolicy: {},
    timing: {},
  },
  null,
  2,
);

function isObject(value: unknown): value is JsonObject {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

export function readObject(value: string, label: string): JsonObject {
  let parsed: unknown;
  try {
    parsed = JSON.parse(value, (_key, item: unknown) => {
      if (
        typeof item === "number" &&
        (!Number.isFinite(item) || (Number.isInteger(item) && !Number.isSafeInteger(item)))
      ) {
        throw new Error(t("features.aNumberExceedsTheBrowserSSupportedRange"));
      }
      return item;
    });
  } catch (failure) {
    throw new Error(`${label}: ${(failure as Error).message}`);
  }
  if (!isObject(parsed)) throw new Error(t("features.valueMustBeAJsonObject", { value0: label }));
  return parsed;
}

export function publishedRuleMethods(language: Language | null): RuleMethods {
  const rule = language?.registry.$defs.Rule as PublishedRule | undefined;
  return new Map(
    (rule?.properties?.nodes?.items?.oneOf ?? []).flatMap((node) => {
      const method = node.properties?.method?.const;
      const inputs = node.properties?.inputs;
      return method && inputs?.properties
        ? [
            [
              method,
              {
                ports: Object.keys(inputs.properties),
                required: inputs.required ?? [],
                config: node.properties?.config,
              },
            ] as const,
          ]
        : [];
    }),
  );
}

/** Turns editor nodes into the published graph, or names the first field to correct. */
export function buildRuleGraph(nodes: readonly DraftNode[], methods: RuleMethods): GraphNode[] {
  const ids = nodes.map((node) => node.id.trim());
  if (ids.some((id) => !id) || new Set(ids).size !== ids.length)
    throw new Error(t("features.eachNodeNeedsADistinctName"));
  return nodes.map((node) => {
    const method = methods.get(node.method);
    if (!method) throw new Error(t("features.chooseAPublishedMethodForValue", { value0: node.id }));
    const inputs = Object.fromEntries(
      method.ports.flatMap((port) => {
        const from = nodes.find(
          (candidate) => candidate.key === node.inputs[port] && candidate.key !== node.key,
        );
        if (!from && method.required.includes(port))
          throw new Error(
            t("features.chooseAnInputForValueValue", { value0: node.id, value1: port }),
          );
        return from ? [[port, from.id.trim()]] : [];
      }),
    );
    return {
      id: node.id.trim(),
      method: node.method,
      inputs,
      config: readObject(node.config, t("features.settingsForValue", { value0: node.id })),
    };
  });
}

/** Settings of the only source node. The coverage form can describe just one source. */
export function coveredSource(graph: readonly GraphNode[], coverage: RuleCoverageDraft) {
  const sources = graph.filter((node) => node.method === RuleGraphMethod.READ_STREAM);
  if (sources.length !== 1) throw new Error(t("features.chooseOneReadStreamNodeForSourceCoverage"));
  const source = sources[0].config;
  if (
    typeof source.bindingId !== "string" ||
    typeof source.schemaRevision !== "number" ||
    source.schemaRevision < 1
  )
    throw new Error(t("features.setTheSourceBindingIdAndSchemaRevisionOnThe"));
  if (!coverage.proofId || !coverage.from || !coverage.boundary)
    throw new Error(t("features.completeTheSourceCoverageSettings"));
  return source;
}

export function ownerReadSet(account: string, source: JsonObject, coverage: RuleCoverageDraft) {
  return {
    account,
    binding: source.bindingId,
    schemaRevision: source.schemaRevision,
    from: coverage.from,
    boundary: coverage.boundary,
    proofId: coverage.proofId,
    ...(coverage.circles.length ? { circles: coverage.circles } : {}),
  };
}

/** Nodes whose result can be tried on recorded data before activation. */
export function previewableNodes(graph: readonly GraphNode[]): {
  windowNodes: PreviewNode[];
  sessionNodes: PreviewNode[];
} {
  const methodsByNode = new Map(graph.map(({ id, method }) => [id, method]));
  return {
    windowNodes: graph
      .filter((node) => windowMethods.includes(node.method))
      .map(({ id }) => ({ id })),
    sessionNodes: graph
      .filter((node) => node.method === RuleGraphMethod.ABSENT_WITHIN)
      .map(({ id, inputs }) => ({
        id,
        zone: methodsByNode.get(String(inputs.sessions)) === RuleGraphMethod.ZONE_SESSION,
      })),
  };
}

export function circleIds(owners: JsonObject): string[] {
  return Array.isArray(owners.circles)
    ? owners.circles.flatMap((circle: unknown) =>
        isObject(circle) && typeof circle.id === "string" ? [circle.id] : [],
      )
    : [];
}
