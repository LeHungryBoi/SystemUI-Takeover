# Transition and gesture-feedback design contract

本文定义 Takeover 的动效与手势反馈契约。**Default App 打开/关闭过渡已接入运行时**（外层图标壳 + 内层独立速率交叉淡化）；独立的 Launcher ↔ Recents 路由编排、App ↔ Recents 手势缩放路由、手势识别箭头反馈与边缘长滑仍是目标契约（本轮未改动）。

## 当前实现状态

- **已实现并在模拟器验证（API 36，`takeover_api36`）**：
  - Default 外层图标壳分层引擎：`AppShellMorph.kt`（纯几何与 alpha 时间线）+ `AppShellTransitionEngine.kt`（SurfaceControl 树与复原）+ `TransitionPreviewSurface.fromShellAppIcon`（背景与前景正方形不预裁层）。
  - 外层壳不缩放（单位矩阵），只用 `setPosition` + 反射四参 `setCrop`（`nativeSetCrop` 本地裁剪，传播给子层）+ `setCornerRadius`，圆角从 `icon宽/2` 圆过渡为 `WindowInsets.getRoundedCorner` 屏幕圆角。注意 `setCrop(sc, Rect)` 是 `windowCrop`，不裁剪子层，禁止用于外壳裁剪。
  - 内层从全屏 **66%** 等比起步、按更慢曲线扩到 100% 并被外框裁切；logo 随外框宽度比例同步缩放并淡出。
  - 关闭无真实图标 bounds 时用屏幕内兜底图标锚点 + 末段平滑溶解（`dissolveAtEnd`），不出现假图标交接后跳没；结束时先 reparent 复原 live leash 并隐藏外壳再回调 `finishCallback`。
  - Windows Phone、iPhone、Classic 预设保留原有实现与单元测试契约。
- **Snapshot 回退**：仅在有缓存 `TaskSnapshotCacheStore` 快照时叠加 snapshot 预览；无快照时图标直接与真实 App 窗口交叉淡化，不出现空帧。
- **尚未接入/未实现（本轮明确不做）**：独立的 Launcher ↔ Recents 与 App ↔ Recents 路由专属编排（下方 `Recents transitions are four distinct directions` 一节起仍为目标契约）、动画手势识别反馈 overlay、边缘长滑手势。

## Motion system: presets are not routes

Expose a small number of recognizable animation presets rather than adding a separate selector for every transition:

- **Default** — the layered icon-shell morph described in the previous section (implemented).
- **Windows Phone** — a deliberate tile-based motion language: crisp directional movement, slight perspective, and restrained stagger. It should feel like a spatial surface, not a generic fade.
- **iPhone** — a spring-driven zoom/push language with controlled overshoot and a clean settle.
- **Classic** — retain the existing scale/rotation behavior as the legacy spinning option.

The selected preset controls the shared motion character, timing, easing, and surface treatment. It does not collapse distinct navigation routes into one animation. Preserve route-specific choreography and reverse it on the way back.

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
