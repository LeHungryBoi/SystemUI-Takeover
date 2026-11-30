package com.wide.takeover.hook

import java.util.ArrayDeque

internal data class CachedTaskSnapshot(
    val taskId: Int,
    val encoded: EncodedSnapshot,
    val source: String,
    val capturedAtMs: Long,
)

/**
 * Thread-safe bounded LRU cache for task snapshots captured at recordSnapshot time
 * (before Android 17's 5000ms high-res cache eviction) plus startup hook telemetry.
 */
internal class TaskSnapshotCacheStore(
    private val maxEntries: Int = 24,
    private val maxTelemetryEntries: Int = 80,
) {
    private val lock = Any()
    private val cache = object : LinkedHashMap<Int, CachedTaskSnapshot>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, CachedTaskSnapshot>?): Boolean {
            return size > maxEntries
        }
    }
    private val telemetry = ArrayDeque<String>()

    fun put(
        taskId: Int,
        encoded: EncodedSnapshot,
        source: String,
        capturedAtMs: Long = System.currentTimeMillis(),
    ) {
        if (taskId < 0 || encoded.bytes.isEmpty()) return
        synchronized(lock) {
            cache[taskId] = CachedTaskSnapshot(
                taskId = taskId,
                encoded = encoded,
                source = source,
                capturedAtMs = capturedAtMs,
            )
        }
    }

    fun get(taskId: Int): CachedTaskSnapshot? = synchronized(lock) {
        cache[taskId]
    }

    fun remove(taskId: Int) {
        synchronized(lock) {
            cache.remove(taskId)
        }
    }

    fun clear() {
        synchronized(lock) {
            cache.clear()
        }
    }

    fun size(): Int = synchronized(lock) { cache.size }

    fun cachedTaskIds(): List<Int> = synchronized(lock) { cache.keys.toList() }

    fun recordTelemetry(message: String) {
        synchronized(lock) {
            telemetry.addLast(message)
            while (telemetry.size > maxTelemetryEntries) {
                telemetry.removeFirst()
            }
        }
    }

    fun getTelemetry(): List<String> = synchronized(lock) { telemetry.toList() }

    companion object {
        val shared = TaskSnapshotCacheStore()
    }
}
