# Suggest device names from inventory

## Why

Users often name similar devices with a consistent pattern that includes the
type, location or a known distinguishing detail. The assistant can use that
pattern to prepare a more useful device name when the user leaves it open.

## What changes

- When preparing an unnamed device, use a bounded sample of relevant existing
  names visible to the user to propose a name in the same style.
- Prefer comparable devices by type and known location. Use the new device's
  own supplied or verified details for the parts that distinguish it.
- Use a generic suggestion when the sample provides no clear convention.
  Honor an explicit name, including a correction before confirmation.
- Show the resulting name in the ordinary creation review.

## Capabilities

- `ai-device-creation` adds a contextual naming suggestion to device preparation.

## Impact

Schedule after [reviewed group onboarding](../deliver-ai-monitoring-onboarding/tasks.md).
Naming is optional for the first hosted release.

Future work affects the AI device creation skill, its authorized inventory reads
and its acceptance scenarios. The existing review and owner-service creation
flow remains the integration point.
