package com.example.render

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.example.darken.ExtraDimDetector
import com.example.data.repository.WallpaperRepository
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.floor

/**
 * Hosts the Paged-Wallpaper GLES renderer directly inside the Launcher.
 *
 * The Launcher supplies continuous page position and edge pull. No WallpaperService,
 * WallpaperManager offset callbacks, or system live-wallpaper selection APIs are involved.
 */
class LauncherWallpaperSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : SurfaceView(context, attrs), SurfaceHolder.Callback {

    private val repository = WallpaperRepository.getInstance(context.applicationContext)
    private val renderer = GpuWallpaperRenderer(repository)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val frameIds = AtomicLong(0L)

    @Volatile
    private var surfaceReady = false

    @Volatile
    private var surfaceWidth = 0

    @Volatile
    private var surfaceHeight = 0

    @Volatile
    private var pagePosition = repository.appState.value.calibration.homePageIndex.toFloat()

    @Volatile
    private var edgeOverScrollFraction = 0f

    @Volatile
    private var previousPagePosition = pagePosition

    @Volatile
    private var detached = false

    private val repositoryListener: () -> Unit = {
        mainHandler.post { submitFrame() }
    }

    init {
        holder.addCallback(this)
        setBackgroundColor(Color.TRANSPARENT)
        repository.addChangeListener(repositoryListener)
    }

    fun setLauncherPagePosition(position: Float, edgeFraction: Float = 0f) {
        pagePosition = position
        edgeOverScrollFraction = edgeFraction.coerceIn(-1f, 1f)
        submitFrame()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = holder.surface?.isValid == true
        submitFrame()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (width <= 0 || height <= 0 || !holder.surface.isValid) return
        surfaceWidth = width
        surfaceHeight = height
        surfaceReady = true
        renderer.onSurfaceChanged(holder.surface, width, height)
        submitFrame()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        renderer.onSurfaceDestroyed()
    }

    override fun onDetachedFromWindow() {
        detached = true
        repository.removeChangeListener(repositoryListener)
        renderer.release()
        super.onDetachedFromWindow()
    }

    private fun submitFrame() {
        if (detached || !surfaceReady || surfaceWidth <= 0 || surfaceHeight <= 0) return
        val state = repository.appState.value
        val pageCount = state.calibration.pageCount.coerceIn(1, 7)
        val position = pagePosition.coerceIn(0f, (pageCount - 1).toFloat())
        val edge = edgeOverScrollFraction.coerceIn(-1f, 1f)

        val pageA: Int
        val pageB: Int
        val rawProgress: Float
        val edgePage = if (edge < 0f) 0 else pageCount - 1
        val edgePullStillAtBoundary = abs(edge) > EdgeOverScrollController.FRACTION_EPSILON &&
            abs(position - edgePage.toFloat()) <= 0.0005f
        if (edgePullStillAtBoundary) {
            pageA = edgePage
            pageB = pageA
            rawProgress = 0f
        } else {
            // Once a reversal crosses the pull origin, let the pager's next-page
            // motion continue underneath the decaying edge residual. The renderer
            // already applies that residual to the outgoing edge page.
            pageA = floor(position).toInt().coerceIn(0, pageCount - 1)
            pageB = (pageA + 1).coerceAtMost(pageCount - 1)
            rawProgress = if (pageA == pageB) 0f else position - pageA
        }

        val progress = if (state.offsetEasingEnabled && pageA != pageB) {
            OffsetEasing.map(
                rawProgress,
                state.offsetEasingLinearZonePercent,
                state.offsetEasingStrength,
                state.offsetEasingStyle,
            )
        } else {
            rawProgress.coerceIn(0f, 1f)
        }

        // Include the small edge-slip displacement in motion sampling. Fit/blurred-fit
        // pages often have very little horizontal travel; sampling only the clamped
        // page index made their resisted edge movement look static and dropped blur.
        val visualPosition = position + edge * 0.5f
        val delta = visualPosition - previousPagePosition
        previousPagePosition = visualPosition
        val blurRadius = if (state.motionBlurEnabled && abs(delta) > 0.0001f) {
            (abs(delta) * surfaceWidth * state.motionBlurStrengthPercent.coerceIn(0, 100) / 100f)
                .toInt()
                .coerceIn(0, (surfaceWidth / 8).coerceAtLeast(0))
        } else {
            0
        }
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val shouldDarken = ExtraDimDetector.isDimConditionActive(
            context = context,
            config = state.darken,
            isBatterySaverActive = powerManager?.isPowerSaveMode == true,
        )
        val frameId = frameIds.incrementAndGet()
        val request = GpuFrameRequest(
            state = state,
            width = surfaceWidth,
            height = surfaceHeight,
            pageA = pageA,
            pageB = pageB,
            progress = progress,
            pagePosition = visualPosition,
            continuousPagePosition = position,
            frameId = frameId,
            frameTimeNanos = System.nanoTime(),
            fromOffsetUpdate = true,
            isVisible = true,
            swipeForward = delta >= 0f,
            motionBlurRadius = blurRadius,
            motionBlurDirection = if (delta >= 0f) 1 else -1,
            darkenMix = if (shouldDarken) 1f else 0f,
            receivedXOffset = null,
            receivedYOffset = null,
            density = resources.displayMetrics.density,
            frameDebugColor = Color.WHITE,
            edgeOverScrollFraction = edge,
        )

        renderer.render(
            request = request,
            onSubmitted = {},
            onFailure = {},
            onRetryNeeded = { mainHandler.post { submitFrame() } },
        )
    }
}
