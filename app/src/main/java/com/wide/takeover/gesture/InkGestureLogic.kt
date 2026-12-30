package com.wide.takeover.gesture

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure state machines and vector ink geometry for bottom two-stage swipe and edge long-swipe.
 * Ported from demo/js/ink-feedback.js proportions (CSS reference width 390) with zero Android deps.
 */
object InkGestureLogic {
    const val COLOR_CYAN = 0xFF5CC8FF.toInt()
    const val COLOR_GREEN = 0xFF4ADE80.toInt()
    const val COLOR_RED = 0xFFFF6B6B.toInt()

    const val ACTION_KILL = "kill"
    const val ACTION_BACKGROUND = "background"

    data class Config(
        val bottomEnabled: Boolean = true,
        val bottomTriggerPercent: Float = 20f,
        val sideEnabled: Boolean = true,
        val sideThresholdPercent: Float = 80f,
        val sideAction: String = ACTION_KILL,
        val screenWidthPx: Float = 1080f,
        val screenHeightPx: Float = 2400f,
        val bottomStripPx: Float = 63f,
        val sideStripPx: Float = 72f,
        val sideMarginYPx: Float = 110f,
        val touchSlopPx: Float = 28f,
    ) {
        val maxBottomDragPx: Float
            get() = screenHeightPx * bottomTriggerPercent.coerceIn(10f, 45f) / 100f

        val sideThresholdPx: Float
            get() = screenWidthPx * sideThresholdPercent.coerceIn(20f, 100f) / 100f

        val unit: Float get() = (screenWidthPx / 390f).coerceAtLeast(0.5f)
    }

    enum class Mode { NONE, BOTTOM, SIDE }

    enum class BottomOutcome { HOME, RECENTS }

    enum class SideOutcome { BACK, KILL, BACKGROUND, NONE }

    data class BottomRelease(
        val outcome: BottomOutcome,
        val dragPx: Float,
        val maxDragPx: Float,
        val stage2: Boolean,
    )

    data class SideRelease(
        val outcome: SideOutcome,
        val isLeft: Boolean,
        val swipePx: Float,
        val anchorY: Float,
    )

    data class Polyline(
        val points: List<Float>,
        val alpha: Float = 1f,
        val reveal: Float = 1f,
    )

    data class BottomInk(
        val unit: Float,
        val reachedStage2: Boolean,
        val color: Int,
        val alpha: Float,
        val translateX: Float,
        val translateY: Float,
        val scale: Float,
        val tipX: Float,
        val tipY: Float,
        val stem: Polyline,
        val head: Polyline,
        val chev1: Polyline,
        val chev2: Polyline,
    )

    data class SideInk(
        val isLeft: Boolean,
        val unit: Float,
        val reached: Boolean,
        val killReached: Boolean,
        val backgroundReached: Boolean,
        val color: Int,
        val alpha: Float,
        val stem: Polyline,
        val heads: List<Polyline>,
        val extraChevron: Polyline,
        val sparks: List<Polyline>,
    )

    /** Classifies an ACTION_DOWN candidate into a gesture mode (caller decides consumption policy). */
    fun classifyDown(x: Float, y: Float, cfg: Config): Mode = when {
        cfg.bottomEnabled && y >= cfg.screenHeightPx - cfg.bottomStripPx -> Mode.BOTTOM
        cfg.sideEnabled &&
            (x <= cfg.sideStripPx || x >= cfg.screenWidthPx - cfg.sideStripPx) &&
            y >= cfg.sideMarginYPx && y <= cfg.screenHeightPx - cfg.sideMarginYPx -> Mode.SIDE
        else -> Mode.NONE
    }

    class Session(
        val mode: Mode,
        val downX: Float,
        val downY: Float,
        val isLeft: Boolean,
    ) {
        var bottomDragPx: Float = 0f
        var sideSwipePx: Float = 0f
        var anchorY: Float = downY
        var sideSwiping: Boolean = false
        var forwardingNative: Boolean = false
        var stage2ReachedAtMs: Long = -1L

        /**
         * Returns true when live ink is active and the caller should consume the event;
         * false when the side gesture should still proxy/forward to native (vertical scroll / tap).
         */
        fun onMove(x: Float, y: Float, nowMs: Long, cfg: Config): Boolean {
            if (forwardingNative) return false
            return when (mode) {
                Mode.BOTTOM -> {
                    bottomDragPx = (downY - y).coerceAtLeast(0f)
                    if (bottomDragPx >= cfg.maxBottomDragPx && stage2ReachedAtMs < 0L) {
                        stage2ReachedAtMs = nowMs
                    }
                    true
                }
                Mode.SIDE -> {
                    val dx = x - downX
                    val dy = y - downY
                    val inward = if (isLeft) dx else -dx
                    if (!sideSwiping) {
                        if (abs(dy) > cfg.touchSlopPx && abs(dy) > abs(inward)) {
                            forwardingNative = true
                            return false
                        }
                        if (inward < -cfg.touchSlopPx) {
                            forwardingNative = true
                            return false
                        }
                        if (inward > cfg.touchSlopPx) {
                            sideSwiping = true
                        } else {
                            // Within slop band: hold stream without drawing yet.
                            return false
                        }
                    }
                    sideSwipePx = (if (isLeft) x - downX else downX - x).coerceAtLeast(0f)
                    anchorY = y
                    true
                }
                Mode.NONE -> false
            }
        }

        fun releaseBottom(isForegroundRecents: Boolean, cfg: Config): BottomRelease {
            val drag = bottomDragPx
            val stage2 = drag >= cfg.maxBottomDragPx
            // Short bottom swipe up enters Recents; dragging past the stage-2 threshold returns Home
            // (iOS-style). While Recents is already foreground, any bottom release returns Home.
            val outcome = if (!stage2 && !isForegroundRecents) BottomOutcome.RECENTS else BottomOutcome.HOME
            return BottomRelease(outcome, drag, cfg.maxBottomDragPx, stage2)
        }

        fun releaseSide(cfg: Config): SideRelease {
            val outcome = when {
                !sideSwiping || sideSwipePx < cfg.touchSlopPx -> SideOutcome.NONE
                sideSwipePx >= cfg.sideThresholdPx ->
                    if (cfg.sideAction == ACTION_BACKGROUND) SideOutcome.BACKGROUND else SideOutcome.KILL
                else -> SideOutcome.BACK
            }
            return SideRelease(outcome, isLeft, sideSwipePx, anchorY)
        }
    }

    fun bottomInk(
        session: Session,
        cfg: Config,
        nowMs: Long,
        overrideDragPx: Float? = null,
        groupAlpha: Float = 1f,
        translateX: Float = 0f,
        translateY: Float = 0f,
        scale: Float = 1f,
    ): BottomInk {
        val u = cfg.unit
        val dragPx = (overrideDragPx ?: session.bottomDragPx).coerceAtLeast(0f)
        val maxDrag = cfg.maxBottomDragPx.coerceAtLeast(1f)
        val dragUnits = dragPx / u
        val p = (dragPx / maxDrag).coerceIn(0f, 1f)
        val stage2 = session.mode == Mode.BOTTOM &&
            (session.stage2ReachedAtMs >= 0L || overrideDragPx != null || session.bottomDragPx >= maxDrag)

        val baseY = cfg.screenHeightPx - 28f * u
        val cx = cfg.screenWidthPx / 2f
        val tipY = baseY - min(190f * u, (18f + dragUnits * 0.86f) * u)
        val stem = sampleCubic(
            cx, baseY,
            cx, baseY - 36f * u,
            cx, tipY + 46f * u,
            cx, tipY,
            steps = 24,
        ).let { Polyline(it, alpha = 1f, reveal = clamp01(dragPx / (26f * u))) }

        val tighten = clamp01((p - 0.45f) / 0.55f)
        val wing = (23f - tighten * 4f + sin(p * PI).toFloat() * 3f) * u
        val wingDrop = (21f - tighten * 7f) * u
        val headPts = sampleQuad(cx - wing, tipY + wingDrop, cx - wing * 0.42f, tipY + wingDrop * 0.25f, cx, tipY, 10) +
            sampleQuad(cx, tipY, cx + wing * 0.42f, tipY + wingDrop * 0.25f, cx + wing, tipY + wingDrop, 10).drop(2)
        val head = Polyline(headPts, alpha = clamp01((dragUnits - 6f) / 16f))

        fun chev(cy: Float, half: Float): List<Float> =
            sampleQuad(cx - half, cy + 10f * u, cx - half * 0.4f, cy + 2f * u, cx, cy - 5f * u, 8) +
                sampleQuad(cx, cy - 5f * u, cx + half * 0.4f, cy + 2f * u, cx + half, cy + 10f * u, 8).drop(2)

        val elapsed = if (stage2 && session.stage2ReachedAtMs >= 0L) (nowMs - session.stage2ReachedAtMs).coerceAtLeast(0L) else if (stage2) 1000L else 0L
        val chev1Reveal = if (stage2) smoothRamp(elapsed / 200f) else 0f
        val chev2Reveal = if (stage2) smoothRamp((elapsed - 60f) / 200f) else 0f

        return BottomInk(
            unit = u,
            reachedStage2 = stage2,
            color = if (stage2) COLOR_GREEN else COLOR_CYAN,
            alpha = groupAlpha.coerceIn(0f, 1f),
            translateX = translateX,
            translateY = translateY,
            scale = scale,
            tipX = cx,
            tipY = tipY,
            stem = stem,
            head = head,
            chev1 = Polyline(chev(tipY - 34f * u, 24f * u), alpha = if (stage2) 1f else 0f, reveal = chev1Reveal),
            chev2 = Polyline(chev(tipY - 66f * u, 19f * u), alpha = if (stage2) 1f else 0f, reveal = chev2Reveal),
        )
    }

    fun sideInk(session: Session, cfg: Config, swipePx: Float = session.sideSwipePx): SideInk {
        val u = cfg.unit
        val w = cfg.screenWidthPx
        val dir = if (session.isLeft) 1f else -1f
        val ox = if (session.isLeft) 2f * u else w - 2f * u
        val y = session.anchorY
        val thresholdPx = cfg.sideThresholdPx
        val reached = swipePx >= thresholdPx
        val killReached = reached && cfg.sideAction != ACTION_BACKGROUND
        val backgroundReached = reached && cfg.sideAction == ACTION_BACKGROUND

        val ex = ox + dir * min(235f * u, (24f + (swipePx / u) * 0.86f) * u)
        val stemEndX = ex - dir * 3f * u
        val stem = sampleCubic(
            ox, y,
            ox + dir * 30f * u, y - 12f * u,
            stemEndX - dir * 42f * u, y + 8f * u,
            stemEndX, y,
            steps = 24,
        ).let { Polyline(it, alpha = if (killReached) 0.42f else 1f, reveal = clamp01((swipePx / u) / 22f)) }

        val heads = mutableListOf<Polyline>()
        var extra = Polyline(emptyList(), alpha = 0f)
        val sparks = mutableListOf<Polyline>()

        when {
            !reached -> heads.add(
                Polyline(listOf(ex - dir * 20f * u, y - 15f * u, ex, y, ex - dir * 20f * u, y + 15f * u)),
            )
            killReached -> {
                val cx = ex - dir * 8f * u
                val r = 16f * u
                heads.add(Polyline(listOf(cx - r, y - r, cx + r, y + r)))
                heads.add(Polyline(listOf(cx - r, y + r, cx + r, y - r)))
                val bloom = clamp01((swipePx - thresholdPx) / (0.14f * w).coerceAtLeast(1f))
                val inner = (22f + bloom * 4f) * u
                val outer = (30f + bloom * 16f) * u
                for (i in 0 until 12) {
                    val a = (2.0 * PI * i / 12.0 + PI / 8.0).toFloat()
                    sparks.add(
                        Polyline(
                            listOf(
                                cx + cos(a) * inner, y + sin(a) * inner,
                                cx + cos(a) * outer, y + sin(a) * outer,
                            ),
                            alpha = 0.65f + bloom * 0.35f,
                        ),
                    )
                }
            }
            else -> {
                heads.add(
                    Polyline(listOf(ex - dir * 16f * u, y - 13f * u, ex, y, ex - dir * 16f * u, y + 13f * u)),
                )
                extra = Polyline(
                    listOf(ex - dir * 30f * u, y - 13f * u, ex - dir * 14f * u, y, ex - dir * 30f * u, y + 13f * u),
                )
            }
        }

        return SideInk(
            isLeft = session.isLeft,
            unit = u,
            reached = reached,
            killReached = killReached,
            backgroundReached = backgroundReached,
            color = if (killReached) COLOR_RED else COLOR_CYAN,
            alpha = 1f,
            stem = stem,
            heads = heads,
            extraChevron = extra,
            sparks = sparks,
        )
    }

    fun smoothRamp(value: Float): Float {
        val x = clamp01(value)
        return x * x * (3f - 2f * x)
    }

    fun easeOutCubic(value: Float): Float {
        val x = clamp01(value)
        return 1f - (1f - x) * (1f - x) * (1f - x)
    }

    fun easeInOutCubic(value: Float): Float {
        val x = clamp01(value)
        return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f
    }

    fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)

    private fun sampleCubic(
        x0: Float, y0: Float, x1: Float, y1: Float,
        x2: Float, y2: Float, x3: Float, y3: Float,
        steps: Int,
    ): List<Float> {
        val out = ArrayList<Float>((steps + 1) * 2)
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val mt = 1f - t
            out.add(mt * mt * mt * x0 + 3 * mt * mt * t * x1 + 3 * mt * t * t * x2 + t * t * t * x3)
            out.add(mt * mt * mt * y0 + 3 * mt * mt * t * y1 + 3 * mt * t * t * y2 + t * t * t * y3)
        }
        return out
    }

    private fun sampleQuad(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, steps: Int): List<Float> {
        val out = ArrayList<Float>((steps + 1) * 2)
        for (i in 0..steps) {
            val t = i.toFloat() / steps
            val mt = 1f - t
            out.add(mt * mt * x0 + 2 * mt * t * x1 + t * t * x2)
            out.add(mt * mt * y0 + 2 * mt * t * y1 + t * t * y2)
        }
        return out
    }
}
