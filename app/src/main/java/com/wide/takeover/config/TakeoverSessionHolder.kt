package com.wide.takeover.config

import android.os.IBinder
import com.wide.takeover.IHomeTransitionCallback
import com.wide.takeover.IRecentsSession
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * In-process holder bridging IRecentsSession Binders and live interactive scrub callbacks
 * from system_server into TakeoverHomeViewModel and TakeoverHomeScreen.
 */
object TakeoverSessionHolder {
    sealed interface ScrubEvent {
        data class Start(val targetMode: Int, val seq: Long) : ScrubEvent
        data class Progress(val progress: Float, val dragDxPx: Float, val dragDyPx: Float, val seq: Long) : ScrubEvent
        data class Settle(val outcome: Int, val seq: Long) : ScrubEvent
    }

    private val eventSeq = AtomicLong(0L)

    private val _session = MutableStateFlow<IRecentsSession?>(null)
    val session: StateFlow<IRecentsSession?> = _session.asStateFlow()

    private val _scrubEvents = MutableSharedFlow<ScrubEvent>(replay = 1, extraBufferCapacity = 64)
    val scrubEvents: SharedFlow<ScrubEvent> = _scrubEvents.asSharedFlow()

    private val homeCallback = object : IHomeTransitionCallback.Stub() {
        override fun onScrubStart(targetMode: Int) {
            _scrubEvents.tryEmit(ScrubEvent.Start(targetMode, eventSeq.incrementAndGet()))
        }

        override fun onScrubProgress(progress: Float, dragDxPx: Float, dragDyPx: Float) {
            _scrubEvents.tryEmit(ScrubEvent.Progress(progress, dragDxPx, dragDyPx, eventSeq.incrementAndGet()))
        }

        override fun onScrubSettle(outcome: Int) {
            _scrubEvents.tryEmit(ScrubEvent.Settle(outcome, eventSeq.incrementAndGet()))
        }
    }

    fun attachSessionBinder(binder: IBinder?) {
        if (binder == null || !binder.isBinderAlive) return
        val iface = runCatching { IRecentsSession.Stub.asInterface(binder) }.getOrNull() ?: return
        runCatching { iface.registerHomeCallback(homeCallback.asBinder()) }
        _session.value = iface
    }
}
