# SAO UI 6.2-beta integration validation (2026-11-11)

Agent-assisted change.

## Scope

Integrate `origin/ui/sao-style-06-front` with the current `main` gameplay baseline while retaining the newer dungeon, event, reward, room-guide and notification behaviour from 6.2-beta.

The integration covers:

- withdraw-readiness and room-event actions in the SAO dungeon window;
- dynamic room-content height before the journal is appended;
- dedicated notice packets in the client journal before optional chat forwarding;
- room-guide observations alongside secret and event observations;
- a settlement timer rendered independently above the action bar;
- compact header controls and a scrollable category rail in narrow windows;
- wrapped admin action rows and stacked small-window form fields;
- display-settings rows sized to leave room for the local-only note and footer;
- unique translation keys and unchanged placeholders/colour codes;
- theme-specific, opt-in visual previews.

No network protocol, save schema, currency, reward eligibility or gameplay authority was changed by this integration.

## Conflict and merge strategy

The UI branch was merged first into `fix/sao-ui-integration`. Git's automatic merge completed without textual conflicts. Mainline feature checks then found integration issues that text merging cannot detect:

1. A successful custom HUD paint returned before the settlement timer.
2. Dedicated notice packets skipped the legacy chat callback that fed the UI journal.
3. The UI branch predated withdraw-readiness and event-claim controls.
4. Two `saodg.ui.room_event` keys could collapse the event status into a label without its arguments.
5. The room painter used a fixed height even though its actual column content varied.
6. Narrow dungeon, admin and display windows had overlapping or clipped controls.

These were fixed on the integration branch. Existing callbacks, enabled state, blockers, confirmations and server commands remain authoritative.

## Automated validation

Run from the repository root:

```powershell
mise exec -- .\gradlew.bat test --tests 'cn.saodg.client.*' --tests '*RoomGuidanceTest'
mise exec -- .\gradlew.bat build -x test
```

The focused JUnit run covers client projection, menu routing, options migration, notification policy, puzzle notice parsing/layout, reward opening, bundled lettering, guide behaviour, language-key uniqueness and small-window layout.

The build compiles main, pack-test and GameTest sources. Optional native integration fixtures remain outside this focused UI run.

## Render previews

The existing isolated client previews were run with `-PuiPreviewTheme=light` or `-PuiPreviewTheme=dark`. Results are written under `build/previews` and are not committed.

Observed in the generated screenshots:

- dungeon room/event pages in dark and light themes, including the 640x480 layout;
- ready and withdraw-readiness states, with a real `UNREADY` request acknowledged by the integrated server;
- reward-chest selection in dark and light themes;
- event and secret notices with the custom HUD;
- the settlement countdown rendered above the action bar while the custom HUD is active;
- admin settings in dark and light themes, including the 640x480 layout;
- display settings before and after the small-window row correction.

The preview fixtures assert that the intended painter is registered, no painter fallback was recorded, visible native actions remain inside the viewport and selected native actions do not overlap.

## Remaining acceptance limits

- These previews are development clients with an integrated server. They do not establish full SAO OATH 0.8 multiplayer acceptance.
- The external SAO interface pack was not part of the isolated preview clients; coexistence remains covered by the painter ownership seam and must be checked in the full pack.
- Real-client scaling, unusual GUI scales, long localized names, every item icon and every host-machine/shadercore combination remain manual visual checks.
- Client and server should be updated from the same build because registries and UI data projections must match.
- The existing quarantined slots and unknown transient assets noted in earlier runtime logs are not cleared by this UI integration.
