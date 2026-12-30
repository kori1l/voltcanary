> **If enabled** · [Current queue and completion rules](../README.md#execution)
> Inspect existing DELETE and editor paths before 1.1. Verify owner, If-Match, stale drafts, hidden lists and intact independent assets. Keep 99.1 open until configured bindings are verified. Archive only after all tasks.

Implementation is written. Checkboxes remain open until the deferred verification
is completed; no runtime deletion, tests, typecheck or browser checks were run.

## 1. Implementation
- [ ] 1.1 Add owner-scoped deletion marker, hidden storage reads and DELETE API with draft precondition/audit.
- [ ] 1.2 Add shared management deletion confirmation, error handling and catalogue/navigation refresh.
- [ ] 1.3 Document deletion contract and pending verification.
## 2. Deferred verification
- [ ] 2.1 Run Docker backend/frontend tests, typecheck/build and browser deletion checks when requested.
- [ ] 2.2 Validate and archive after verification passes.

## 99. Configurable-platform contract alignment

- [ ] 99.1 Verify deletion of an authorized dashboard with native/external bindings and rule evidence. Assert that only the dashboard is hidden and that independently owned datasets, connections, spatial features, rules and evidence retain their prior state.
