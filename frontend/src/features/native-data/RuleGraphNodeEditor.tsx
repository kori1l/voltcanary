import { useTranslation } from "react-i18next";
import { RuleNodeSettings } from "./RuleNodeSettings";
import type { DraftNode, RuleMethods } from "./ruleGraphDraft";

/** One node of the rule graph: its method, the nodes that feed it, and its settings. */
export function RuleGraphNodeEditor({
  node,
  position,
  nodes,
  methods,
  onChange,
  onRemove,
}: {
  node: DraftNode;
  position: number;
  nodes: DraftNode[];
  methods: RuleMethods;
  onChange: (change: Partial<DraftNode>) => void;
  onRemove: () => void;
}) {
  const { t } = useTranslation();
  const method = methods.get(node.method);
  return (
    <fieldset className="native-field">
      <legend>
        {t("features.node")} {node.id.trim() || position}
      </legend>
      <label>
        {t("features.nodeName")}{" "}
        <input
          required
          value={node.id}
          onChange={(event) => onChange({ id: event.target.value })}
        />
      </label>
      <label>
        {t("features.method")}{" "}
        <select
          required
          value={node.method}
          onChange={(event) => {
            const selected = event.target.value;
            const ports = methods.get(selected)?.ports ?? [];
            onChange({
              method: selected,
              inputs: Object.fromEntries(
                Object.entries(node.inputs).filter(([port]) => ports.includes(port)),
              ),
            });
          }}
        >
          <option value="">{t("features.selectMethod")}</option>
          {Array.from(methods.keys(), (name) => (
            <option key={name} value={name}>
              {name.replace(/_/g, " ")}
            </option>
          ))}
        </select>
      </label>
      {method?.ports.map((port) => (
        <label key={port}>
          {t("features.input")} {port.replace(/_/g, " ")}
          <select
            required={method.required.includes(port)}
            value={
              nodes.some((candidate) => candidate.key === node.inputs[port])
                ? node.inputs[port]
                : ""
            }
            onChange={(event) => {
              const inputs = { ...node.inputs };
              if (event.target.value === "") delete inputs[port];
              else inputs[port] = Number(event.target.value);
              onChange({ inputs });
            }}
          >
            <option value="">{t("features.selectInputNode")}</option>
            {nodes
              .filter((candidate) => candidate.key !== node.key)
              .map((candidate) => (
                <option key={candidate.key} value={candidate.key}>
                  {candidate.id.trim() || t("features.unnamedNode")}
                </option>
              ))}
          </select>
        </label>
      ))}
      <RuleNodeSettings
        schema={method?.config}
        json={node.config}
        onChange={(config) => onChange({ config })}
      />
      <button className="ghost-button" type="button" onClick={onRemove}>
        {t("features.removeNode")}
      </button>
    </fieldset>
  );
}
