package com.wide.takeover.ui.compose

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.wide.takeover.R
import com.wide.takeover.license.PremiumActivator
import com.wide.takeover.config.AppConfig
import com.wide.takeover.config.HookConfigSnapshot
import com.wide.takeover.config.ModuleActivationState
import com.wide.takeover.config.configPrefs
import com.wide.takeover.config.getConfigBool
import com.wide.takeover.config.getConfigString
import com.wide.takeover.config.putConfig
import com.wide.takeover.service.UpdateCheckJobService
import com.wide.takeover.ui.compose.components.EdgeXToast
import com.wide.takeover.ui.compose.components.UpdateDialog
import com.wide.takeover.ui.compose.screens.AboutScreen
import com.wide.takeover.ui.compose.screens.EdgeLightingScreen
import com.wide.takeover.ui.compose.screens.FluidEffectScreen
import com.wide.takeover.ui.compose.screens.FreezerScreen
import com.wide.takeover.ui.compose.screens.GesturesScreen
import com.wide.takeover.ui.compose.screens.HomeCallbacks
import com.wide.takeover.ui.compose.screens.HomeScreen
import com.wide.takeover.ui.compose.screens.HomeStats
import com.wide.takeover.ui.compose.screens.KeysScreen
import com.wide.takeover.ui.compose.screens.MultiScreen
import com.wide.takeover.ui.compose.screens.PieScreen
import com.wide.takeover.ui.compose.screens.CustomPanelScreen
import com.wide.takeover.ui.compose.screens.PremiumScreen
import com.wide.takeover.ui.compose.screens.SideBarScreen
import com.wide.takeover.ui.compose.screens.ThemeScreen
import com.wide.takeover.ui.compose.theme.EdgeXAccent
import com.wide.takeover.ui.compose.theme.EdgeXTheme
import com.wide.takeover.ui.compose.theme.LocalEdgeXColors
import com.wide.takeover.utils.UpdateChecker
import com.wide.takeover.utils.UpdateNotificationManager
import kotlinx.coroutines.delay

enum class EdgeXRoute(@StringRes val labelRes: Int) {
    Home(R.string.compose_route_home),
    Gestures(R.string.header_gestures),
    Keys(R.string.header_keys),
    Freezer(R.string.header_freezer),
    Pie(R.string.header_pie_settings),
    CustomPanel(R.string.menu_custom_panel),
    SideBar(R.string.menu_side_bar),
    Multi(R.string.menu_multi_actions),
    Theme(R.string.header_theme),
    EdgeLighting(R.string.menu_edge_lighting),
    FluidEffect(R.string.menu_fluid_effect),
    Premium(R.string.menu_premium),
    About(R.string.menu_about),
}

data class HomeUiState(
    val stats: HomeStats,
    val gesturesEnabled: Boolean,
    val debug: Boolean,
    val haptic: Boolean,
    val hapticType: String,
    val gestureExecuteOnRelease: Boolean,
    val keysEnabled: Boolean,
    val edgeLighting: Boolean,
    val moduleActive: Boolean,
    val accent: EdgeXAccent,
    val darkMode: Boolean,
    val autoUpdateCheck: Boolean,
    val premiumStatus: PremiumActivator.Status,
    val appTransitionScaleRotate: Boolean,
    val appTransitionAngleDeg: Int,
    val appTransitionDurationMs: Int,
    val appTransitionStyle: String,
)

@Composable
fun EdgeXApp(
    launchIntent: Intent? = null,
    onConsumeLaunchIntent: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
) {
    val context = LocalContext.current
    val updateChecking = stringResource(R.string.update_checking)
    val updateAlreadyLatest = stringResource(R.string.update_already_latest)
    val stack = remember { mutableStateListOf(EdgeXRoute.Home) }
    val saveableStateHolder = rememberSaveableStateHolder()
    var uiState by remember { mutableStateOf(context.readHomeUiState()) }
    var toast by remember { mutableStateOf<String?>(null) }
    var availableUpdate by remember { mutableStateOf<UpdateChecker.ReleaseInfo?>(null) }

    fun refresh() {
        uiState = context.readHomeUiState()
    }

    fun showToast(message: String) {
        toast = message
    }

    fun popRoute() {
        if (stack.size > 1) {
            val popped = stack.removeAt(stack.lastIndex)
            saveableStateHolder.removeState(popped)
        }
    }

    fun popRouteAndRefresh() {
        refresh()
        popRoute()
    }

    fun checkForUpdates() {
        val activity = context as? Activity ?: return
        showToast(updateChecking)
        UpdateChecker.checkNow(activity) { release ->
            if (release == null) {
                showToast(updateAlreadyLatest)
            } else {
                availableUpdate = release
            }
        }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1800)
            toast = null
        }
    }

    LaunchedEffect(launchIntent) {
        val intent = launchIntent ?: return@LaunchedEffect
        when (intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND)) {
            HookConfigSnapshot.UPDATE_KIND_APP -> {
                val tag = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG).orEmpty()
                val version = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_VERSION).orEmpty()
                val body = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_BODY).orEmpty()
                val url = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_URL).orEmpty()
                if (tag.isNotBlank() && version.isNotBlank()) {
                    availableUpdate = UpdateChecker.ReleaseInfo(tag, version, body, url)
                    UpdateNotificationManager.cancel(context, HookConfigSnapshot.UPDATE_KIND_APP)
                }
                onConsumeLaunchIntent()
            }
            HookConfigSnapshot.UPDATE_KIND_DEX -> {
                if (stack.lastOrNull() != EdgeXRoute.Premium) {
                    stack.add(EdgeXRoute.Premium)
                }
                UpdateNotificationManager.cancel(context, HookConfigSnapshot.UPDATE_KIND_DEX)
                onConsumeLaunchIntent()
            }
        }
    }

    LaunchedEffect(Unit) {
        (context as? Activity)?.let { activity ->
            UpdateChecker.checkOnLaunch(activity) { availableUpdate = it }
        }
        ModuleActivationState.requestRefresh(context)
        delay(350)
        refresh()
    }

    EdgeXTheme(darkTheme = uiState.darkMode, accent = uiState.accent) {
        val colors = LocalEdgeXColors.current
        BackHandler(enabled = stack.size > 1) {
            when (stack.last()) {
                EdgeXRoute.Gestures,
                EdgeXRoute.Theme -> popRouteAndRefresh()
                else -> popRoute()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            val route = stack.last()
            saveableStateHolder.SaveableStateProvider(key = route) {
                when (route) {
                    EdgeXRoute.Home -> HomeScreen(
                        state = uiState,
                        callbacks = HomeCallbacks(
                            openRoute = { stack.add(it) },
                            showToast = ::showToast,
                            setDebug = {
                                context.putConfig(AppConfig.DEBUG_MATRIX, it)
                                refresh()
                            },
                            setHaptic = {
                                context.putConfig(AppConfig.HAPTIC_FEEDBACK, it)
                                refresh()
                            },
                            setHapticType = {
                                context.putConfig(AppConfig.HAPTIC_FEEDBACK_TYPE, it)
                                refresh()
                            },
                            setGestureExecuteOnRelease = {
                                context.putConfig(AppConfig.GESTURE_EXECUTE_ON_RELEASE, it)
                                refresh()
                            },
                            setAppTransitionScaleRotate = {
                                context.putConfig(AppConfig.APP_TRANSITION_SCALE_ROTATE_ENABLED, it)
                                refresh()
                            },
                            setAppTransitionAngleDeg = {
                                context.putConfig(AppConfig.APP_TRANSITION_ROTATION_DEGREES, it.toString())
                                refresh()
                            },
                            setAppTransitionDurationMs = {
                                context.putConfig(AppConfig.APP_TRANSITION_DURATION_MS, it.toString())
                                refresh()
                            },
                            setAppTransitionStyle = {
                                context.putConfig(AppConfig.APP_TRANSITION_STYLE, it)
                                refresh()
                            },
                        ),
                    )
                    EdgeXRoute.Gestures -> GesturesScreen(
                        onBack = ::popRouteAndRefresh,
                        showToast = ::showToast,
                        onOpenMultiActions = { stack.add(EdgeXRoute.Multi) },
                    )
                    EdgeXRoute.Freezer -> FreezerScreen(
                        onBack = ::popRouteAndRefresh,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Keys -> KeysScreen(
                        onBack = ::popRouteAndRefresh,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Pie -> PieScreen(
                        onBack = ::popRoute,
                    )
                    EdgeXRoute.CustomPanel -> CustomPanelScreen(
                        onBack = ::popRoute,
                    )
                    EdgeXRoute.SideBar -> SideBarScreen(
                        onBack = ::popRoute,
                    )
                    EdgeXRoute.Multi -> MultiScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Theme -> ThemeScreen(
                        onBack = ::popRouteAndRefresh,
                        onThemeChanged = ::refresh,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.EdgeLighting -> EdgeLightingScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.FluidEffect -> FluidEffectScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Premium -> PremiumScreen(
                        onBack = ::popRoute,
                        onOpenEdgeLighting = { stack.add(EdgeXRoute.EdgeLighting) },
                        onOpenFluidEffect = { stack.add(EdgeXRoute.FluidEffect) },
                        showToast = ::showToast,
                    )
                    EdgeXRoute.About -> AboutScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                        autoUpdateCheck = uiState.autoUpdateCheck,
                        onAutoUpdateCheckChanged = { enabled ->
                            context.putConfig(AppConfig.AUTO_UPDATE_CHECK, enabled)
                            UpdateCheckJobService.syncSchedule(context)
                            if (enabled) {
                                onRequestNotificationPermission()
                            } else {
                                UpdateNotificationManager.cancel(context, null)
                            }
                            refresh()
                        },
                        onCheckForUpdates = ::checkForUpdates,
                        onOpenSupportAuthor = { stack.add(EdgeXRoute.Premium) },
                    )
                }
            }

            EdgeXToast(
                message = toast,
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            )

            availableUpdate?.let { release ->
                UpdateDialog(
                    release = release,
                    onDismiss = { availableUpdate = null },
                    onSkip = {
                        UpdateChecker.skipVersion(context, release)
                        UpdateNotificationManager.cancel(context, HookConfigSnapshot.UPDATE_KIND_APP)
                        availableUpdate = null
                    },
                )
            }
        }
    }
}

private fun Context.readHomeUiState(): HomeUiState =
    HomeUiState(
        stats = readHomeStats(),
        gesturesEnabled = getConfigBool(AppConfig.GESTURES_ENABLED),
        debug = getConfigBool(AppConfig.DEBUG_MATRIX),
        haptic = getConfigBool(AppConfig.HAPTIC_FEEDBACK, default = true),
        hapticType = getConfigString(
            AppConfig.HAPTIC_FEEDBACK_TYPE,
            AppConfig.HAPTIC_FEEDBACK_TYPE_CLICK,
        ),
        gestureExecuteOnRelease = getConfigBool(AppConfig.GESTURE_EXECUTE_ON_RELEASE),
        keysEnabled = getConfigBool(AppConfig.KEYS_ENABLED),
        edgeLighting = getConfigBool(AppConfig.EDGE_LIGHTING_ENABLED, default = true),
        moduleActive = ModuleActivationState.isActive(this),
        accent = EdgeXAccent.fromId(getConfigString(AppConfig.UI_ACCENT, EdgeXAccent.Default.id)),
        darkMode = run {
            val darkSetting = getConfigString(AppConfig.UI_DARK_MODE, "system")
            when (darkSetting) {
                "dark" -> true
                "light" -> false
                "system" -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                else -> darkSetting.toBooleanStrictOrNull() ?: ((resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES)
            }
        },
        autoUpdateCheck = getConfigBool(AppConfig.AUTO_UPDATE_CHECK, default = true),
        premiumStatus = PremiumActivator.status(this),
        appTransitionScaleRotate = getConfigBool(AppConfig.APP_TRANSITION_SCALE_ROTATE_ENABLED, default = true),
        appTransitionAngleDeg = getConfigString(
            AppConfig.APP_TRANSITION_ROTATION_DEGREES,
            AppConfig.APP_TRANSITION_ROTATION_DEFAULT.toInt().toString(),
        ).toFloatOrNull()?.toInt() ?: AppConfig.APP_TRANSITION_ROTATION_DEFAULT.toInt(),
        appTransitionDurationMs = getConfigString(
            AppConfig.APP_TRANSITION_DURATION_MS,
            AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS.toString(),
        ).toIntOrNull() ?: AppConfig.APP_TRANSITION_DURATION_DEFAULT_MS.toInt(),
        appTransitionStyle = getConfigString(
            AppConfig.APP_TRANSITION_STYLE,
            AppConfig.APP_TRANSITION_STYLE_DEFAULT,
        ),
    )

private fun Context.readHomeStats(): HomeStats {
    val configuredGestures = AppConfig.ZONES.sumOf { zone ->
        AppConfig.GESTURES.count { gesture ->
            val value = getConfigString(AppConfig.gestureAction(zone, gesture), "none")
            value.isNotBlank() && value != "none"
        }
    }
    val prefs = configPrefs()
    val activeZones = AppConfig.ZONES.count { zone ->
        val enabledKey = AppConfig.zoneEnabled(zone)
        if (prefs.contains(enabledKey)) {
            getConfigBool(enabledKey)
        } else {
            AppConfig.GESTURES.any { gesture ->
                AppConfig.isActiveActionValue(getConfigString(AppConfig.gestureAction(zone, gesture), "none"))
            }
        }
    }
    val frozenCount = prefs
        .getString(AppConfig.FREEZER_APP_LIST, null)
        ?.split(',')
        ?.count { it.isNotBlank() }
        ?: 0
    val keyCount = if (getConfigBool(AppConfig.KEYS_ENABLED)) {
        listOf(24, 25, 26).count { keyCode ->
            val enabledKey = AppConfig.keyEnabled(keyCode)
            if (prefs.contains(enabledKey)) {
                getConfigBool(enabledKey)
            } else {
                AppConfig.KEY_TRIGGERS.any { trigger ->
                    AppConfig.isActiveActionValue(getConfigString(AppConfig.keyAction(keyCode, trigger), "none"))
                }
            }
        }
    } else {
        0
    }
    return HomeStats(
        configuredGestures = configuredGestures,
        activeZones = activeZones,
        frozenApps = frozenCount,
        keyCount = keyCount,
    )
}
