## Why

Different device names can refer to the same telemetry target. The owner service needs a parameter-based lookup and a write-time guard that preserve account isolation.

## What Changes

- Compare supported connector parameters inside the current account.
- Prevent a second strong match on source creation or connection changes.
- Surface shared endpoints as candidates when the endpoint alone cannot identify a device.
- Scope HSL binding ownership to the account while sharing the public feed across eligible accounts.

## Capabilities

### New Capabilities

- `device-connector-identity`: Locate existing connector targets using provider and protocol parameters.

## Impact

Device service source lookup and mutations, HSL provisioning and delivery, and source API documentation.
