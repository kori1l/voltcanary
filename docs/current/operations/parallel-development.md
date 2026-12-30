# Parallel local development

Use one linked Git worktree per writing chat. Check `git worktree list`, `git status -sb` and the current [queue](../../../openspec/changes/README.md). Start from a common committed base. For example, from main run `git worktree add ../voltcanary-ui -b work/console-redesign main` once. Run `npm.cmd ci` in each root and separately in each required frontend. Keep credentials and local dependencies outside Git. Do not copy a live .env to a test project.

[Ready-to-use chat prompts](parallel-prompts.md) assign UI, onboarding, outcome checks, planning, launch evidence and integration. One writer owns each tasks file. Narrow shared-class changes to a single writer. Hand off a commit, touched contracts, tests, remaining gates and next task. Merge reviewed commits in the integration worktree and refresh dependent branches at agreed boundaries. Do not infer final acceptance from unit tests.

## Design server

From frontend run `npm.cmd run dev:design` on localhost port 3002. Use [pump](http://localhost:3002/pump-review.html), [onboarding](http://localhost:3002/onboarding-review.html) and [inventory](http://localhost:3002/devices-review.html?view=split) with local examples. Inventory includes active and offline pumps, a sample alert, synthetic power history, search, selection and empty, denied and error scenes. Detail links open the split view. Native screens, live maps and production login need the live server. No design fixture proves an owner write. The offline server confines connections to itself.

For real workflows run `npm.cmd run dev:live` separately on [localhost port 3003](http://localhost:3003). Its development proxy forwards /__review_api to localhost port 8080. Use a dedicated account. Read-only exploration may be interrupted by restarts. For shared mutations, hold an outer lease for the browser session, for example via `python scripts/docker_lease.py run --purpose browser -- pwsh -NoProfile` from the stack owner root. Exit that shell after cleanup. Only use a live stack for evidence about its actual build. Both ports are strict. Keep 3000 for Compose.

## Shared stack

Requirements include Python 3.10+ on PATH, Git, Docker Compose v2 and the same OS user. Run from the checkout root. Direct smoke entrypoints acquire automatically. For custom steps wrap the complete synchronous command including preparation and cleanup.

```powershell
python scripts/docker_lease.py status
$env:VC_DOCKER_WAIT_SECONDS = '600'
python scripts/docker_lease.py run --purpose check-stack -- docker compose ps
python scripts/docker_lease.py run --purpose ml -- powershell -NoProfile -ExecutionPolicy Bypass -File scripts/ml-failure-prediction-docker-smoke.ps1 -StartStack
```

Status probes the OS lock. Busy status and CLI wait timeout return 75. Default wait is 1800 seconds, zero fails immediately. Retry later or continue offline tests. There is no FIFO guarantee. Children inherit a private lease token. Never copy the token, detach a worker or start unrelated parallel tests in the same lease. Guarded PowerShell scripts use a Python helper with a pipe closed in finally. OS process termination releases its lock. Raw Docker, other OS users, unrelated clones with old scripts and external clients can bypass this cooperative boundary. Check active processes before recovery. Do not delete shared.lock.

State lives in %LOCALAPPDATA%/VoltCanary/docker or ~/.local/share/VoltCanary/docker. Owner and history contain checkout, commit, dirty flag, project, PID, time and purpose. Keep purpose free of secrets. VC_RUN_DIR points to a fresh artifacts/parallel directory with checkout.json. Use unique output arguments for each evidence file, as legacy scripts can keep their default filenames. For shared runs the commit identifies the caller only. Inspect active overlays, health and build before using results. Foreign working directories are refused. Fixed-port and load tests require exclusive access and a quiet machine for measurements. Isolated random-port Testcontainers and normal builds can run independently.

## Testing a committed candidate

For a separate worktree use a clean commit. Reserve the shared ports. Run a command that waits for the application endpoints it needs. The following example uses the ML smoke readiness checks.

```powershell
python scripts/docker_lease.py candidate --purpose ml -- powershell -ExecutionPolicy Bypass -File scripts/ml-failure-prediction-docker-smoke.ps1 -CiMode
```

This creates a unique Compose project with fresh volumes and the checkout's base compose file. It refuses an active voltcanary stack by default. Only during an agreed outage add `--pause-shared` before the separator. The coordinator records running container IDs, pauses those containers and starts them again in cleanup. No extra overlays are imported. Provision local test configuration and verify required ports, provider restrictions and quotas before use. The coordinator waits for Gateway health. Each scenario must still wait for its domain services. Do not edit the checkout during qualification.

After a hard kill, inspect artifacts/parallel/*/resume.json and Docker state. Verify the exact candidate project and previous IDs. Under the lease from the main checkout, bring down only the recorded candidate project, then start only prior IDs that remain stopped. Verify health. Candidate volumes are retained for diagnosis. Remove only reviewed disposable volumes when no longer needed. Never prune the host. Keep failed evidence. A changed checkout, failed restoration or missing readiness invalidates acceptance.

## Checks

Run `npm.cmd run quality-tools:test` and `npm.cmd run structure:check`. The latter scans script entrypoints for missing guards. Use the standard frontend checks and exercise the design examples with the Gateway unavailable. Shared test results require the integrated revision and separate authorization for any external effects.
