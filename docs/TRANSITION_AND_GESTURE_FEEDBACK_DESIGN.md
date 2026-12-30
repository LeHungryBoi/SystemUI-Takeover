# Transition and gesture-feedback design contract

本文定义 Takeover 的动效与手势反馈契约。**Default App 打开/关闭过渡、四方向 Launcher/App ↔ Recents 空间连续编排、手势识别墨迹箭头、底部二段上滑识别器与边缘长滑均已接入 Android 运行时**并在 `takeover_api36`（API 36）验证。

## 当前实现状态

- **已实现并在模拟器验证（API 36，`takeover_api36`）**：
  - Default 外层图标壳分层引擎：`AppShellMorph.kt`（纯几何与 alpha 时间线）+ `AppShellTransitionEngine.kt`（SurfaceControl 树与复原）+ `TransitionPreviewSurface.fromShellAppIcon`（背景与前景正方形不预裁层）。
  - 外层壳不缩放（单位矩阵），只用 `setPosition` + 反射四参 `setCrop`（`nativeSetCrop` 本地裁剪，传播给子层）+ `setCornerRadius`，圆角从 `icon宽/2` 圆过渡为 `WindowInsets.getRoundedCorner` 屏幕圆角。注意 `setCrop(sc, Rect)` 是 `windowCrop`，不裁剪子层，禁止用于外壳裁剪。
  - 内层从全屏 **66%** 等比起步、按更慢曲线扩到 100% 并被外框裁切；logo 随外框宽度比例同步缩放并淡出。
  - 关闭慢内缩已对齐 Demo：外框按 `smoothRamp(1 - t)` 收缩，内层以 `closeInnerEndScale`（配置键 `app_close_inner_scale`，默认 `0.85`，clamp `0.5..1`）慢速 zoom 居中于外框，live `[0.54, 0.82]` 淡出、`iconBg` 铺底、logo `[0.82, 1.0]` 淡入；无真实图标 bounds 时用 `fallbackIconAnchor`（`max(36, 0.135w)`，底部上偏 `1.6*side`）+ `dissolveAtEnd` 在 `[0.80, 1.0]` 溶解。
  - 关闭收尾保持 `primaryLeash` 隐藏（`setVisibility(opening)`）避免闪一帧全屏 App；`IRemoteTransitionFinishedCallback` 用 `Parcel` + `FLAG_ONEWAY` 发送，避免 Android 16 非 Binder 线程同步 Binder 调用抛错；`mergeAnimation` 先清理对应活跃动画。每次 `requestStartTransition` 注入独立 `IRemoteTransition` 并在闭包携带 `RemoteRouteHint`，请求时刻绑定 origin，首个 vsync 对齐动画起点；同任务新动画取消旧壳动画。
  - 非 Default 预设（Windows Phone / iPhone / Classic / 旧 `seamless_morph`）暂时从设置模型下线，`AppTransitionPolicy.resolveStyle` 一律解析为 Default；旧底层计算函数暂留但不再由配置触发。
- **手势墨迹与二段/边缘长滑（Demo 与 Android 均已实现）**：`demo/` 用 SVG 描绘；Android 端由 `InkGestureLogic.kt`（纯状态机与折线几何）+ `InkGestureController.kt`（输入流拦截与 `NativeTouchHandoff` 透传）+ `InkOverlayController.kt`（`TYPE_SYSTEM_ERROR` 全屏矢量 View）实现。底部短上滑（< `recents_arrow_trigger_height_percent`，默认 20% 屏高）松手飞向目标卡片图标派发 `custom_recents` 进入最近任务（走 `AppCardTransitionEngine` 缩进目标卡）；超过二段阈值出现绿色双后翼，松手收墨后派发 `home` 回桌面；Recents 前台时任何底部松手回 Home。墨迹收墨/飞卡/侧边淡出与 Recents 路由均按 `app_transition_duration_ms`（默认 280 ms，基准 380 ms 等比缩放）适配任意动画速度；返回桌面保留离开时所在桌面页，不重置到默认页。侧边未达 `long_swipe_back_threshold_percent`（默认 80% 屏宽）显示内指 Back 箭头（左 `>` 右 `<`）松手执行 `back`，达到阈值按 `long_swipe_back_action` 裂变为红色 X+火花（`kill`：removeTask + forceStop）或青色双层箭头 `»`/`«`（`background`：moveTaskToBack，失败回退 Home）。侧边轻点、未过 touchSlop 或竖向滚动经 `NativeTouchHandoff` 交还原生事件流；侧边在 `long_swipe_back_enabled` 开启时始终由 Ink 独占（旧配置里的侧边自定义绑定如 `custom_recents` 不再接管），底部仅在 `bottom_swipe_up` 属于 `home`/`custom_recents`/`dummy_takeover`/`back`/`none` 时接管。桌面 Back 为无操作，Recents 内 Back 回桌面，App 内 Back 走系统返回。
- **Recent → App 卡片原地展开**：`switchToTaskWithBounds` 在点击 rect 缺失时回退到最近上报的卡片预览 bounds 并记录 `RECENTS_CARD` 起点；`AppTransitionHook` 在请求阶段只 peek 起点、动画真正开始时再 consume 并兜底重查注册表（避免被合并/废弃的请求吞掉起点），同时将屏幕坐标换算到 leash 父容器本地坐标。
- **Snapshot 回退**：仅在有缓存 `TaskSnapshotCacheStore` 快照时叠加 snapshot 预览；无快照时图标直接与真实 App 窗口交叉淡化，不出现空帧。
- **四方向 Recents 编排与 2×3 网格（Android 已实现并验证）**：
  - `RecentsMotion.kt` 提供纯曲线，`TakeoverHomeScreen` 用 `tween(durationMs, LinearEasing)` 驱动 `sceneProgress`：Launcher↔Recents 幕布 `0.72*smoothRamp(p)` 在工作区上方、工作区内容缩至 `0.94`、卡片错峰 `26dp / 0.94 / alpha` 浮现与反向收回（BackHandler/底栏/手势动作均走原地反向动画）。
  - `AppCardTransitionEngine.kt` 直接在原 App leash 上做统一缩放 + 本地裁剪 + 圆角（不 reparent、不经图标交叉淡化）：App→Recents 落到目标卡实测预览矩形（目标 taskId 预览 bounds 由 Compose 经 `updateRecentsCardBounds` 实时上报，目标卡固定第 0 位、外层 Recents 不做整体变换、预览常显在 live 下，结束同事务隐藏 App leash）；Recent→App 从点击卡片预览矩形展开到全屏，配合 `cardToAppExitVisual` 退场并在失败时恢复 Recents。
  - 2×3 网格固定 2 列 × 3 等高行（`RecentsGridSpec`），前 6 卡一屏完整显示，行优先左→右上→下；卡片入场只由会话进度驱动，滚动不重播。
- 底部二段/边缘长滑启用时，底部 `home`/`custom_recents`/`dummy_takeover` 的 `swipe_up` 由 `InkGestureController` 优先接管，不再进入旧 `EdgeGestureDetector` / `UnifiedGestureTransitionController` 倾斜 scrub。

## Motion system: Default only for now

- **Default** — the layered icon-shell morph described in the previous section (the only selectable transition style; stored legacy preset values resolve to Default).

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
