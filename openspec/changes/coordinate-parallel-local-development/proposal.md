## Why

Linked worktrees share host ports and the Compose project. Concurrent smoke tests can restart each other's services or accept evidence from another branch.

## What Changes

Serialize local stack access, isolate candidate volumes, provide an offline design server and document worktree handoffs.

## Impact

Local scripts, development server, operator guidance and agent workflows. No production API change.
