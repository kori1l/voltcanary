import { NATIVE_LANGUAGE_VERSION, NativeDocumentKind } from "./nativeDocumentContract";
import { Trans, useTranslation } from "react-i18next";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { compileConfigurableRule, type RuleCompilation } from "./configurableRuleApi";
import type { Language } from "./nativeDataApi";
import { ConfigurableRuleWindowPreview, type PreviewNode } from "./ConfigurableRuleWindowPreview";
import { ConfigurableRuleActivation } from "./ConfigurableRuleActivation";
import { PreparedRule } from "./PreparedRule";
import { RuleGraphNodeEditor } from "./RuleGraphNodeEditor";
import {
  buildRuleGraph,
  circleIds,
  coveredSource,
  emptyRuleSettings,
  ownerReadSet,
  previewableNodes,
  publishedRuleMethods,
  readObject,
  type DraftNode,
  type JsonObject,
} from "./ruleGraphDraft";
import { me } from "../../auth/authApi";
import { getCurrentDeviceAccount } from "../../devices/devicesApi";
import { readRuleActivation, type RuleActivationRecovery } from "./ruleActivationRecovery";
import { emptyRuleCoverage, RuleSourceCoverage } from "./RuleSourceCoverage";

export function ConfigurableRuleWorkbench({
  language,
  activationOpen,
  onActivationChange,
}: {
  language: Language | null;
  activationOpen: boolean;
  onActivationChange: (active: boolean) => void;
}) {
  const { t } = useTranslation();
  const [spec, setSpec] = useState(emptyRuleSettings);
  const [coverage, setCoverage] = useState(emptyRuleCoverage);
  const [readSet, setReadSet] = useState<string | null>(null);
  const [nodes, setNodes] = useState<DraftNode[]>([]);
  const [terminal, setTerminal] = useState<number | null>(null);
  const [prepared, setPrepared] = useState<{
    compilation: RuleCompilation;
    account: string;
    ruleId: string;
    grantId: string;
    windowNodes: PreviewNode[];
    sessionNodes: PreviewNode[];
    circles: string[];
  } | null>(null);
  const [comparison, setComparison] = useState<RuleCompilation | null>(null);
  const lastPrepared = useRef<{
    account: string;
    ruleId: string;
    compilation: RuleCompilation;
  } | null>(null);
  const compilation = prepared?.compilation;
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [actorId, setActorId] = useState<string | null>(null);
  const [identityError, setIdentityError] = useState<string | null>(null);
  const [recovery, setRecovery] = useState<RuleActivationRecovery | null>(null);
  const sequence = useRef(0);
  const methods = publishedRuleMethods(language);
  const selectedTerminal = nodes.find((node) => node.key === terminal);
  const request = useRef<AbortController | null>(null);
  useEffect(() => () => request.current?.abort(), []);
  useEffect(() => {
    let active = true;
    void me()
      .then((actor) => {
        if (!active) return;
        const saved = readRuleActivation(actor.id);
        setActorId(actor.id);
        setRecovery(saved);
        if (saved) onActivationChange(true);
      })
      .catch((failure) => {
        if (active) setIdentityError((failure as Error).message);
      });
    return () => {
      active = false;
    };
  }, [onActivationChange]);

  function edit(update: () => void) {
    update();
    setPrepared(null);
    setError(null);
  }

  async function prepare(event: FormEvent) {
    event.preventDefault();
    if (busy || activationOpen) return;
    setPrepared(null);
    setError(null);
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    try {
      const metadata = readObject(spec, t("features.ruleSettings"));
      if ("nodes" in metadata || "terminal" in metadata)
        throw new Error(t("features.chooseGraphNodesAndTheOutputNodeInTheEditor"));
      const graph = buildRuleGraph(nodes, methods);
      if (!selectedTerminal) throw new Error(t("features.chooseARuleOutputNode"));
      let owners: JsonObject;
      if (readSet !== null) owners = readObject(readSet, t("features.ownerReadSet"));
      else {
        const source = coveredSource(graph, coverage);
        const account = await getCurrentDeviceAccount(controller.signal);
        if (controller.signal.aborted) return;
        owners = ownerReadSet(account.id, source, coverage);
      }
      const result = await compileConfigurableRule(
        {
          language: NATIVE_LANGUAGE_VERSION,
          kind: NativeDocumentKind.RULE,
          spec: { ...metadata, nodes: graph, terminal: selectedTerminal.id.trim() },
        },
        owners,
        controller.signal,
      );
      if (controller.signal.aborted) return;
      const account = String(owners.account).toLowerCase();
      const ruleId = String(metadata.ruleId).toLowerCase();
      const previous = lastPrepared.current;
      setComparison(
        previous?.account === account && previous.ruleId === ruleId ? previous.compilation : null,
      );
      lastPrepared.current = { account, ruleId, compilation: result };
      setPrepared({
        compilation: result,
        account,
        ruleId,
        grantId: String(metadata.executionGrantId).toLowerCase(),
        ...previewableNodes(graph),
        circles: circleIds(owners),
      });
    } catch (failure) {
      if (!controller.signal.aborted) setError((failure as Error).message);
    } finally {
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  return (
    <section className="panel form-stack" aria-label={t("features.configurableRules")}>
      <h2>{t("features.configurableRules")}</h2>
      <form className="form-stack" onSubmit={(event) => void prepare(event)}>
        <fieldset className="form-stack" disabled={busy || activationOpen}>
          <legend>{t("features.ruleGraph")}</legend>
          {!methods.size ? (
            <p role="status">{t("features.ruleMethodsAreUnavailableFromTheCurrentVclRegistry")}</p>
          ) : null}
          <label>
            {t("features.ruleSettingsJson")}
            <textarea
              rows={6}
              required
              value={spec}
              onChange={(event) => edit(() => setSpec(event.target.value))}
            />
          </label>
          {nodes.map((node, index) => (
            <RuleGraphNodeEditor
              key={node.key}
              node={node}
              position={index + 1}
              nodes={nodes}
              methods={methods}
              onChange={(change) =>
                edit(() =>
                  setNodes((items) =>
                    items.map((item) => (item.key === node.key ? { ...item, ...change } : item)),
                  ),
                )
              }
              onRemove={() =>
                edit(() => {
                  setNodes((items) => items.filter((item) => item.key !== node.key));
                  if (terminal === node.key) setTerminal(null);
                })
              }
            />
          ))}
          <button
            className="ghost-button"
            type="button"
            disabled={!methods.size}
            onClick={() => {
              const key = sequence.current++;
              edit(() =>
                setNodes((items) => [
                  ...items,
                  { key, id: "", method: "", inputs: {}, config: "{}" },
                ]),
              );
            }}
          >
            {t("features.addNode")}
          </button>
          {nodes.length ? (
            <label>
              {t("features.ruleOutput")}{" "}
              <select
                required
                value={terminal ?? ""}
                onChange={(event) => {
                  const value = event.target.value;
                  edit(() => setTerminal(value === "" ? null : Number(value)));
                }}
              >
                <option value="">{t("features.selectOutputNode")}</option>
                {nodes.map((node) => (
                  <option key={node.key} value={node.key}>
                    {node.id.trim() || t("features.unnamedNode")}
                  </option>
                ))}
              </select>
            </label>
          ) : null}
          {readSet === null ? (
            <RuleSourceCoverage
              value={coverage}
              onChange={(next) => edit(() => setCoverage(next))}
            />
          ) : (
            <label>
              {t("features.ownerReadSetJson")}
              <textarea
                rows={5}
                required
                value={readSet}
                onChange={(event) => edit(() => setReadSet(event.target.value))}
              />
            </label>
          )}
          <button
            className="ghost-button"
            type="button"
            onClick={() =>
              edit(() =>
                setReadSet(
                  readSet === null ? JSON.stringify(ownerReadSet("", {}, coverage), null, 2) : null,
                ),
              )
            }
          >
            {readSet === null
              ? t("features.enterAnAdvancedReadSet")
              : t("features.discardJsonEditsAndUseCoverageFields")}
          </button>
          <button type="submit" className="primary-button" disabled={!nodes.length}>
            {t("features.prepareRule")}
          </button>
        </fieldset>
      </form>
      {busy ? (
        <p role="status">{t("features.validatingRuleAgainstCurrentSourcesAndPermissions")}</p>
      ) : null}
      {error ? <p role="alert">{error}</p> : null}
      {compilation ? <PreparedRule compilation={compilation} previous={comparison} /> : null}
      {prepared?.windowNodes.length ? (
        <ConfigurableRuleWindowPreview
          key="window"
          {...prepared}
          kind="window"
          nodes={prepared.windowNodes}
        />
      ) : null}
      {prepared?.sessionNodes.length ? (
        <ConfigurableRuleWindowPreview
          key="session"
          {...prepared}
          kind="session"
          nodes={prepared.sessionNodes}
        />
      ) : null}
      {identityError ? (
        <p role="alert">
          <Trans
            i18nKey="features.activationIdentityCouldNotBeLoaded2"
            values={{ value0: identityError }}
          />
        </p>
      ) : null}
      {actorId && recovery ? (
        <ConfigurableRuleActivation
          {...recovery.context}
          actorId={actorId}
          recovery={recovery}
          onReviewing={onActivationChange}
          onClose={() => setRecovery(null)}
        />
      ) : actorId && prepared ? (
        <ConfigurableRuleActivation
          {...prepared}
          actorId={actorId}
          onReviewing={onActivationChange}
        />
      ) : null}
    </section>
  );
}
