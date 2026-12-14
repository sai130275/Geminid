package com.sai.geminid.camera

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

data class IntervalCapturePlan(
    val cameraId: String,
    val intervalMs: Long,
    val totalPhotos: Int,
    val durationMs: Long,
    val burstSize: Int
)

data class CaptureSessionHistory(
    val sessionId: String,
    val cameraId: String,
    val startedAt: String,
    val endedAt: String?,
    val intervalMs: Long,
    val totalPhotos: Int,
    val durationMs: Long,
    val burstSize: Int,
    val savedPhotos: Int,
    val attemptedBatches: Int,
    val status: String,
    val errors: List<String>
)

data class IntervalCaptureSnapshot(
    val sessionId: String?,
    val cameraId: String?,
    val state: String,
    val savedPhotos: Int,
    val totalPhotos: Int,
    val attemptedBatches: Int,
    val elapsedMs: Long,
    val durationMs: Long,
    val lastError: String?,
    val history: List<CaptureSessionHistory>
) {
    val progress: Float get() = if (totalPhotos <= 0) 0f else (savedPhotos.toFloat() / totalPhotos).coerceIn(0f, 1f)
}

class CaptureSessionStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("geminid_capture_history", Context.MODE_PRIVATE)
    @Synchronized fun read(): List<CaptureSessionHistory> {
        val entries = decode(preferences.getString(KEY, "[]").orEmpty())
        val repaired = entries.map { entry ->
            if (entry.status in setOf("RUNNING", "PAUSED", "STOPPING")) entry.copy(
                endedAt = Instant.now().toString(),
                status = "INTERRUPTED",
                errors = entry.errors + "App process ended before the capture session completed."
            ) else entry
        }
        if (repaired != entries) preferences.edit().putString(KEY, JSONArray().apply { repaired.forEach { put(it.toJson()) } }.toString()).apply()
        return repaired
    }
    @Synchronized fun write(entry: CaptureSessionHistory) {
        // Do not call read() here: read() repairs stale active records on process start,
        // and using it during a live write would mark the current session interrupted.
        val existing = decode(preferences.getString(KEY, "[]").orEmpty())
        val entries = (listOf(entry) + existing.filterNot { it.sessionId == entry.sessionId }).take(25)
        preferences.edit().putString(KEY, JSONArray().apply { entries.forEach { put(it.toJson()) } }.toString()).apply()
    }

    private fun decode(json: String): List<CaptureSessionHistory> = runCatching {
        val array = JSONArray(json)
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            CaptureSessionHistory(
                sessionId = o.getString("sessionId"), cameraId = o.getString("cameraId"),
                startedAt = o.getString("startedAt"), endedAt = o.optString("endedAt").takeIf { it.isNotEmpty() },
                intervalMs = o.optLong("intervalMs"), totalPhotos = o.optInt("totalPhotos"), durationMs = o.optLong("durationMs"),
                burstSize = o.optInt("burstSize", 1), savedPhotos = o.optInt("savedPhotos"), attemptedBatches = o.optInt("attemptedBatches"),
                status = o.optString("status"), errors = o.optJSONArray("errors")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
            )
        }
    }.getOrDefault(emptyList())

    private fun CaptureSessionHistory.toJson() = JSONObject().apply {
        put("sessionId", sessionId); put("cameraId", cameraId); put("startedAt", startedAt)
        put("endedAt", endedAt ?: JSONObject.NULL); put("intervalMs", intervalMs); put("totalPhotos", totalPhotos)
        put("durationMs", durationMs); put("burstSize", burstSize); put("savedPhotos", savedPhotos)
        put("attemptedBatches", attemptedBatches); put("status", status); put("errors", JSONArray(errors))
    }

    companion object { private const val KEY = "sessions_json" }
}

data class StorageSnapshot(val availableBytes: Long, val totalBytes: Long) {
    val availablePercent: Int get() = if (totalBytes <= 0) 0 else ((availableBytes * 100) / totalBytes).toInt()
    fun readableAvailable(): String {
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var value = availableBytes.toDouble()
        var unit = 0
        while (value >= 1024.0 && unit < units.lastIndex) { value /= 1024.0; unit++ }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
    }
}

class StorageMonitor(context: Context) {
    private val path = context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath
    fun snapshot(): StorageSnapshot = runCatching {
        val stats = android.os.StatFs(path)
        StorageSnapshot(stats.availableBytes, stats.totalBytes)
    }.getOrElse { StorageSnapshot(0L, 0L) }
}

class IntervalCaptureEngine(context: Context, private val listener: Listener) {
    interface Listener { fun onUpdate(snapshot: IntervalCaptureSnapshot); fun onError(message: String) }
    private val store = CaptureSessionStore(context)
    private val storageMonitor = StorageMonitor(context)
    private val history = store.read().toMutableList()
    private val thread = HandlerThread("GeminidIntervalScheduler").apply { start() }
    private val handler = Handler(thread.looper)
    @Volatile private var state = "IDLE"
    private var controller: CameraPerformanceController? = null
    private var plan: IntervalCapturePlan? = null
    private var sessionId: String? = null
    private var startedAt: String? = null
    private var startedElapsed = 0L
    private var nextDueElapsed = 0L
    private var nextSequence = 1
    private var savedPhotos = 0
    private var attemptedBatches = 0
    private var consecutiveFailures = 0
    private var inFlight = false
    private var lastError: String? = null
    private val errors = mutableListOf<String>()

    fun currentSnapshot(): IntervalCaptureSnapshot = makeSnapshot()

    fun start(capturePlan: IntervalCapturePlan, cameraController: CameraPerformanceController) {
        handler.post {
            if (state in setOf("RUNNING", "PAUSED", "STOPPING")) {
                listener.onError("A capture session is already active")
                return@post
            }
            if (capturePlan.intervalMs < 500 || capturePlan.totalPhotos < 1 || capturePlan.durationMs < 1_000 || capturePlan.burstSize < 1) {
                listener.onError("Interval, total photo count, duration and burst size must be positive (interval ≥ 0.5 s)")
                return@post
            }
            plan = capturePlan
            controller = cameraController
            sessionId = UUID.randomUUID().toString()
            startedAt = Instant.now().toString()
            startedElapsed = SystemClock.elapsedRealtime()
            nextDueElapsed = startedElapsed
            nextSequence = 1
            savedPhotos = 0
            attemptedBatches = 0
            consecutiveFailures = 0
            inFlight = false
            lastError = null
            errors.clear()
            state = "RUNNING"
            persistHistory(null)
            publish()
            handler.removeCallbacks(progressTicker)
            handler.postDelayed(progressTicker, 1_000L)
            scheduleNext(0)
        }
    }

    fun pause() = handler.post {
        if (state != "RUNNING") return@post
        state = "PAUSED"
        handler.removeCallbacks(nextCapture)
        persistHistory(null)
        publish()
    }

    fun resume() = handler.post {
        if (state != "PAUSED") return@post
        state = "RUNNING"
        persistHistory(null)
        publish()
        if (!inFlight) scheduleNext((nextDueElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }

    fun stop() = handler.post {
        if (state !in setOf("RUNNING", "PAUSED")) return@post
        state = "STOPPING"
        handler.removeCallbacks(nextCapture)
        publish()
        if (!inFlight) finish("STOPPED")
    }

    fun close() {
        handler.post {
            handler.removeCallbacks(nextCapture)
            if (state == "RUNNING" || state == "PAUSED") finish("STOPPED")
            thread.quitSafely()
        }
    }

    private val nextCapture = Runnable { captureNext() }
    private val progressTicker = object : Runnable {
        override fun run() {
            if (state == "RUNNING" || state == "PAUSED" || state == "STOPPING") {
                publish()
                handler.postDelayed(this, 1_000L)
            }
        }
    }

    private fun scheduleNext(delayMs: Long) {
        handler.removeCallbacks(nextCapture)
        handler.postDelayed(nextCapture, delayMs)
    }

    private fun captureNext() {
        val p = plan ?: return
        if (state != "RUNNING" || inFlight) return
        if (storageMonitor.snapshot().availableBytes < MINIMUM_FREE_BYTES) {
            val message = "Capture stopped because less than 128 MB of storage remains. Free space and start a new session."
            lastError = message
            errors += message
            finish("FAILED")
            listener.onError(message)
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - startedElapsed >= p.durationMs || nextSequence > p.totalPhotos) {
            finish("COMPLETED")
            return
        }
        val count = minOf(p.burstSize, p.totalPhotos - nextSequence + 1)
        val sequenceStart = nextSequence
        val batchStart = now
        inFlight = true
        attemptedBatches++
        publish()
        controller?.capture(count, sessionId, sequenceStart) { result ->
            handler.post {
                inFlight = false
                savedPhotos += result.saved.size
                nextSequence += count
                if (result.failures > 0) {
                    consecutiveFailures++
                    val message = result.error ?: "${result.failures} capture(s) failed"
                    lastError = message
                    errors += message
                } else consecutiveFailures = 0
                persistHistory(null)
                publish()
                if (state == "STOPPING") { finish("STOPPED"); return@post }
                if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                    finish("FAILED")
                    listener.onError("Capture stopped after $MAX_CONSECUTIVE_FAILURES consecutive failures. Reconnect the camera and start a new session.")
                    return@post
                }
                if (state != "RUNNING") return@post
                val elapsed = SystemClock.elapsedRealtime() - startedElapsed
                if (nextSequence > p.totalPhotos || elapsed >= p.durationMs) {
                    finish("COMPLETED")
                } else {
                    nextDueElapsed = batchStart + p.intervalMs
                    scheduleNext((nextDueElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                }
            }
        }
    }

    private fun finish(finalState: String) {
        handler.removeCallbacks(nextCapture)
        handler.removeCallbacks(progressTicker)
        state = if (finalState == "COMPLETED" && errors.isNotEmpty()) "COMPLETED_WITH_ERRORS" else finalState
        inFlight = false
        persistHistory(Instant.now().toString())
        publish()
    }

    private fun persistHistory(endedAt: String?) {
        val p = plan ?: return
        val entry = CaptureSessionHistory(
            sessionId = sessionId ?: return,
            cameraId = p.cameraId,
            startedAt = startedAt ?: Instant.now().toString(),
            endedAt = endedAt,
            intervalMs = p.intervalMs,
            totalPhotos = p.totalPhotos,
            durationMs = p.durationMs,
            burstSize = p.burstSize,
            savedPhotos = savedPhotos,
            attemptedBatches = attemptedBatches,
            status = state,
            errors = errors.toList()
        )
        store.write(entry)
        history.removeAll { it.sessionId == entry.sessionId }
        history.add(0, entry)
        if (history.size > 25) history.removeAt(history.lastIndex)
    }

    private fun makeSnapshot(): IntervalCaptureSnapshot {
        val elapsed = if (startedElapsed == 0L) 0L else (SystemClock.elapsedRealtime() - startedElapsed).coerceAtLeast(0)
        return IntervalCaptureSnapshot(sessionId, plan?.cameraId, state, savedPhotos, plan?.totalPhotos ?: 0,
            attemptedBatches, elapsed, plan?.durationMs ?: 0L, lastError, history.toList())
    }

    private fun publish() { listener.onUpdate(makeSnapshot()) }

    companion object {
        private const val MAX_CONSECUTIVE_FAILURES = 3
        private const val MINIMUM_FREE_BYTES = 128L * 1024L * 1024L
    }
}
