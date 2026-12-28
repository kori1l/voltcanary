# Standardize AI chat verification

## Why

Ad hoc prompts and partial reruns have obscured which user journeys passed and
whether a different result came from the input, model, platform or environment.

## What changes

- Establish one versioned live-model acceptance corpus for VoltCanary AI chat.
- Require reproducible campaign evidence, independent outcome checks and stage-level failure reporting.
- Replace ad hoc campaigns as acceptance evidence and register the workflow in the project skill index.

## Impact

Affected capability is assistant chat verification. Qualification runs use the
ordinary product APIs and configured real model. Initial criteria include
conversation-only turns, clarification, authorized context and owner-confirmed
device, source and dashboard outcomes.
