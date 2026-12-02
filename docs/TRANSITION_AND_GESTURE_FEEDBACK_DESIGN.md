# Transition and gesture-feedback design contract

This document defines the motion and gesture-feedback language for Takeover. The App ↔ Launcher application-window presets below are now wired into the runtime. The separate Launcher ↔ Recents and App ↔ Recents choreography, plus gesture feedback, remain target contracts until their own runtime paths are connected.

## Implementation status

- **Implemented:** Default, Windows Phone, iPhone, and Classic app-window presets; launcher-icon and cached-task-snapshot preview surfaces; reverse close to a visible icon; curved Home Portal fallback when no visible icon is available.
- **Snapshot fallback:** the snapshot preview is blended only when a cached task snapshot exists. When there is no cached snapshot (for example, a first-ever cold launch), Default still expands from the icon directly into the live app surface.
- **Not yet wired to these presets:** Launcher ↔ Recents and App ↔ Recents route-specific choreography. Those routes are deliberately separate from app-window open/close and are specified later in this document.
- **Not yet implemented:** the animated gesture-recognition overlay and edge long-swipe gesture described below.

## Motion system: presets are not routes

Expose a small number of recognizable animation presets rather than adding a separate selector for every transition:

- **Default** — the preferred continuous, icon-origin transition described below.
- **Windows Phone** — a deliberate tile-based motion language: crisp directional movement, slight perspective, and restrained stagger. It should feel like a spatial surface, not a generic fade.
- **iPhone** — a spring-driven zoom/push language with controlled overshoot and a clean settle.
- **Classic** — retain the existing scale/rotation behavior as the legacy spinning option.

The selected preset controls the shared motion character, timing, easing, and surface treatment. It does not collapse distinct navigation routes into one animation. Preserve route-specific choreography and reverse it on the way back.

## Default app open and close

### Opening an app

1. Start from the actual, visible launcher icon bounds. The app's outer shell begins with the same adaptive-icon mask and a single continuous rounded edge; it must not look like a full-screen bitmap of the icon being stretched.
2. Treat the outer shell and the two adaptive-icon layers as separate pieces of geometry. The background layer expands with the shell into the app window. The foreground/logo is rendered on its own centered square surface and scales uniformly in display space, compensating for the app leash's non-uniform X/Y scale. It may grow slightly, then recede; it must never become a tall or wide distorted logo.
3. When a cached task snapshot exists, reveal it inside the expanding shell, between the background and foreground layers. The foreground fades away over it, and the snapshot then blends into the live app window. If no snapshot exists, the background and foreground blend directly into the live app surface without a blank frame.
4. Keep the shell edge and clipping continuous across the background, snapshot, and live window. Morph the rounded icon boundary smoothly into the full app bounds; do not introduce a second outline, mismatched corner radius, or visible layer seam.
5. Finish with the real app window at full size and full opacity.

Use Android's `AdaptiveIconDrawable` background, foreground, and device mask when available. For legacy icons, render the icon as a centered square layer and preserve its aspect ratio. The full icon must never be stretched as one portrait/landscape image across the app leash.

### Closing an app to its launcher icon

- Reverse the same path and target the app icon's current, visible launcher bounds.
- Never use stale bounds from a page or drawer that is no longer visible.
- If the app icon is not visible on the current launcher page, use a distinct **Home Portal** route: the app surface follows a short curved path toward an in-screen destination near the dock/home-indicator area, then contracts while remaining opaque. This route must not pretend to target an off-screen icon and must not simply fade away.

## Recents transitions are four distinct directions

Treat these routes independently:

### Launcher → Recent

The launcher workspace plane lifts and contracts into depth while the Recents surface advances into the foreground. Page geometry should visibly travel or fold into the Recents composition. The reverse route must unwind that motion back into the launcher.

### Recent → Launcher

Reverse the Launcher → Recent choreography. Do not fade the Recents UI out over a static launcher. The launcher page returns to its original position and scale while the Recents surface travels away.

### App → Recent

This is not Launcher → Recent. The foreground app surface maps into its matching Recent preview/card bounds, while the Recents deck or grid emerges around it. Keep the app surface visually continuous until the snapshot/card has taken over; do not finish with an alpha fade of the app window.

### Recent → App

Reverse the selected card's expansion into the live app window. The chosen card must be the visible origin, and the live window must take over without a blank frame or generic fade.

A route that enters by flying, folding, expanding, or translating must exit with a corresponding spatial reverse. “Fade out” is not an acceptable substitute for the return leg.

## Recents surface and cards

- The first Recent entry may animate. Individual lazy items must not replay their entrance animation when they are first composed during scrolling or when they return to the viewport.
- Scrolling a populated Recents screen should move the already-present cards directly. No delayed per-card fly-in, fade-in, or stagger is triggered by scrolling.
- If a card entrance is used, it is tied to the Recents session/entry event, not to lazy-list composition.
- Display each app's icon and name **above** its snapshot thumbnail. The header remains legible even when the snapshot is dark or busy.
- Cards use a defined material surface: a visible border, a directional rim highlight, and a real drop shadow. The highlight can respond to the card's travel direction or focus state; avoid a flat single-color outline.
- The default material may use restrained frosted/satin glass with a beveled edge. Keep the snapshot itself sharp; do not blur the thumbnail to make the chrome look glassy.
- Dismissal and clear-all animations travel away in the same visual direction as the gesture. A cancelled dismissal reverses back to its original card bounds.

## Gesture recognition feedback

Gesture recognition should have a visual language of its own, drawn before the configured custom action executes.

### Visual style

- Thin white strokes and symbols are the foundation, with partial transparency.
- Use multiple subtle color accents across separate segments or layers rather than one solid color filling the entire indicator.
- Use restrained glow around the active edge and the direction line. A small amount of sci-fi instrumentation is welcome; the indicator must remain readable over both bright and dark wallpapers.
- Prefer vector paths, line work, segmented arcs, ticks, and small state markers. Do not cover the screen with a large opaque panel.

### Recognition states

1. **Edge contact / armed:** touching a configured edge produces a soft white glow at that edge. It signals that the touch was captured.
2. **Tracking:** once movement passes the gesture slop, show a directional arrow/line that follows the recognized direction.
3. **Qualified:** when a gesture crosses a special threshold, morph the symbol to communicate the stronger gesture (for example, a longer arrow, extended trail, or double arrow).
4. **Commit:** for release-confirmed actions, the indicator briefly locks into its qualified state on release, then launches the configured action.
5. **Cancel:** on cancellation or an unqualified release, retract the line/glow toward the touched edge. Do not show a success/commit symbol.

The overlay must reflect the recognizer's current state, not guess based only on the final dispatched action. Its frame updates should be coalesced to display vsync and remain lightweight.

## New gesture: edge long swipe

- Add a distinct long-swipe gesture for the left and right edge zones.
- It is a swipe that starts inside the corresponding edge zone and travels inward across the display. Left-edge movement travels right; right-edge movement travels left.
- Qualification is based on horizontal travel distance as a percentage of the usable display width, not a fixed dp threshold.
- Provide a user setting for the threshold, clamped to **50%–80%**. Use **65%** as the initial default.
- Show the normal directional arrow while tracking. Once the threshold is crossed, visibly transform it into a larger/extended or double-arrow symbol and update the glow/accent to the qualified state.
- Confirm on release so the action cannot fire midway through a long drag. A cancelled gesture never dispatches.
- Keep left-edge and right-edge bindings independent; each edge can have a different configured action.
- Do not reinterpret existing short swipe actions. Long-swipe recognition is an additional gesture with an explicit precedence rule: once qualified, the long swipe wins over the corresponding short swipe on release.

## Gesture action organization

- Keep upstream/built-in actions in their existing section.
- Put user-added/custom actions in a clearly separated section above or below the built-in list, with a distinct but restrained background/accent treatment.
- Do not recolor every option. Only actions that are genuinely user-added and absent from upstream receive the custom treatment.
- Keep text labels alongside icons for action choices so users can tell what each action does.

## Validation expectations

- Test every navigation route in both directions: Launcher ↔ Recent, App ↔ Recent, and App ↔ Launcher.
- Test app close with an icon visible, with the icon on another launcher page, and with no valid icon bounds.
- Test that scrolling Recents does not trigger card entrance animation, including scrolling away and back.
- Test gesture indicator states: edge contact, direction lock, long-swipe threshold crossing, release commit, cancellation, and a release just below threshold.
- Test long-swipe thresholds at 50%, 65%, and 80% of display width on both edges.
- Test that custom action bindings remain independent from upstream action IDs and that settings survive process restart.
