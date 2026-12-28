# Takeover 新设置 UI 与手势配置契约

本文档连接 `demo/` 网页交互原型与 Android 端实现（UI 可以只读本文档完成修改，无需读后端代码）。
契约唯一真源在 `demo/js/config-schema.js`；Android 端 schema 定义在 `app/src/main/java/com/wide/takeover/ui/settings/` 中与之对应。

## 1. 存储与同步机制

- 所有配置存入 `SharedPreferences("config")`，值统一为 **String**（使用 `context.putConfig(key, value)` 写入，自动同步到 `/data/system/takeover/hook_config.properties` 并发送配置广播给 `system_server` 内 Hook）。
- 布尔值为 `"true"` / `"false"`，数字为整数字符串，枚举为小写英文标识。
- 设置界面入口为 `MainActivity` → `TakeoverSettingsApp`（自有 Material 3 深色主题，不再使用 `EdgeXApp` / `HomeScreen`）。
- 网格最近任务界面（`TakeoverHomeActivity` / `TakeoverHomeScreen`）保持用户已认可的 2 列 Grid 形态，不在本次视觉重做中改变。

## 2. 配置键契约表

`backend=implemented` 表示 `system_server` 内的 Hook 当前已经读取并生效；`backend=contract` 表示由 Web Demo 先行确定的目标契约，后端 Hook 尚未实现读取。

| SharedPreferences Key | 默认值 | 可选/范围 | backend | 含义 |
|---|---|---|---|---|
| `app_transition_scale_rotate_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | App 开关过渡接管总开关 |
| `app_transition_style` | `"default"` | 当前仅开放 `"default"` | `implemented` | 仅走 Default 外层图标壳分层引擎；旧 `iphone` / `windows_phone` / `classic` / `seamless_morph` 配置值由后端统一解析为 Default |
| `app_transition_duration_ms` | `"380"` | `120`–`1200`（步进 20） | `implemented` | 过渡总时长（ms） |
| `app_transition_rotation_degrees` | `"45"` | 旧遗留键（界面不再展示） | `implemented` | Classic 已下线，当前 Default 路径忽略该键 |
| `gestures_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | 边缘手势拦截总开关 |
| `haptic_feedback_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | 手势触觉反馈 |
| `debug_matrix_enabled` | `"false"` | `"true"` / `"false"` | `implemented` | 调试触控区显示 |
| `long_swipe_back_enabled` | `"true"` | `"true"` / `"false"` | `contract` | 左右屏幕边缘横拉长滑动作开关 |
| `long_swipe_back_threshold_percent` | `"80"` | `20`–`100`（步进 5） | `contract` | 长滑横向位移占屏宽百分比阈值；默认 **80%**，未达阈值走系统普通 Back |
| `long_swipe_back_action` | `"kill"` | `"kill"` / `"background"` | `contract` | 达到长滑阈值后的动作：`kill` 结束前台应用并移除任务（默认），`background` 退到后台 |
| `recents_arrow_feedback_enabled` | `"true"` | `"true"` / `"false"` | `contract` | 底部两段上滑的矢量箭头绘制与叠层变形反馈（Demo 已接入；Android 手势 Hook 待接入） |
| `recents_arrow_trigger_height_percent` | `"20"` | `10`–`45`（步进 1） | `contract` | 第二段（最近任务）触发距离占屏高百分比；低于该距离的第一段上滑松手回桌面 |
| `recents_grid_columns` | `"2"` | `"2"` / `"3"` | `contract` | 网格最近任务列数（默认 2 列） |
| `recents_shape_morph_to_card` | `"true"` | `"true"` / `"false"` | `contract` | 松手后窗口外轮廓连续缩进网格卡片（而非整窗淡出） |
| `recents_show_app_labels` | `"true"` | `"true"` / `"false"` | `contract` | 卡片顶部显示图标和应用名称 |

以下 `demo_` 前缀键**只属于网页 Demo 调参**（用于在网页上调出满意的手感后修改 Kotlin 常量或后端参数），Android 设置页**不写入也不展示**这些键：

| Demo 键 | 默认 | 作用 |
|---|---|---|
| `demo_inner_start_scale` | `0.66` | 打开时内层 App 视图起始宽度占全屏比例（调好后对应 Kotlin `AppShellMorph.INNER_START_SCALE`） |
| `demo_use_snapshot` | `true` | 模拟是否有缓存任务快照参与交叉淡化 |
| `demo_icon_anchor_mode` | `launcher_icon` | 模拟关闭时能否拿到 launcher 上报的真实图标 bounds；`fallback_dock` 展示无真实图标 bounds 时的兜底锚点 + 末段 `dissolveAtEnd` |
| `long_swipe_demo_show_zones` | `true` | 是否在模拟手机边缘画触控提示条 |

## 3. 交互编排契约

1. **App 打开（Default）**：外层壳半径 `iconW/2` → 系统屏幕圆角；logo 与壳同步放大并淡出；缓存 snapshot 在外框内揭示 → 真实 App leash 在外框内交叉淡化接管；内层保持全屏宽高比等比放大，前中期被更快扩张的外框边界裁切。
2. **App 关闭（Default）**：几何路径为打开的空间反序；关闭不挂旧快照层，直接由 live app 交叉淡化进图标底色，logo 在壳中心淡入。有真实图标 bounds 时精确收拢叠到图标上；无真实 bounds 时以 `fallbackIconAnchor` 落点并在 `t ∈ [0.78, 1.0]` 溶解占位图标。
3. **底部两段上滑（Demo 已实现，Android 后端契约）**：手指在底部手势区向上拖动时**不整体搬动 App 窗口**，纯矢量 SVG 箭头从手势条实时描绘生长（无方框卡片或文字胶囊 HUD）：
   - **第一段（短上滑）**：出现青色展开的箭头/屋顶形翼，松手回桌面（收墨后走 Default 关回图标过渡）。
   - **第二段（超过 `recents_arrow_trigger_height_percent`，默认 20% 屏高）**：箭翼收紧并向上叠出两层绿色后翼，确认进入最近任务；松手时整组箭头收束飞向目标卡片图标，当前窗口作为连续外轮廓缩进网格卡片。
4. **边缘长滑与纯矢量反馈**：左右边缘横拉由贴边矢量墨迹表示，不再弹出顶部进度卡。未达阈值显示指回屏幕边缘的回勾箭头（松手普通 Back）；达到 `long_swipe_back_threshold_percent`（默认 80%）时，`kill` 动作将回勾裂变为红色 **X 与放射火花**（火花随继续内拉绽放），`background` 动作变为蓝色双层收纳箭头。Android Hook 侧长滑/箭头动作仍为 `contract` 待接入。
