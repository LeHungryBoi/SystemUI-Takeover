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
| `app_transition_duration_ms` | `"280"` | `120`–`8000`（步进 20） | `implemented` | 过渡总时长（ms），上限 8000 便于慢放逐帧审视锚点与无跳变；墨迹回收/侧边淡出等辅助时长按 `时长/380` 等比缩放 |
| `app_transition_rotation_degrees` | `"45"` | 旧遗留键（界面不再展示） | `implemented` | Classic 已下线，当前 Default 路径忽略该键 |
| `gestures_enabled` | `"true"` | `"true"` / `"false"` | `deprecated` | 旧版边缘手势拦截开关，已废弃：后端不再读取，仅为旧配置兼容保留，设置页不再展示 |
| `haptic_feedback_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | 手势触觉反馈 |
| `debug_matrix_enabled` | `"false"` | `"true"` / `"false"` | `implemented` | 调试触控区显示 |
| `long_swipe_back_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | 左右屏幕边缘横拉长滑动作开关（同时控制侧边墨迹与接管；关闭时不拦截侧边，原手势逻辑不变） |
| `long_swipe_back_threshold_percent` | `"80"` | `20`–`100`（步进 5） | `implemented` | 长滑横向位移占屏宽百分比阈值；默认 **80%**，未达阈值走系统普通 Back（`back` 动作） |
| `long_swipe_back_action` | `"kill"` | `"kill"` / `"background"` | `implemented` | 达到长滑阈值后的动作：`kill` 移除前台非 Takeover 任务并 `forceStopPackage`（默认），`background` `moveTaskToBack` 退到后台（失败回退 Home） |
| `recents_arrow_feedback_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | 底部两段上滑的矢量箭头绘制与叠层变形反馈（Demo 与 Android 均已接入；关闭时不拦截底部） |
| `recents_arrow_trigger_height_percent` | `"20"` | `10`–`45`（步进 1） | `implemented` | 第二段（回桌面）触发距离占屏高百分比；低于该距离的第一段上滑松手打开最近任务（Recents 前台时回桌面） |
| `takeover_gesture_mode_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | TakeOver 手势接管**唯一**总开关：由常驻通知按钮切换（设置页不再提供重复开关）；开启时拦截底部两段上滑与左右边缘手势并显示热区/阈值叠加层；关闭时不拦截任何手势、热区隐藏并交还原生手势 |
| `gesture_mode_pill_enabled` | `"true"` | `"true"` / `"false"` | `implemented` | 手势接管常驻通知显隐（不改变当前接管状态）：通知显示「已开启/已关闭」并提供「关闭/开启手势接管」按钮，点按由 `GestureModeToggleReceiver` 切换模式 |
| `recents_grid_columns` | `"2"` | `"2"` / `"3"` | `contract` | 网格最近任务列数（默认 2 列） |
| `recents_shape_morph_to_card` | `"true"` | `"true"` / `"false"` | `contract` | 松手后窗口外轮廓连续缩进网格卡片（而非整窗淡出） |
| `recents_show_app_labels` | `"true"` | `"true"` / `"false"` | `contract` | 卡片顶部显示图标和应用名称 |

以下 `demo_` 前缀键**只属于网页 Demo 调参**（用于在网页上调出满意的手感后修改 Kotlin 常量或后端参数），Android 设置页**不写入也不展示**这些键：

| Demo 键 | 默认 | 作用 |
|---|---|---|
| `demo_inner_start_scale` | `0.66` | 打开时内层 App 视图起始宽度占全屏比例（调好后对应 Kotlin `AppShellMorph.INNER_START_SCALE`） |
| `demo_use_snapshot` | `true` | 模拟是否有缓存任务快照参与交叉淡化 |
| `demo_icon_anchor_mode` | `launcher_icon` | 模拟关闭时能否拿到 launcher 上报的真实图标 bounds；`fallback_dock` 展示无真实图标 bounds 时的兜底锚点 + 末段 `dissolveAtEnd` |
| `demo_close_inner_scale` | `0.85`（0.5–1.0） | 关闭时内层 App 图像慢速 zoom 终点比例（Demo 前缀键仅调参用；Android 后端正式读取键为 `app_close_inner_scale`，默认 `0.85`，设置页未新增该项） |
| `demo_offscreen_close_mode` | `dissolve` | 图标不在当前桌面页（在另一页且不在 Dock）时的 App → Home 策略：`dissolve` 当前页收拢末段溶解（不跳页），`switch_page` 平滑滑到图标所在页精确收拢 |
| `long_swipe_demo_show_zones` | `true` | 是否在模拟手机边缘画触控提示条 |

## 3. 交互编排契约

> 无 Pop-in、精确图标锚点、四方向 Recents 动画、Recents 手势路由与离屏图标关闭策略的完整硬性规则见根目录 [`design.md`](../design.md)。Web Demo 全部实现；Android 运行时已实现 Default 开/关慢内缩壳、四方向 Recents 空间编排、2×3 网格，以及底部二段上滑识别器、纯矢量手势墨迹与边缘长滑（API 36 模拟器真实触摸注入验证）。

1. **App 打开（Default）**：首帧外壳与源图标像素一致并同帧隐藏源图标；外层壳半径 `iconW/2` → 系统屏幕圆角沿轴扩开；交叉淡化顺序不叠画（logo `[0.12,0.30]` 淡出 → snapshot `[0.30,0.48]` 淡入 → live `[0.56,0.88]` 接管；无 snapshot 时 live `[0.30,0.72]` 接管）；内层保持全屏宽高比等比放大，被更快扩张的外框边界裁切。
2. **App 关闭（Default）**：外层壳几何路径保持原速收缩，Demo 内层 App 图像以更小速率 zoom out（`innerScale` 从 1 降至 `demo_close_inner_scale` 默认 0.85，中心跟随外壳中心，壳内呈放大裁切）并在 `[0.54,0.82]` 再淡入图标底色、logo `[0.82,1.0]` 收拢；末帧与真图标像素对齐并同帧恢复源图标可见，无“先露桌面/错位再跳回”的 Pop-in。无真实屏上 bounds（图标在其它桌面页）时默认当前页 `fallbackIconAnchor` 收拢并末段溶解，不飞向屏外。
3. **底部两段上滑（Demo 与 Android 均已实现）**：手指在底部手势区向上拖动时**不整体搬动 App 窗口**，纯矢量箭头从手势条实时描绘生长（无方框卡片或文字胶囊 HUD）：
   - **第一段（短上滑）**：出现青色展开的箭头/屋顶形翼，松手进入最近任务（箭头飞向目标卡片图标，当前窗口缩进网格卡片）。
   - **第二段（超过 `recents_arrow_trigger_height_percent`，默认 20% 屏高）**：箭翼收紧并向上叠出两层绿色后翼，确认回到桌面；松手收墨（175ms）后执行 Home 过渡。
4. **边缘长滑与纯矢量反馈**：左右边缘横拉由贴边矢量墨迹表示，不再弹出顶部进度卡。未达阈值显示**指向滑动方向**的 Back 箭头（左边缘拖入箭头朝右 `>`，右边缘拖入箭头朝左 `<`，松手普通 Back）；达到 `long_swipe_back_threshold_percent`（默认 80%）时，`kill` 动作将箭头裂变为红色 **X 与放射火花**（火花随继续内拉绽放），`background` 动作变为同向蓝色双层收纳箭头 `»` / `«`。Android Hook 侧长滑/箭头动作已接入并验证。Android 实现细节：墨迹窗口使用 `TYPE_SYSTEM_ERROR`（`FLAG_NOT_TOUCHABLE`，`fitInsetsTypes=0`；`type=2027` 会被 SurfaceFlinger 从合成中剔除）；底部仅在 `bottom_swipe_up` 属于 `home`/`custom_recents`/`dummy_takeover`/`back`/`none` 时接管；侧边轻点、未过 touchSlop 或竖向滚动透传给底层应用；**侧边在 `long_swipe_back_enabled` 开启时由 Ink 独占，不再让位给旧配置里的侧边自定义绑定**（固定 Back / `kill` / `background`）；未达侧边阈值松手执行 `back`（App 内系统返回、Recents 内回桌面、桌面无操作，不会打开最近任务）。
5. **逐帧命令接口（Demo）**：手机下方有「逐帧审视」控制条（场景下拉框 + 0.1% 进度滑块 + `±1%` 步进 + 播放/暂停），外部脚本也可直接调用 `TD.demoCtl.seek(id, p)` / `play(id, p)` / `pause()` / `list()`，无需模拟鼠标拖拽手势即可把任意过渡停在任意百分比查看。
