package com.wide.takeover.hook

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TaskSnapshotCaptureTest {

    @Test
    fun cacheStore_evictsLeastRecentlyUsedEntriesAndKeepsTelemetry() {
        val store = TaskSnapshotCacheStore(maxEntries = 2, maxTelemetryEntries = 3)
        store.put(1, EncodedSnapshot(byteArrayOf(1), 100, 200), "hook-1")
        store.put(2, EncodedSnapshot(byteArrayOf(2), 100, 200), "hook-2")
        // Touch task 1 so task 2 becomes LRU
        assertArrayEquals(byteArrayOf(1), store.get(1)?.encoded?.bytes)

        store.put(3, EncodedSnapshot(byteArrayOf(3), 100, 200), "hook-3")

        assertEquals(2, store.size())
        assertNull(store.get(2))
        assertArrayEquals(byteArrayOf(1), store.get(1)?.encoded?.bytes)
        assertArrayEquals(byteArrayOf(3), store.get(3)?.encoded?.bytes)

        store.recordTelemetry("t1")
        store.recordTelemetry("t2")
        store.recordTelemetry("t3")
        store.recordTelemetry("t4")
        assertEquals(listOf("t2", "t3", "t4"), store.getTelemetry())
    }

    @Test
    fun snapshotImageCodec_scalesProportionallyOnlyAboveMaxEdge() {
        assertEquals(800 to 600, SnapshotImageCodec.computeScaledDimensions(800, 600, 1080))
        assertEquals(540 to 1080, SnapshotImageCodec.computeScaledDimensions(1080, 2160, 1080))
        assertEquals(1080 to 540, SnapshotImageCodec.computeScaledDimensions(2160, 1080, 1080))
    }

    @Test
    fun captureHook_extractsTaskIdFromIntTaskOrNestedChangeInfo() {
        assertEquals(42, TaskSnapshotCaptureHook.extractTaskId(arrayOf(42, "ignored")))
        assertEquals(77, TaskSnapshotCaptureHook.extractTaskId(arrayOf(FakeTask(77))))
        assertEquals(99, TaskSnapshotCaptureHook.extractTaskId(arrayOf(FakeChangeInfo(FakeTask(99)))))
        assertEquals(-1, TaskSnapshotCaptureHook.extractTaskId(arrayOf("unrelated", false)))
    }

    @Test
    fun captureHook_findsTaskSnapshotFromResultOrArgs() {
        val snapshot = TaskSnapshot()
        val screenshotBuffer = ScreenshotHardwareBuffer()
        assertSame(snapshot, TaskSnapshotCaptureHook.findTaskSnapshot(snapshot, null))
        assertSame(snapshot, TaskSnapshotCaptureHook.findTaskSnapshot(null, arrayOf(12, snapshot)))
        assertSame(screenshotBuffer, TaskSnapshotCaptureHook.findTaskSnapshot(screenshotBuffer, null))
        assertNull(TaskSnapshotCaptureHook.findTaskSnapshot(null, arrayOf(12, "other")))
    }

    private class FakeTask(
        @Suppress("unused") private val mTaskId: Int,
    )

    private class FakeChangeInfo(
        @Suppress("unused") private val mContainer: Any,
    )

    private class TaskSnapshot
    private class ScreenshotHardwareBuffer
}
