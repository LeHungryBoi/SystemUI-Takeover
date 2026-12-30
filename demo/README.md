# Takeover UI Demo（网页交互原型）

不依赖任何构建工具或外网资源。直接用浏览器打开即可：

- **离线直接打开**：双击 `demo/index.html`（使用普通 `<script>` 标签，不受 `file://` ES Module 限制）。
- **本地 HTTP 打开**（可选）：在仓库根目录运行 `node demo/serve.js` 后访问 `http://127.0.0.1:8765/demo/`。

## 怎么操作模拟手机（左侧）

鼠标相当于手指，可以直接在手机屏幕上按/滑：

| 操作 | 效果 |
|---|---|
| 点击桌面图标 | 打开 App：外层壳从圆形（`iconW/2` 半径）平滑扩到手机圆角矩形，内层从 66% 等比慢扩；logo 随外框长大淡出，交叉淡化进快照与真实 App |
| 底部短上滑（低于第二段阈值） | 进入最近任务：箭头束飞向卡片图标，App 窗口按外轮廓缩进网格卡片 |
| 短点底部 Home 横条 | 关闭 App 回桌面：矢量箭头下沉收回后，走 Default 壳收缩过渡；兜底锚点模式下末段平滑溶解 |
| 按住底部横条继续上滑（第二段） | **叠层箭头反馈**：矢量箭头随手指描绘生长，超过阈值（默认 20% 屏高）时叠出两层绿色后翼；松手收墨后回桌面 |
| 按住左/右亮蓝边缘向内横拖 | **边缘墨迹反馈**：无顶部 HUD 卡；未达阈值显示指回边缘的回勾箭头（松手 Back），达阈值后 kill 变形为红色 X 与放射火花（退后台则变双层收纳箭头） |

宽屏下页面为无顶栏三栏单屏布局（左：一键触发/慢动作等控制，中：按视口自动缩放的手机，右：紧凑设置面板），整页无需上下滚动。过渡风格仅保留 Default（旧非 Default 选项已隐藏且本地缓存强制归一为 Default）。左侧还有 6 个一键演示按钮和 **`0.3× 慢动作`** 开关。键盘快捷键：`1` 开 App、`2` 关 App、`3` 上滑进网格、`4` 长滑。

## 模块结构（方便单独修改）

| 文件 | 职责 |
|---|---|
| `js/config-schema.js` | **唯一真源**：所有设置项的 key、分组、类型、默认值、范围、文案，以及 `backend` 标签（`implemented` 后端已接入 / `contract` Demo 目标契约） |
| `js/store.js` | 响应式状态 + `localStorage` 持久化，改动实时广播给手机预览和设置面板 |
| `js/morph-math.js` | `AppShellMorph.kt` 的逐行 JS 等价实现（`smoothRamp`、外框曲线、内层曲线、交叉淡化区间） |
| `js/icons.js` / `js/apps-data.js` | 纯内联 SVG 图标与模拟 App 界面（离线零图片请求） |
| `js/phone-scene.js` | 手机 DOM 场景：桌面、最近任务网格（卡片预览用等比 `scale` 渲染完整 App 界面）、外层壳节点与 toast |
| `js/anim-engine.js` | `requestAnimationFrame` 时间线播放器（带 token 防竞态取消）：开关壳动画、其它预设对比、箭头缩进网格、长滑 HUD 与动作 |
| `js/gestures.js` | Pointer Events 手势识别（点按、底部上拖、左右边缘横拉阈值判定） |
| `js/settings-panel.js` | 由 `config-schema.js` 自动生成右侧设置面板（开关/滑块/分段选择），支持导出配置契约 JSON、复制 Android 字符串键值、恢复默认 |
| `css/tokens.css` | 所有颜色、圆角、尺寸变量（改主题只改这一个文件） |
| `css/layout.css` / `phone.css` / `settings.css` | 页面布局、手机内部样式、设置面板样式 |

## 与 Android 实现对齐

- 设置写入统一对应 `SharedPreferences("config")` 的 **String 值**（同 `ConfigStore.kt`）。
- 点击 **导出配置契约 JSON** 或 **复制 Android SharedPreferences 键值** 可得到完整契约文件（`demo/` 导出的文件可直接作为后端默认值/存储映射参考）。
- 键名与后端接入状态详见 `docs/UI_AND_GESTURE_CONTRACT.md`。
