---
name: voltcanary-ai-chat-verification
description: Use for VoltCanary live-model AI-chat verification, reproducing model failures, comparing configurations and grading assistant conversation, device, source and dashboard outcomes.
---

# VoltCanary AI Chat Verification

Hold the Docker lease across shared fixture setup, execution, readback and cleanup. Preserve the separate account lock and live-run authorization. See [parallel development](../../../docs/current/operations/parallel-development.md).

Start with [the canonical runbook](../../../docs/current/flows/ai-chat-verification.md).
Use its versioned corpus, evidence collection and per-turn criteria. Select cases by ID and label any
single-case diagnosis separately from campaign acceptance. Never substitute a
new conversation prompt for a frozen turn or merge diagnostics into its score.
Write acceptance prompts in the user's own register, including short commands
and realistic dictated follow-ups. Keep implicit scope limits, implementation
terms and preservation assertions in the criteria. Include explicit user
constraints in a prompt only when the case tests the user stating them.

The testing agent executes and grades each case against the runbook. Read owner
inventory before submissions, verify the absence or presence required by the
case, and compare owner readback after each step. Preserve raw exchanges and
each repair. Judge the user outcome independently of model claims. The
structural grader is optional.

Record the packaged build, provider/model, settings, active profile, embeddings
setting and actual calls, exact fixtures, account scope and predeclared limits.
Report what the client selected, what the platform resolved and what OpenAI or
another configured provider actually received. Missing wire evidence stays
inconclusive. Preserve independent owner readback and separate first-pass,
recovered and final outcomes.

For a fix, first reuse the captured response offline where it suffices. Select
the reproducer and controls affected by the change using the runbook's impact
matrix, stop before additional live calls when the planned budget is exhausted,
and reserve the full corpus for broad changes or qualification. Reconcile trace
and ledger for each submission and related confirmation or continuation. Use
the Markdown report to expose every recorded attempt and missing capture.

For planned product changes apply the owning OpenSpec workflow. For Docker
operations follow the local-ops skill. For test-data deletion use the reviewed
inventory and stated scope.
