package com.wide.takeover.ui.settings

import android.content.Context
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.getConfigBool
import com.wide.takeover.config.getConfigString
import com.wide.takeover.config.putConfig

/**
 * Schema-driven settings model. Keys and defaults mirror docs/UI_AND_GESTURE_CONTRACT.md
 * and demo/js/config-schema.js. Backend-implemented items take effect immediately; contract
 * items are stored under their target keys and clearly labelled as awaiting backend support.
 */
enum class SettingSection(val label: String, val subtitle: String) {
    OVERVIEW("概览", "能力状态与快捷入口"),
    TRANSITION("应用过渡", "外层图标壳打开与关闭"),
    GESTURES("手势与长滑", "上滑反馈、边缘长滑"),
    RECENTS("最近任务", "网格视图与缩放进卡"),
    SYSTEM("模块", "作用域、配置快照与维护"),
}

enum class SettingType { SWITCH, SLIDER, CHOICE }

data class SettingOption(val value: String, val label: String)

data class SettingSpec(
    val key: String,
    val section: SettingSection,
    val title: String,
    val desc: String,
    val type: SettingType,
    val defaultValue: String,
    val min: Int = 0,
    val max: Int = 100,
    val step: Int = 1,
    val unit: String = "",
    val options: List<SettingOption> = emptyList(),
    val backendImplemented: Boolean = true,
    val visibleWhen: ((Map<String, String>) -> Boolean)? = null,
)

object SettingsSchema {
    val items: List<SettingSpec> = listOf(
        SettingSpec(
            key = AppConfig.APP_TRANSITION_SCALE_ROTATE_ENABLED,
            section = SettingSection.TRANSITION,
            title = "接管 App 打开与关闭动画",
            desc = "开启后由 Default 图标壳分层引擎接管 App 开关过渡",
            type = SettingType.SWITCH,
            defaultValue = "true",
        ),
        SettingSpec(
            key = AppConfig.APP_TRANSITION_STYLE,
            section = SettingSection.TRANSITION,
            title = "过渡风格",
            desc = "Default 为新外层壳动画；其余保留旧版实现便于对比",
            type = SettingType.CHOICE,
            defaultValue = AppConfig.APP_TRANSITION_STYLE_DEFAULT,
            options = listOf(
                SettingOption(AppConfig.APP_TRANSITION_STYLE_DEFAULT, "Default"),
                SettingOption(AppConfig.APP_TRANSITION_STYLE_IPHONE, "iPhone"),
                SettingOption(AppConfig.APP_TRANSITION_STYLE_WINDOWS_PHONE, "Windows"),
                SettingOption(AppConfig.APP_TRANSITION_STYLE_CLASSIC, "Classic"),
            ),
        ),
        SettingSpec(
            key = AppConfig.APP_TRANSITION_DURATION_MS,
            section = SettingSection.TRANSITION,
            title = "过渡时长",
            desc = "外层壳与交叉淡化总时长",
            type = SettingType.SLIDER,
            defaultValue = AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS.toString(),
            min = 120, max = 1200, step = 20, unit = " ms",
        ),
        SettingSpec(
            key = AppConfig.APP_TRANSITION_ROTATION_DEGREES,
            section = SettingSection.TRANSITION,
            title = "Classic 旋转角度",
            desc = "仅在 Classic 风格下生效的旧版旋转角",
            type = SettingType.SLIDER,
            defaultValue = AppConfig.APP_TRANSITION_ROTATION_DEFAULT.toInt().toString(),
            min = 0, max = 720, step = 5, unit = "°",
            visibleWhen = { it[AppConfig.APP_TRANSITION_STYLE] == AppConfig.APP_TRANSITION_STYLE_CLASSIC },
        ),
        SettingSpec(
            key = AppConfig.GESTURES_ENABLED,
            section = SettingSection.GESTURES,
            title = "启用边缘手势拦截",
            desc = "后端边缘触控区拦截总开关（gestures_enabled）",
            type = SettingType.SWITCH,
            defaultValue = "true",
        ),
        SettingSpec(
            key = "long_swipe_back_enabled",
            section = SettingSection.GESTURES,
            title = "启用边缘长滑动作",
            desc = "从左右屏幕边缘向内横滑，超过阈值执行所选动作，未达阈值执行普通返回",
            type = SettingType.SWITCH,
            defaultValue = "true",
            backendImplemented = false,
        ),
        SettingSpec(
            key = "long_swipe_back_threshold_percent",
            section = SettingSection.GESTURES,
            title = "长滑触发阈值",
            desc = "横向滑动距离占屏幕宽度的百分比。默认 80%，避免过半屏就误触",
            type = SettingType.SLIDER,
            defaultValue = "80",
            min = 20, max = 100, step = 5, unit = "%",
            backendImplemented = false,
            visibleWhen = { it["long_swipe_back_enabled"] != "false" },
        ),
        SettingSpec(
            key = "long_swipe_back_action",
            section = SettingSection.GESTURES,
            title = "长滑达到阈值后的动作",
            desc = "默认关闭应用（结束后台进程并移除任务）；也可选择退到后台",
            type = SettingType.CHOICE,
            defaultValue = "kill",
            backendImplemented = false,
            options = listOf(
                SettingOption("kill", "关闭应用 (默认)"),
                SettingOption("background", "退到后台"),
            ),
            visibleWhen = { it["long_swipe_back_enabled"] != "false" },
        ),
        SettingSpec(
            key = "recents_arrow_feedback_enabled",
            section = SettingSection.GESTURES,
            title = "底部上滑先出小箭头",
            desc = "拖动上滑时不搬动整个 App 窗口，只升起小箭头；松手确认后窗口才缩进网格最近任务",
            type = SettingType.SWITCH,
            defaultValue = "true",
            backendImplemented = false,
        ),
        SettingSpec(
            key = "recents_arrow_trigger_height_percent",
            section = SettingSection.GESTURES,
            title = "上滑触发距离（占屏高）",
            desc = "箭头拖动达到该屏高比例即可判定为进入最近任务",
            type = SettingType.SLIDER,
            defaultValue = "20",
            min = 10, max = 45, step = 1, unit = "% 屏高",
            backendImplemented = false,
            visibleWhen = { it["recents_arrow_feedback_enabled"] != "false" },
        ),
        SettingSpec(
            key = "recents_grid_columns",
            section = SettingSection.RECENTS,
            title = "网格最近任务列数",
            desc = "卡片网格的列数（默认 2 列）",
            type = SettingType.CHOICE,
            defaultValue = "2",
            backendImplemented = false,
            options = listOf(
                SettingOption("2", "2 列"),
                SettingOption("3", "3 列"),
            ),
        ),
        SettingSpec(
            key = "recents_shape_morph_to_card",
            section = SettingSection.RECENTS,
            title = "松手后由窗口形状缩进卡片",
            desc = "当前窗口保持自身外轮廓连续缩进网格卡片，而非直接整窗透明消失",
            type = SettingType.SWITCH,
            defaultValue = "true",
            backendImplemented = false,
        ),
        SettingSpec(
            key = "recents_show_app_labels",
            section = SettingSection.RECENTS,
            title = "显示卡片应用名称",
            desc = "在网格卡片顶部显示图标和名称",
            type = SettingType.SWITCH,
            defaultValue = "true",
            backendImplemented = false,
        ),
        SettingSpec(
            key = AppConfig.HAPTIC_FEEDBACK,
            section = SettingSection.SYSTEM,
            title = "手势触觉反馈",
            desc = "手势触发时的振动反馈",
            type = SettingType.SWITCH,
            defaultValue = "true",
        ),
        SettingSpec(
            key = AppConfig.DEBUG_MATRIX,
            section = SettingSection.SYSTEM,
            title = "调试触摸区显示",
            desc = "显示边缘触控矩阵调试覆盖层",
            type = SettingType.SWITCH,
            defaultValue = "false",
        ),
    )
}

fun Context.readSettingsValues(): Map<String, String> = SettingsSchema.items.associate { spec ->
    val v = if (spec.type == SettingType.SWITCH) {
        getConfigBool(spec.key, spec.defaultValue.toBooleanStrictOrNull() ?: true).toString()
    } else {
        getConfigString(spec.key, spec.defaultValue)
    }
    spec.key to v
}

fun Context.writeSettingValue(key: String, value: String) {
    putConfig(key, value)
}
