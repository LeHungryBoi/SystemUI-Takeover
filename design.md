# 过渡与手势设计契约（No Pop-in / 精确锚点）

本文定义过渡动画与手势路由的硬性规则。当前已在 `demo/` Web 原型完整实现并通过逐帧浏览器验证；Android 端已接入 Default 开启壳、关闭慢内缩（默认 0.85）、Launcher/App ↔ Recents 四方向空间连续编排和 2×3 网格，以及底部二段上滑识别器、纯矢量手势墨迹箭头和边缘长滑（Back / kill / background），均在 API 36 模拟器（`takeover_api36`）经真实触摸注入验证。Android 侧边未达长滑阈值的松手派发系统 `back`（侧边轻点/竖向滚动透传底层应用，显式绑定非 Back 的侧边动作优先）。以上二段/边缘接管受 `takeover_gesture_mode_enabled` 门控：由屏幕边缘悬浮球点按切换（ON 青色 / OFF 灰色，不切换桌面），ON 时 `GestureZoneOverlayController` 显示侧边热区、底部热区与二段阈值线，OFF 时全部隐藏并交还原生手势。桌面本身为 Demo 风 4 列正常桌面（上滑打开 App Drawer，不再上滑进 Recents），页数与壁纸校准解耦。

## 1. 禁止 Pop-in（总铁律）

- 任何导航切换不得出现：先消失旧界面露出桌面、停顿后再播动画；不得瞬间替换图层、透明度或缩放；不得把窗口落到非当前图标的位置再跳回。
- 交接必须在**同一个同步帧**内完成：先画好新层第 0 帧（或末帧）→ 同帧切换底层可见性 → 隐藏旧层。禁止两帧之间出现“两层都没有”或“两层都画”的空隙/重影。
- 动画起始值一律取**当前实时状态**（如当前 `layerHome` scale、当前幕布透明度、卡片当前 `_enterP`），不得从固定值硬起跳；目标页/桌面缩放结束时精确回到 `1`（无残留 `transform`）。
- 不允许依赖“播放中途的临时 DOM 状态”猜测逻辑状态；中断恢复只恢复当前 `state.mode` 对应的稳定图层。

## 2. App ↔ Home 精确图标锚点与分层壳

- **量取矩形**：必须使用不受 `:hover`、父层 `scale` 影响的布局坐标；若祖先为 `display:none`（如 App 打开时桌面隐藏），在同一 JS 帧内临时恢复布局量取并还原。禁止用 `getBoundingClientRect` 量取 hover 缩放中的图标。hover 反馈只用颜色/亮度，不做 `transform: scale`。
- **首帧即图标**：外壳 `t=0` 的 `left/top/width/height/borderRadius/底色/前景 glyph 尺寸(62%)/无额外投影` 与真图标完全一致。绘制外壳第 0 帧的同帧把源图标设为 `visibility:hidden`（保留布局占位与 label），杜绝下面还留着真图标造成的双影。
- **轴展开 + 分层裁剪**：外壳宽高沿 X/Y 从图标矩形连续扩到全屏（圆角 `iconW/2` → 屏幕圆角，圆角过渡不改变外壳裁剪边界）；内层 App/快照保持全屏宽高比等比慢扩（`demo_inner_start_scale` 默认 0.66），始终被外壳圆角边界裁切。
- **顺序交叉淡化不叠画**（禁止 logo 压在 App 文字上看起来像“又开了一个窗口”）：
  - 打开：logo 在 `t ∈ [0.12, 0.30]` 淡出至 0 → 有快照时快照 `t ∈ [0.30, 0.48]` 淡入、无快照时直接 `live` 淡入（`[0.30, 0.72]`）→ live 在 `[0.56, 0.88]` 接管。
  - 关闭（Demo 现行内层慢速 zoom 方案）：**外层边框收缩几何与速度不变**（`smoothRamp(1-t)`），**内层 App 图像以更慢速率 zoom out**（`innerScale` 从 1 仅降到 `demo_close_inner_scale` 默认 `0.85`、延迟曲线 `smoothRamp((t-0.04)/0.96)`，中心与外壳中心对齐，任何时刻 `innerW ≥ shellW` 不露底），使收缩过程中壳内呈现放大裁切的 App 画面而不是同步缩成微缩整屏；App 图像保持不透明缩放至 `t ∈ [0.54, 0.82]` 才淡入图标底色，logo 在 `[0.82, 1.0]` 淡入收拢（顺序不叠画）。`demo_close_inner_scale` 滑块范围 `0.5–1.0`（越接近 1 图像缩放越慢）。确认手感后再把该参数回移植到 Kotlin `AppShellMorph`。
- **末帧即图标**：关闭最后一帧外壳矩形与真图标矩形误差 < 1px，`fgAlpha=1`、`iconBgAlpha=1`、`liveAlpha=0`；在同一同步帧恢复源图标可见、桌面 scale 归 1、隐藏外壳。占位锚点关闭则在 `t ∈ [0.78, 1.0]` 末段平滑溶解（`dissolveAtEnd`），禁止假图标交接后突然跳没。

## 3. 可调时长与逐帧审视接口（供逐帧审视）

- **逐帧拖动与命令接口（Web Demo 必须提供）**：每条过渡/手势统一由 `timelines.js` 的 `{ prepare, frame(p), commit }` 描述，`frame(p)` 对捕获常量是纯渲染（可任意顺序来回 seek 不漂移），实时播放与进度条共用同一 `frame(p)`。手机下方提供场景下拉框、进度滑块（0.1% 精度）、`±1%` 步进与播放/暂停；脚本接口 `window.TD.demoCtl`：
  - `list()` → 全部场景 `{ id, group, label }`（15 个，含开/关 App、离屏两种关闭、四方向 Recents、左右 Back/长滑墨迹、两段底部组合手势）。
  - `seek(id, p)`（`p ∈ [0,1]` 同步画到精确进度并暂停）、`play(id?, p?)`、`pause()`、`toggle()`、`step(±0.01)`、`state()`。
- **Back 箭头方向**：普通返回 Back 的边缘箭头必须指向**手指滑动方向**（左边缘向内拖 → 箭头朝右 `>`，右边缘向内拖 → 箭头朝左 `<`），禁止指向回屏幕边缘。过阈值 `kill` 变 X 火花，`background` 变同向双层箭头 `»` / `«`。

- `app_transition_duration_ms`：范围 **120–8000 ms**（默认 380 ms，步进 20），Web 设置与 Android 设置/后端 clamp（`120L..8000L`）一致。所有开关壳、卡片展开、Recents 四方向动画均使用此时长；`0.3× 慢动作` 可叠加。桌面横滑翻页吸附用固定 320 ms（只乘慢动作倍率，不受 8 秒设置拖累）。

## 4. Launcher / App ↔ Recents 四方向连续动画

壁纸层（`#wallpaper`）固定不动；禁止裸调 `showHome()` / `showRecents()` 作为进出过渡。

| 方向 | 正向运动 | 反向 / 空间反序要求 |
|---|---|---|
| Launcher → Recent | 桌面内容 scale 退后（`1 → 0.94`），幕布 alpha `0 → 0.72`、模糊渐增，卡片由低位 `translateY/scale` 错峰推进浮现 | Recent → Launcher 严格反序：卡片收拢退回、幕布淡出，桌面从当前 scale 平滑回到 `1` |
| Recent → Launcher | 同上反序；禁止只淡出 Recents 后静态显示桌面 | 必须回到桌面 scale=1 且无跳变 |
| App → Recent | 当前 App 窗口作为连续外轮廓缩进其对应卡片的 `.rc-preview` 矩形（全程 `liveAlpha=1`、宽铺满壳并裁切底边，与卡片预览像素一致；四角圆角分别插值到上 0 / 下 19px）；同时幕布加深、其它卡片在周围浮现、桌面退后。首帧画完后同帧隐藏原 App 层，不在动画前预显完整 Recents | Recent → App（点卡片）：选中卡片预览**原地**从卡片矩形连续放大到全屏（内容即卡片预览内容，无需经过图标交叉淡化），幕布和其它卡片在它下面平滑淡出。全程 `layerRecents` 保持显示直到全屏交接完成，`state.mode` 直接从 `recents → app`，**绝不经过 `home`** |

## 5. 手势路由规则

| 当前场景 | 手势 | 结果（必须带上述对应动画） |
|---|---|---|
| App 内 | 底部短上滑（12px ≤ 位移 < 二段阈值） | App → Recent：窗口缩进对应卡片，箭头束收束飞向卡片图标 |
| App 内 | 底部短点底部横条 | Default 壳收拢回 Home（走图标锚点规则） |
| App 内 | 底部二段长上滑（≥ `recents_arrow_trigger_height_percent`，绿箭叠翼） | 收墨后回 Home（Default 壳收拢动画） |
| 桌面（Launcher） | 底部短上滑 → Launcher → Recent；二段绿箭长滑 → 收墨后回桌面（已在桌面） | 有空间动画地进入最近任务 |
| **Recents 内** | **底部短上滑、二段绿箭长滑、短点底部横条** | **全部关闭最近任务回桌面（Recent → Launcher 动画）**，不重复进入 Recents |
| **桌面（Launcher）** | 左右边缘普通 Back 侧滑 | 无操作（绝不打开最近任务；旧的侧边 `custom_recents` 等绑定额外失效） |
| **Recents 内** | **左右边缘普通 Back 侧滑（未达长滑阈值）** | **拉回桌面（Recent → Launcher 动画）** |
| App 内 | 左右边缘普通 Back 侧滑（未达 `long_swipe_back_threshold_percent`） | 返回上一个打开的应用（backStack 弹出，无历史则关回桌面） |
| 任意场景 | 左右边缘长滑达到阈值 | 执行 `long_swipe_back_action`（`kill` 移除任务并收束消隐，`background` 退后台），一次只触发一次 |

## 6. 桌面多页与图标不在屏上时的 App → Home

- 桌面有 3 页（默认停在索引 1 的中间页），支持空白处左右横滑换页与点击页码点跳页。图标分置三页，Dock 图标常驻所有页可见。
- 只有**当前可见页**的网格图标或**常驻可见的 Dock 图标**是有效锚点；离屏页的图标 bounds 不能当作屏上锚点，翻页未停稳（`pageSettled=false`）时也不取图标锚点。
- 关闭 App 时若其图标不在当前屏（在另一页且不在 Dock），提供两种明确策略（设置项 `demo_offscreen_close_mode`）：
  - **`dissolve`（默认）**：留在当前桌面页，不突然跳页、不飞向屏外坐标；窗口收拢到屏内底部兜底锚点（`fallbackIconAnchor`）并在末段平滑溶解进壁纸。toast 明确告知图标所在页码。
  - **`switch_page`**：关闭过程中桌面轨道从当前页连续滑动到图标所在页（同时桌面 scale 从当前值回到 1），外壳同步收拢到该图标在目标页的精确终点矩形，末帧与源图标同帧交接。
- `demo_icon_anchor_mode = fallback_dock` 时无论图标是否可见都演示兜底锚点 + 末段溶解。
