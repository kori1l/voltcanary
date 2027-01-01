import { useTranslation } from "react-i18next";
import { formatExpression } from "./expressions";
import { VariableCalculationMode } from "./variableContract";
import type { VariableDraft } from "./variablesApi";

const MAX_VARIABLE_INPUTS = 8;
const MAX_EXPRESSION_CHARACTERS = 2048;
const MAX_ALIAS_CHARACTERS = 32;

export interface VariableInputDraft {
  alias: string;
  path: string;
  sample: number;
}
export interface VariableField {
  path: string;
  key: string;
  label: string;
  unit: string;
}

/** The formula of a variable and the telemetry fields that it reads. */
export function VariableCalculationFields({
  mode,
  scale,
  offset,
  expression,
  savedExpression,
  inputs,
  fields,
  onScale,
  onOffset,
  onExpression,
  onInputs,
}: {
  mode: VariableCalculationMode;
  scale: number;
  offset: number;
  expression: string;
  savedExpression?: VariableDraft["expression"];
  inputs: VariableInputDraft[];
  fields: VariableField[];
  onScale: (scale: number) => void;
  onOffset: (offset: number) => void;
  onExpression: (expression: string) => void;
  onInputs: (inputs: VariableInputDraft[]) => void;
}) {
  const { t } = useTranslation();
  function changeInput(index: number, patch: Partial<VariableInputDraft>) {
    onInputs(inputs.map((entry, i) => (i === index ? { ...entry, ...patch } : entry)));
  }
  return (
    <>
      {mode === VariableCalculationMode.SCALE ? (
        <div className="form-grid">
          <label>
            {t("features.scale")}{" "}
            <input
              type="number"
              step="any"
              value={scale}
              onChange={(event) => onScale(Number(event.target.value))}
            />
          </label>
          <label>
            {t("features.offsetInOutputUnit")}{" "}
            <input
              type="number"
              step="any"
              value={offset}
              onChange={(event) => onOffset(Number(event.target.value))}
            />
          </label>
        </div>
      ) : mode === VariableCalculationMode.EXPRESSION ? (
        <label>
          {t("features.expression")}{" "}
          <input
            value={expression}
            maxLength={MAX_EXPRESSION_CHARACTERS}
            onChange={(event) => onExpression(event.target.value)}
          />
          <small>{t("features.useInputAliasesNumbersAndParentheses")}</small>
        </label>
      ) : (
        <p>
          <code>{savedExpression ? formatExpression(savedExpression) : ""}</code>
        </p>
      )}
      {inputs.map((item, index) => (
        <div className="form-grid-three" key={index}>
          <label>
            {t("features.inputAlias")}{" "}
            <input
              value={item.alias}
              disabled={mode !== VariableCalculationMode.EXPRESSION}
              maxLength={MAX_ALIAS_CHARACTERS}
              onChange={(event) => changeInput(index, { alias: event.target.value })}
            />
          </label>
          <label>
            {t("features.retainedNumericField")}{" "}
            <select
              value={item.path}
              onChange={(event) => changeInput(index, { path: event.target.value })}
            >
              <option value="">{t("features.chooseField")}</option>
              {fields.map((field) => (
                <option key={field.path} value={field.path}>
                  {field.label} · {field.unit || t("features.noUnit")}
                </option>
              ))}
            </select>
          </label>
          <label>
            {t("features.previewInput")}{" "}
            <input
              type="number"
              step="any"
              value={item.sample}
              onChange={(event) => changeInput(index, { sample: Number(event.target.value) })}
            />
          </label>
        </div>
      ))}
      {mode === VariableCalculationMode.EXPRESSION ? (
        <div className="action-row">
          <button
            className="ghost-button"
            type="button"
            disabled={inputs.length >= MAX_VARIABLE_INPUTS}
            onClick={() =>
              onInputs([...inputs, { alias: `x${inputs.length + 1}`, path: "", sample: 0 }])
            }
          >
            {t("features.addInput")}
          </button>
          <button
            className="ghost-button"
            type="button"
            disabled={inputs.length <= 1}
            onClick={() => onInputs(inputs.slice(0, -1))}
          >
            {t("features.removeLastInput")}
          </button>
        </div>
      ) : null}
    </>
  );
}
