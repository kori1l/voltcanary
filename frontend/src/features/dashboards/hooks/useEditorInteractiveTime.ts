import { useLayoutEffect, useState } from "react";

/** Milliseconds from the loaded definition until the editor is on the screen. */
export function useEditorInteractiveTime(definitionReadyAt?: number) {
  const [interactiveMs, setInteractiveMs] = useState<number | null>(null);
  useLayoutEffect(() => {
    if (definitionReadyAt !== undefined) {
      const end = performance.now();
      setInteractiveMs(end - definitionReadyAt);
      if (typeof performance.measure === "function")
        performance.measure("voltcanary.dashboard.editor-interactive", {
          start: definitionReadyAt,
          end,
        });
    }
  }, [definitionReadyAt]);
  return interactiveMs;
}
