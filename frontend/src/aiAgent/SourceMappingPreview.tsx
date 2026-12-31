import { NativeFieldKind } from "../features/native-data/nativeFieldKind";
import { Trans, useTranslation } from "react-i18next";
import type { AgentPlan } from "./aiAgentApi";

export function sourceMappingExample(action: AgentPlan["actions"][number]) {
  const {
    mappingExample: example,
    conversion,
    fieldId,
    bindingId,
    schemaRevision,
  } = action.parameters;
  if (
    typeof fieldId !== "string" ||
    !fieldId ||
    typeof bindingId !== "string" ||
    !bindingId ||
    typeof schemaRevision !== "number" ||
    !Number.isSafeInteger(schemaRevision) ||
    schemaRevision < 1 ||
    typeof conversion !== "object" ||
    conversion === null ||
    !("method" in conversion) ||
    conversion.method !== "parse_boolean" ||
    !("trueTokens" in conversion) ||
    !tokens(conversion.trueTokens) ||
    !("falseTokens" in conversion) ||
    !tokens(conversion.falseTokens)
  )
    return null;
  if (
    typeof example !== "object" ||
    example === null ||
    !("sample" in example) ||
    typeof example.sample !== "string" ||
    !("literal" in example) ||
    typeof example.literal !== "object" ||
    example.literal === null ||
    !("type" in example.literal) ||
    example.literal.type !== NativeFieldKind.BOOLEAN ||
    !("value" in example.literal) ||
    typeof example.literal.value !== "boolean"
  )
    return null;
  const { trueTokens, falseTokens } = conversion;
  if (
    trueTokens.some((token) => falseTokens.includes(token)) ||
    !(example.literal.value ? trueTokens : falseTokens).includes(example.sample)
  )
    return null;
  return {
    sample: example.sample,
    value: example.literal.value,
    fieldId,
    bindingId,
    schemaRevision,
    trueTokens,
    falseTokens,
  };
}

function tokens(value: unknown): value is string[] {
  return (
    Array.isArray(value) &&
    value.length > 0 &&
    value.length <= 8 &&
    value.every((token) => typeof token === "string" && token.length > 0) &&
    new Set(value).size === value.length
  );
}

export function SourceMappingPreview({ action }: { action: AgentPlan["actions"][number] }) {
  const { t } = useTranslation();
  const example = sourceMappingExample(action);
  if (!example) return <p role="alert">{t("aiAgent.mappingExampleUnavailable")}</p>;
  return (
    <section aria-label={t("aiAgent.mappingPreview")}>
      <dl>
        <dt>{t("aiAgent.sourceBinding")}</dt>
        <dd>
          <Trans
            i18nKey="aiAgent.revision2"
            values={{ value0: example.bindingId, value1: example.schemaRevision }}
            components={{ part0: <code /> }}
          />
        </dd>
        <dt>{t("aiAgent.field")}</dt>
        <dd>
          <code>{example.fieldId}</code>
        </dd>
        <dt>{t("aiAgent.valuesForTrue")}</dt>
        <dd>
          <code>{example.trueTokens.map((token) => JSON.stringify(token)).join(", ")}</code>
        </dd>
        <dt>{t("aiAgent.valuesForFalse")}</dt>
        <dd>
          <code>{example.falseTokens.map((token) => JSON.stringify(token)).join(", ")}</code>
        </dd>
      </dl>
      <p>
        <Trans
          i18nKey="aiAgent.mappingExample2"
          values={{ value0: JSON.stringify(example.sample), value1: String(example.value) }}
          components={{ part0: <code />, part1: <code /> }}
        />
      </p>
    </section>
  );
}
