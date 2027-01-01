import { useEffect, type DependencyList, type EffectCallback } from "react";

/**
 * An effect that also restarts when a deliberate trigger changes, such as a retry counter or
 * the identity whose state it resets. The effect does not read its triggers. Everything it does
 * read belongs in `dependencies`, which Biome checks through the `hooks` option in biome.json.
 * Keep the number of triggers constant between renders.
 */
export function useTriggeredEffect(
  triggers: DependencyList,
  dependencies: DependencyList,
  effect: EffectCallback,
) {
  // biome-ignore lint/correctness/useExhaustiveDependencies: Biome checks the caller's list at the call site.
  useEffect(effect, [...triggers, ...dependencies]);
}
