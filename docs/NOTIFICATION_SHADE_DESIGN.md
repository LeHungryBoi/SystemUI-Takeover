# Notification Shade & Quick Settings Takeover — Design Contract

This document is the source of truth for the custom shade's behavior. Update it when the intended behavior changes; implementation tasks should reference the relevant sections rather than paraphrasing the entire feature.

## Product intent

Takeover owns a coherent system surface spanning the launcher, app transitions, recents, notifications, and Quick Settings. The shade is not a reskinned launcher page and not the existing anchored Quick Settings popup.

The visual reference is the device's current shade: dark, compact, rounded notification cards, circular QS tiles, strong active/inactive contrast, and clear grouping. This is a behavior/layout reference, not a requirement to copy OEM colors or assets.

## Entry points

Register three independent actions in the existing gesture/action picker:

- `takeover_shade`: open notifications + compact QS.
- `takeover_notifications`: open notifications only.
- `takeover_quick_settings`: open expanded QS only.

Do not change the semantics of existing `quick_settings_panel` (the anchored custom popup) or `quick_settings` (the native OS panel action).

## Combined shade

- The notification area occupies the upper/main portion of the screen.
- A compact Quick Settings panel is anchored to the bottom edge, visually layered above the notification area.
- Compact QS shows a small curated set of frequently used tiles.
- A downward swipe on the QS panel expands it to the full-height QS surface.
- An upward swipe collapses it back to compact mode.
- Expansion is an in-place, interruptible animation. The launcher/home wallpaper is not rescaled or moved by this panel.
- The status/navigation inset handling must be correct in gesture and three-button navigation modes, including display cutouts.
- Back dismisses the custom shade. Tapping outside may dismiss only if it does not conflict with the gesture that opened the shade.

## Notifications-only mode

- Shows the same notification list and grouping as the combined mode, but no QS panel.
- Supports opening notifications, dismissing one notification, and clearing all clearable notifications.
- Ongoing/non-clearable notifications must not expose a misleading dismiss affordance.
- Empty state is intentional and should not show a fake placeholder card.

## Quick-Settings-only mode

- Opens directly in expanded mode.
- Back/outside-dismiss behavior matches the combined shade.
- Tile grid and brightness control use the same component and state model as the combined shade.

## Notification behavior contract

- The existing NotificationListenerService is the authoritative source.
- Render only active notifications visible to the current user/profile and preserve user/profile boundaries.
- A notification tap sends its original content PendingIntent; never launch the app by package name as a substitute.
- Notification action buttons send their original action PendingIntents.
- Dismissal uses NotificationListenerService cancellation APIs and then waits for the listener callback to update the list.
- Respect group summaries/children, ongoing state, clearability, ranking, and privacy/redaction. Do not flatten a group into duplicate cards.
- The first visual pass may use app icon, app label, title, body, and relative timestamp. Rich RemoteViews, messaging/media layouts, bubbles, inline replies, full-screen intents, and work-profile redaction are explicit follow-up milestones, not silently simulated.

## Quick Settings behavior contract

- Tile UI is data-driven. Each tile declares: stable key, label/icon, state reader, operation, availability, and privilege requirements.
- Tile state always comes from the system after an operation. Never flip the UI optimistically and assume success.
- If a toggle is unavailable on the current Android/OEM build, show it disabled or omit it; do not show a nonfunctional tile.
- Reuse QuickSettingsController and SystemQuickSettingsIconResolver where their existing implementation is valid.
- Use standard Android APIs where they actually permit the operation. Use the system_server/privileged adapter for system-only toggles. Do not invent a runtime permission prompt for signature/privileged permissions.
- Bypass Charging is intentionally excluded. It is OEM-specific and has no portable Android API.

## Lifecycle and integration

- The shade is a single active system surface. Opening another takeover surface must dismiss or hand off from the current one deterministically.
- Gesture dispatch is the entry point; the UI must not independently install input hooks.
- Keep the old anchored QS popup available as its own action.
- Do not introduce a second NotificationListenerService.
- Keep SystemUI-specific interception separate from the rendering layer and guard it by API level/build fingerprint.

## Definition of done

1. All three actions appear in both action-selection UIs and persist as stable action codes.
2. The three modes open the correct layout and can be dismissed without leaving a transparent/touch-blocking window.
3. Notifications update live; tap, action, dismiss-one, and clear-all work through the original notification APIs.
4. Compact QS expands on downward swipe; expanded QS collapses on upward swipe.
5. Tile state refreshes from the framework and unsupported controls are visibly unavailable.
6. Existing launcher, recents, app transitions, native QS action, and anchored QS popup remain unchanged.
7. Android 16/API 36 and Android 17/API 37 builds compile. Device validation records any OEM-specific unsupported controls.
