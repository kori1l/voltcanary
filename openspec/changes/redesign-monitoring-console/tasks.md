# Responsive monitoring console

[Queue and completion rules](../README.md#execution) · [Design and test data](design.md)

## 1. Inventory routes and baseline task completion, overflow and visible table space. Review desktop prototypes with the owner before widespread changes.

[Промпт для продолжения проектирования в новом чате](design-handoff.md)

- [x] 1.1 List reachable routes, roles, data sources and visible launch actions. Record screenshots, current task steps and defects by viewport.
- [ ] 1.2 Prototype agent entry, device list, chart detail and group review. Obtain owner feedback on desktop layouts and document navigation, typography, spacing and map placement.

2026-12-29 · [Route inventory, Chrome fixture evidence and proposed decisions](baseline.md) · [Interactive prototype](review.html). Next open item is 1.2, pending owner feedback before section 2.

1.2 · [Desktop Home review and open decisions](design.md#desktop-home-review) · [Б2 с виджетами](http://localhost:3000/first-visit.html?home=templates). Desktop Home review paused at the four-template prototype. The other desktop workflows remain open.

1.2 · [Desktop device comparison](http://localhost:3000/devices-review.html) · [Review notes](design.md#desktop-devices-review). Owner retained all three list views, approved compact navigation and selected Г for the customizable device overview. [Fixed sections and simulator](baseline.md#вкладки-карточки-и-симулятор) are ready for review. Owner selected [detail layout А](design.md#desktop-device-detail-review) with measurements below the chart. Aligned signals are experimental. Default list view and group review remain open. See the [platform UX plan](design.md#план-uxui-всей-платформы).

## 2. Build shared navigation, compact filters, accessible dialogs, tables and chart layout. Include loading, denied, empty and error states.

- [ ] 2.1 Build responsive navigation and shared page layout with workspace and quota context. Verify keyboard focus, back navigation and accessible errors.
- [ ] 2.2 Implement compact filter summaries, reset and retained selection. Test long values, table scrolling, pagination and dialog actions with the mobile keyboard visible.
- [ ] 2.3 Preserve chart labels, units, tooltips and selected time range through resize. Provide usable loading, empty, denied and offline states.

## 3. Deliver agent entry, optional demo, batch review and manual setup with clear company and allowance context.

- [ ] 3.1 Implement demo and own-device choices plus direct manual setup. Test disabled AI, exhausted quota and interrupted connection.
- [ ] 3.2 Integrate the real group preview with row corrections and single confirmation. Test cancellation, partial completion and reload on phone.

## 4. Complete device detail, telemetry, dashboard, alert, delivery, account and support workflows. Evaluate ML and transport routes for inclusion.

- [ ] 4.1 Convert devices, telemetry and dashboard views. Check navigation from a stale device to its source and from a widget back to the correct device.
- [ ] 4.2 Convert rules, recipients, delivery history, account and support screens. Test an authorized direct link from a notification and revoked access.
- [ ] 4.3 Record explicit keep, redesign or disable decisions for ML, transport and optional modules. Cover every exposed route with the same layout checks.

## 5. Verify keyboard, touch, zoom, long localized names, portrait and landscape with browser tests and screenshots. Record task results and update user flows.

- [ ] 5.1 Once all platform forms are ready, adapt them for tablets and review portrait and landscape layouts with the owner.
- [ ] 5.2 Run browser journeys across the fixture matrix and compare before and after evidence. Fix inaccessible controls, hidden values and accidental overflow.
- [ ] 5.3 Run frontend typecheck, tests and build. Document supported tasks, remaining exclusions and owner design decisions.
