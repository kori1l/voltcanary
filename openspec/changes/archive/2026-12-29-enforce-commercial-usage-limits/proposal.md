# Trial and contract limits

## Why

Provider spending and connected load must be bounded before onboarding external users.

## What Changes

- Every creation path will enforce the selected account's agreement and reject over-limit batches before mutation.
- The platform will meter user turns independently of bounded provider calls and prevent duplicate charges.
- Trial consumption will be bounded and trial cleanup scoped to expired trial data.

## Impact

Connect account ownership, device admission, assistant execution and simulator controls to a common entitlement decision. See [launch dependencies](../../README.md#commercial-launch).
