package com.wide.takeover.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TaskSnapshotBridgeTest {

    @Before
    fun setUp() {
        TaskSnapshotBridge.resetSessionDiagnostics()
    }

    @Test
    fun android17_forceCapture_usesTakeTaskSnapshotFirst() {
        val expected = Any()
        val manager = object {
            var takeCalled = false
            var getCalled = false

            @Suppress("unused")
            fun takeTaskSnapshot(
                taskId: Int,
                updateCache: Boolean,
                lowResolution: Boolean,
                includeWindowDecorations: Boolean,
            ): Any {
                takeCalled = true
                assertEquals(42, taskId)
                assertEquals(true, updateCache)
                assertEquals(false, lowResolution)
                assertEquals(false, includeWindowDecorations)
                return expected
            }

            @Suppress("unused")
            fun getTaskSnapshot(taskId: Int, latestId: Long, resolution: Int): Any {
                getCalled = true
                return Any()
            }
        }
        val atm = object {
            @Suppress("unused")
            fun getTaskSnapshotManager(): Any = manager
        }

        val logs = mutableListOf<String>()
        val result = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 42,
            userId = 0,
            forceCapture = true,
            log = { logs += it },
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )

        assertSame(expected, result)
        assertTrue(manager.takeCalled)
        assertEquals(false, manager.getCalled)
    }

    @Test
    fun android17_forceCapture_fallsBackToGetTaskSnapshotWhenTakeReturnsNull() {
        val expected = Any()
        val manager = object {
            @Suppress("unused")
            fun takeTaskSnapshot(
                taskId: Int,
                updateCache: Boolean,
                lowResolution: Boolean,
                includeWindowDecorations: Boolean,
            ): Any? = null

            @Suppress("unused")
            fun getTaskSnapshot(taskId: Int, latestId: Long, resolution: Int): Any? {
                return if (latestId == 0L && resolution == 1) expected else null
            }
        }
        val atm = object {
            @Suppress("unused")
            fun getTaskSnapshotManager(): Any = manager
        }

        val result = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 7,
            userId = 0,
            forceCapture = true,
            log = {},
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )

        assertSame(expected, result)
    }

    @Test
    fun android17_emptySnapshotFromManager_fallsThroughToControllerThreeIntSignature() {
        val emptySnapshot = EmptyStubSnapshot()
        val validSnapshot = ValidStubSnapshot()
        val manager = object {
            @Suppress("unused")
            fun getTaskSnapshot(taskId: Int, latestId: Long, resolution: Int): Any = emptySnapshot
        }
        val controller = object {
            @Suppress("unused")
            fun getSnapshot(taskId: Int, userId: Int, resolution: Int): Any? {
                return if (taskId == 88 && userId == 0 && resolution == 1) validSnapshot else null
            }
        }
        val wm = FakeWindowManager(controller)
        val atm = object {
            @Suppress("unused")
            private val mWindowManager = wm

            @Suppress("unused")
            fun getTaskSnapshotManager(): Any = manager
        }

        val result = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 88,
            userId = 0,
            forceCapture = false,
            log = {},
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { it === validSnapshot },
        )

        assertSame(validSnapshot, result)
    }

    @Test
    fun android17_serviceManagerFallback_usedWhenAtmLacksGetter() {
        val expected = Any()
        val serviceManagerObj = object {
            @Suppress("unused")
            fun getTaskSnapshot(taskId: Int, latestId: Long, resolution: Int): Any = expected
        }
        val atm = Any()

        val result = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 99,
            userId = 0,
            forceCapture = false,
            log = {},
            serviceManagerLookup = { serviceManagerObj },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )

        assertSame(expected, result)
    }

    @Test
    fun legacyAtm_usedWhenAndroid17ManagerUnavailable() {
        val expected = Any()
        val atm = object {
            @Suppress("unused")
            fun getTaskSnapshot(taskId: Int, isLowResolution: Boolean): Any {
                assertEquals(11, taskId)
                assertEquals(false, isLowResolution)
                return expected
            }
        }

        val result = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 11,
            userId = 0,
            forceCapture = false,
            log = {},
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )

        assertSame(expected, result)
    }

    @Test
    fun wmsTaskSnapshotController_packagePrivateFallback_succeeds() {
        val expected = Any()
        val controller = FakeTaskSnapshotController(expected)
        val wm = FakeWindowManager(controller)
        val atm = FakeAtmWithWm(wm)

        val result = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 55,
            userId = 10,
            forceCapture = false,
            log = {},
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )

        assertSame(expected, result)
    }

    @Test
    fun wmsTaskSnapshotController_getSnapshotFromDiskFallback_succeeds() {
        val expected = Any()
        val controller = object {
            @Suppress("unused")
            private fun getSnapshotFromDisk(
                taskId: Int,
                userId: Int,
                isLowResolution: Boolean,
                resolution: Int,
            ): Any? {
                return if (taskId == 64 && userId == 0 && !isLowResolution && resolution == 1) expected else null
            }
        }
        val wm = FakeWindowManager(controller)
        val atm = FakeAtmWithWm(wm)

        val result = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 64,
            userId = 0,
            forceCapture = false,
            log = {},
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )

        assertSame(expected, result)
    }

    @Test
    fun failure_logsDiscoveredSnapshotMethodsOncePerSession() {
        val atm = object {
            @Suppress("unused")
            fun customVendorSnapshotQuery(taskId: Int): Any? = null
        }
        val logs = mutableListOf<String>()

        val first = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 1,
            userId = 0,
            forceCapture = false,
            log = { logs += it },
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )
        val second = TaskSnapshotBridge.acquireTaskSnapshot(
            atm = atm,
            taskId = 2,
            userId = 0,
            forceCapture = false,
            log = { logs += it },
            serviceManagerLookup = { null },
            resolutionHighProvider = { 1 },
            snapshotValidator = { true },
        )

        assertNull(first)
        assertNull(second)
        val methodLogs = logs.filter { it.contains("ATM snapshot methods:") }
        assertEquals(1, methodLogs.size)
        assertTrue(methodLogs.single().contains("customVendorSnapshotQuery(int)"))
    }

    private class EmptyStubSnapshot
    private class ValidStubSnapshot

    private class FakeTaskSnapshotController(private val result: Any) {
        @Suppress("unused")
        private fun getSnapshot(
            taskId: Int,
            userId: Int,
            restoreFromDisk: Boolean,
            isLowResolution: Boolean,
        ): Any? {
            return if (taskId == 55 && userId == 10 && restoreFromDisk && !isLowResolution) result else null
        }
    }

    private class FakeWindowManager(
        @Suppress("unused") private val mTaskSnapshotController: Any,
    )

    private class FakeAtmWithWm(
        @Suppress("unused") private val mWindowManager: Any,
    )
}
