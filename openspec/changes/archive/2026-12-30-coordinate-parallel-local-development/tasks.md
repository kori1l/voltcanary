## 1. Local parallel development

- [x] 1.1 Implement shared lease, metadata, nested calls, timeouts, checkout fence and candidate isolation.
- [x] 1.2 Guard smoke entrypoints and check new scripts.
- [x] 1.3 Provide autonomous UI and opt-in proxy.
- [x] 1.4 Document handoffs, prepare worktrees and prompts, verify concurrency, frontend and repository checks.

2026-12-31 Windows local evidence for 1.1-1.4 at 08345880 and 78dfc1ff.
Four lease tests and 15 Node quality tests passed. A second worktree returned 75
while busy, a waiter proceeded after release, and PowerShell nested Python
without deadlock. Foreign checkout and automatic pause refused. Two disposable
nginx projects exercised pause, Gateway probe, command, down and exact ID restart.
The running 18-container platform remained online. The full app candidate config
was checked without switching it or running domain campaigns.
All PowerShell scripts parsed and Python compileall passed. Frontend typecheck,
859 tests and build passed, plus a focused 19-test API rerun and review module
typecheck. In-app browser on 3002 showed 20 pumps, one offline result and empty
readings, plus pump and onboarding prototypes. Port 3003 health returned 200
for its own origin and 404 for a different origin. Six named worktrees have local
OpenSpec dependencies and all five code worktrees have frontend dependencies.
Repository structure, docs and strict OpenSpec checks passed. No open local tasks.
