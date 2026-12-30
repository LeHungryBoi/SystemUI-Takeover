// 唯一配置契约源：Android 设置 UI 与此 schema 的 key、默认值、选项保持一致。
// storage: SharedPreferences("config") 中全部以 String 存储（见 ConfigStore.kt）。
// backend: "implemented" = 后端 Hook 已读取该 key；"contract" = Demo 定义的目标契约，后端尚未接入。
(function () {
    const TD = (window.TakeoverDemo = window.TakeoverDemo || {});

    TD.sections = [
        { id: "overview", title: "概览", subtitle: "能力状态与快捷入口" },
        { id: "transition", title: "应用过渡", subtitle: "图标壳打开与关闭" },
        { id: "gestures", title: "手势与长滑", subtitle: "上滑反馈、边缘长滑" },
        { id: "recents", title: "最近任务", subtitle: "网格视图与缩放进卡" },
        { id: "system", title: "模块", subtitle: "作用域、快照与维护" },
    ];

    TD.settingsSchema = [
        // ---- 应用过渡 ----
        {
            id: "transition_enabled",
            key: "app_transition_scale_rotate_enabled",
            section: "transition",
            title: "接管 App 打开与关闭动画",
            desc: "开启后由 Default 图标壳分层引擎接管 App 开关过渡",
            type: "switch",
            default: true,
            backend: "implemented",
        },
        {
            id: "transition_style",
            key: "app_transition_style",
            section: "transition",
            title: "过渡风格",
            desc: "当前仅保留 Default 外层图标壳分层过渡，其余风格暂时下线",
            type: "choice",
            default: "default",
            backend: "implemented",
            options: [
                { value: "default", label: "Default" },
            ],
        },
        {
            id: "transition_duration",
            key: "app_transition_duration_ms",
            section: "transition",
            title: "过渡时长",
            desc: "外层壳与交叉淡化总时长（可调至 8 秒逐帧审视锚点与无跳变）",
            type: "slider",
            default: 280,
            min: 120,
            max: 8000,
            step: 20,
            unit: " ms",
            backend: "implemented",
        },
        {
            id: "demo_inner_scale",
            key: "demo_inner_start_scale",
            section: "transition",
            title: "内层起始尺寸比例（Demo 调参）",
            desc: "内层 App 视图初始占全屏宽度比例，外框先行、内层追赶",
            type: "slider",
            default: 0.66,
            min: 0.3,
            max: 0.95,
            step: 0.01,
            unit: "",
            percent: true,
            backend: "contract",
        },
        {
            id: "demo_close_inner_scale",
            key: "demo_close_inner_scale",
            section: "transition",
            title: "关闭时内层 App 图像缩放速率（Demo 调参）",
            desc: "外框按原速收缩时，内部 App 图像在末段缩到的尺寸比例：越接近 100% 图像 zoom 越慢（壳内呈放大裁切），越低图像缩得越多",
            type: "slider",
            default: 0.85,
            min: 0.5,
            max: 1,
            step: 0.01,
            unit: "",
            percent: true,
            backend: "contract",
        },
        {
            id: "demo_snapshot",
            key: "demo_use_snapshot",
            section: "transition",
            title: "模拟有任务快照交叉淡化",
            desc: "开 = 图标 → 快照 → 真实 App；关 = 图标 → 真实 App",
            type: "switch",
            default: true,
            backend: "contract",
        },
        {
            id: "demo_anchor_mode",
            key: "demo_icon_anchor_mode",
            section: "transition",
            title: "模拟关闭时的图标锚点来源",
            desc: "真实图标位置：关回桌面该图标；兜底位置：第三方桌面未上报坐标，用底部占位并末段溶解",
            type: "choice",
            default: "launcher_icon",
            backend: "contract",
            options: [
                { value: "launcher_icon", label: "真实图标位置" },
                { value: "fallback_dock", label: "兜底位置+末段溶解" },
            ],
        },
        {
            id: "demo_offscreen_close_mode",
            key: "demo_offscreen_close_mode",
            section: "transition",
            title: "图标不在当前桌面页时的关闭策略",
            desc: "图标在另一桌面页且不在 Dock 时：当前页收拢溶解（不切页、不飞向屏外），或平滑滑到图标所在页精确收拢",
            type: "choice",
            default: "dissolve",
            backend: "contract",
            options: [
                { value: "dissolve", label: "当前页收拢+溶解" },
                { value: "switch_page", label: "滑到图标页收拢" },
            ],
        },

        // ---- 手势与边缘长滑 ----
        {
            id: "gestures_master",
            key: "gestures_enabled",
            section: "gestures",
            title: "启用边缘手势拦截",
            desc: "对应后端 gestures_enabled 总开关（原边缘触控区拦截能力）",
            type: "switch",
            default: true,
            backend: "implemented",
        },
        {
            id: "long_swipe_enabled",
            key: "long_swipe_back_enabled",
            section: "gestures",
            title: "启用边缘长滑动作",
            desc: "从左右屏幕边缘向内横滑，超过阈值执行所选动作，未达阈值仍执行普通返回",
            type: "switch",
            default: true,
            backend: "contract",
        },
        {
            id: "long_swipe_threshold",
            key: "long_swipe_back_threshold_percent",
            section: "gestures",
            title: "长滑触发阈值",
            desc: "横向滑动距离占屏幕宽度的百分比。默认 80%，避免过半屏就误触",
            type: "slider",
            default: 80,
            min: 20,
            max: 100,
            step: 5,
            unit: "%",
            backend: "contract",
            visibleWhen: (s) => s.long_swipe_back_enabled,
        },
        {
            id: "long_swipe_action",
            key: "long_swipe_back_action",
            section: "gestures",
            title: "长滑达到阈值后的动作",
            desc: "默认杀应用：结束后台进程并从最近任务移除；退到后台则保留任务卡片",
            type: "choice",
            default: "kill",
            backend: "contract",
            visibleWhen: (s) => s.long_swipe_back_enabled,
            options: [
                { value: "kill", label: "关闭应用 (默认)" },
                { value: "background", label: "退到后台" },
            ],
        },
        {
            id: "long_swipe_zone_hint",
            key: "long_swipe_demo_show_zones",
            section: "gestures",
            title: "在 Demo 手机上高亮左右触控边缘",
            desc: "仅预览辅助显示，方便找到边缘起点",
            type: "switch",
            default: true,
            backend: "contract",
        },
        {
            id: "arrow_feedback_enabled",
            key: "recents_arrow_feedback_enabled",
            section: "gestures",
            title: "底部两段上滑与墨迹箭头",
            desc: "短上滑松手回桌面；继续上滑进入第二段，矢量箭头叠出双层翼，松手缩进网格最近任务",
            type: "switch",
            default: true,
            backend: "contract",
        },
        {
            id: "arrow_trigger_height",
            key: "recents_arrow_trigger_height_percent",
            section: "gestures",
            title: "第二段（最近任务）触发距离",
            desc: "上滑距离占屏高比例达到该值时，手势从「回桌面」切换为「最近任务」",
            type: "slider",
            default: 20,
            min: 10,
            max: 45,
            step: 1,
            unit: "% 屏高",
            backend: "contract",
            visibleWhen: (s) => s.recents_arrow_feedback_enabled,
        },
        // ---- 网格最近任务 ----
        {
            id: "recents_columns",
            key: "recents_grid_columns",
            section: "recents",
            title: "网格最近任务列数",
            desc: "卡片网格的列数（默认沿用你喜欢的双列网格）",
            type: "choice",
            default: "2",
            backend: "contract",
            options: [
                { value: "2", label: "2 列" },
                { value: "3", label: "3 列" },
            ],
        },

        // ---- 模块与系统维护 ----
        {
            id: "haptic_feedback",
            key: "haptic_feedback_enabled",
            section: "system",
            title: "手势触觉反馈",
            desc: "手势触发时的振动反馈（对应后端 haptic_feedback_enabled）",
            type: "switch",
            default: true,
            backend: "implemented",
        },
        {
            id: "debug_overlay",
            key: "debug_matrix_enabled",
            section: "system",
            title: "调试触摸区显示",
            desc: "显示边缘触控矩阵调试覆盖层（对应后端 debug_matrix_enabled）",
            type: "switch",
            default: false,
            backend: "implemented",
        },
        {
            id: "recents_shape_morph",
            key: "recents_shape_morph_to_card",
            section: "recents",
            title: "松手后由窗口形状缩进卡片",
            desc: "箭头先动，随后当前窗口保持自身外轮廓连续缩进网格卡片，而非直接整窗透明消失",
            type: "switch",
            default: true,
            backend: "contract",
        },
        {
            id: "recents_show_labels",
            key: "recents_show_app_labels",
            section: "recents",
            title: "显示卡片应用名称",
            desc: "在网格卡片顶部显示图标和名称",
            type: "switch",
            default: true,
            backend: "contract",
        },
    ];

    TD.defaultValues = function () {
        const out = {};
        TD.settingsSchema.forEach((item) => { out[item.key] = item.default; });
        return out;
    };

    // 导出 Android SharedPreferences 字符串格式
    TD.toAndroidStringMap = function (state) {
        const out = {};
        TD.settingsSchema.forEach((item) => {
            if (item.key.indexOf("demo_") === 0 || item.key.indexOf("_demo_") > -1) return;
            const v = state[item.key];
            out[item.key] = item.type === "switch" ? String(!!v) : String(v);
        });
        return out;
    };
})();
