package com.wide.takeover.ui.settings

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wide.takeover.BuildConfig
import com.wide.takeover.config.ModuleActivationState
import com.wide.takeover.config.broadcastFullConfigSnapshot
import com.wide.takeover.ui.FreezerActivity
import com.wide.takeover.ui.GesturesActivity
import com.wide.takeover.ui.KeysActivity
import com.wide.takeover.ui.LauncherBackupActivity
import com.wide.takeover.ui.TakeoverHomeActivity

@Composable
fun TakeoverSettingsApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var values by remember { mutableStateOf(context.readSettingsValues()) }
    var section by remember { mutableStateOf(SettingSection.TRANSITION) }

    fun change(key: String, value: String) {
        context.writeSettingValue(key, value)
        values = context.readSettingsValues()
    }

    fun openActivity(cls: Class<*>, fallbackMsg: String) {
        runCatching {
            context.startActivity(Intent(context, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Toast.makeText(context, fallbackMsg, Toast.LENGTH_SHORT).show()
        }
    }

    TakeoverTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(TakeoverColors.Bg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp)) {
                Text("Takeover", color = TakeoverColors.Text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Text(
                    "系统界面接管设置 · 全新自有界面（非 EdgeX UI）",
                    color = TakeoverColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingSection.entries.forEach { tab ->
                    val active = tab == section
                    Box(
                        modifier = Modifier
                            .background(
                                if (active) TakeoverColors.AccentSoft else TakeoverColors.Panel,
                                RoundedCornerShape(12.dp),
                            )
                            .border(
                                1.dp,
                                if (active) TakeoverColors.Accent else TakeoverColors.Line,
                                RoundedCornerShape(12.dp),
                            )
                            .clickable { section = tab }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Text(
                            tab.label,
                            color = if (active) TakeoverColors.Accent else TakeoverColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Text(section.label, color = TakeoverColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 3.dp))
                Text(section.subtitle, color = TakeoverColors.TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))

                when (section) {
                    SettingSection.OVERVIEW -> OverviewContent(context, values, ::openActivity) { section = it }
                    else -> {
                        SettingsSchema.items
                            .filter { it.section == section }
                            .filter { it.visibleWhen?.invoke(values) != false }
                            .forEach { spec ->
                                SettingSpecCard(spec = spec, value = values[spec.key] ?: spec.defaultValue) { v ->
                                    change(spec.key, v)
                                }
                            }
                        if (section == SettingSection.SYSTEM) {
                            SystemMaintenance(context, values, ::openActivity)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun OverviewContent(
    context: Context,
    values: Map<String, String>,
    openActivity: (Class<*>, String) -> Unit,
    onSelectSection: (SettingSection) -> Unit,
) {
    val moduleActive = ModuleActivationState.isActive(context)
    val roleManager = context.getSystemService(RoleManager::class.java)
    val isDefaultHome = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && roleManager != null) {
        roleManager.isRoleHeld(RoleManager.ROLE_HOME)
    } else {
        false
    }

    val cards = listOf(
        Triple("模块激活状态", if (moduleActive) "LSPosed 已激活" else "未激活（需在管理器启用）", moduleActive),
        Triple("App 图标壳过渡", if (values["app_transition_scale_rotate_enabled"] == "true") "已启用" else "已关闭", values["app_transition_scale_rotate_enabled"] == "true"),
        Triple("长滑默认契约", "${values["long_swipe_back_threshold_percent"] ?: "80"}%（默认杀应用）", false),
        Triple("桌面接管角色", if (isDefaultHome) "当前默认桌面" else "未设为默认桌面（保留 Octopi）", isDefaultHome),
    )
    cards.chunked(2).forEach { rowItems ->
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rowItems.forEach { (k, v, good) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 8.dp)
                        .background(TakeoverColors.Card, RoundedCornerShape(14.dp))
                        .border(1.dp, TakeoverColors.Line, RoundedCornerShape(14.dp))
                        .padding(13.dp),
                ) {
                    Text(k, color = TakeoverColors.TextMuted, fontSize = 11.sp)
                    Text(
                        v,
                        color = if (good) TakeoverColors.Ok else TakeoverColors.Text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }
            if (rowItems.size == 1) Spacer(modifier = Modifier.weight(1f))
        }
    }

    Spacer(Modifier.height(8.dp))
    Text("常用入口", color = TakeoverColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
    SettingsLinkRow("应用过渡参数", "调整 Default 图标壳动画时长、风格与开关") { onSelectSection(SettingSection.TRANSITION) }
    SettingsLinkRow("手势与边缘长滑", "阈值（默认 80%）与动作、上滑箭头反馈") { onSelectSection(SettingSection.GESTURES) }
    SettingsLinkRow("网格最近任务预览", "打开你现有的 Grid 最近任务与主页", onClick = { openActivity(TakeoverHomeActivity::class.java, "无法打开最近任务页") })
    SettingsLinkRow("边缘触控区动作分配", "保留的原有触控区/动作配置页（XML）", onClick = { openActivity(GesturesActivity::class.java, "无法打开触控区配置") })
    SettingsLinkRow("冻结箱与按键", "应用冻结管理、物理按键映射", onClick = { openActivity(FreezerActivity::class.java, "无法打开冻结箱") })
    SettingsLinkRow("按键映射设置", "物理按键触发配置", onClick = { openActivity(KeysActivity::class.java, "无法打开按键设置") })
    SettingsLinkRow("桌面布局备份", "备份与恢复 Launcher 布局配置", onClick = { openActivity(LauncherBackupActivity::class.java, "无法打开备份页") })
}

@Composable
private fun SystemMaintenance(
    context: Context,
    values: Map<String, String>,
    openActivity: (Class<*>, String) -> Unit,
) {
    Spacer(Modifier.height(8.dp))
    SettingsLinkRow(
        title = "刷新模块配置快照",
        subtitle = "重新写入 /data/system/takeover/hook_config.properties 并广播给 system_server",
        onClick = {
            context.broadcastFullConfigSnapshot()
            ModuleActivationState.requestRefresh(context)
            Toast.makeText(context, "已写入并广播配置快照", Toast.LENGTH_SHORT).show()
        },
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TakeoverColors.Card, RoundedCornerShape(14.dp))
            .padding(14.dp),
    ) {
        Text("版本 ${BuildConfig.VERSION_NAME}", color = TakeoverColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "作用域：android（系统框架）。更新 APK 后新 Hook 代码需重启手机或软重启 system_server 才会加载；网页交互原型位于仓库 /demo/。",
            color = TakeoverColors.TextMuted,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
