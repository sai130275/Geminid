package com.sai.geminid.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.os.StatFs
import android.util.Size
import android.util.Log
import android.view.Surface
import java.time.Instant
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/** Owns one Camera2 device/session. Image acquisition and disk writes run on separate workers. */
class MeteorCaptureController(context: Context, private val listener: Listener) {
    interface Listener {
        fun onMetrics(metrics: MeteorMetrics)
        fun onStatus(message: String)
        fun onError(message: String)
        fun onFrameSaved(frame: SavedMeteorFrame)
        fun onFinished(summary: MeteorRunSummary)
    }

    private val appContext = context.applicationContext
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val cameraThread = HandlerThread("GeminidMeteorCamera").apply { start() }
    private val imageThread = HandlerThread("GeminidMeteorAcquire").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val imageHandler = Handler(imageThread.looper)
    private val mainHandler = Handler(appContext.mainLooper)
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewSurface: Surface? = null
    @Volatile private var config: MeteorRunConfig? = null
    private var sessionReady = false
    private val lifecycle = MeteorLifecycleTracker()
    private var repeatingCapture: Boolean
        get() = lifecycle.repeatingCapture
        set(value) { lifecycle.repeatingCapture = value }
    private var pausedForBackpressure: Boolean
        get() = lifecycle.pausedForBackpressure
        set(value) { lifecycle.pausedForBackpressure = value }
    private var closeWhenDrained = false
    private var generation = 0
    private val finishScheduled = AtomicBoolean(false)
    private val metricsPostScheduled = AtomicBoolean(false)
    @Volatile private var lastMetricsPublishMs = 0L
    @Volatile private var lastFrameUiPublishMs = 0L
    private var state: String
        get() = lifecycle.state
        set(value) { lifecycle.state = value }
    @Volatile private var lastError: String? = null
    @Volatile private var liveIso: Int? = null
    @Volatile private var liveExposureNs: Long? = null
    @Volatile private var pendingImageCount = 0
    @Volatile private var pendingMetadataCount = 0
    @Volatile private var wallStartMs = 0L
    private val frameBufferLimit: Int
        get() {
            val c = config ?: return 4
            val pixels = c.size.width.toLong() * c.size.height
            return when {
                c.format == MeteorFormat.YUV_420_888 -> 3
                pixels > 16_000_000L -> 4
                else -> MeteorStorageWriter.MAX_OUTSTANDING
            }
        }
    private var peakThermalStatus = 0
    private var previousSensorTimestampNs: Long? = null
    private val sequence = AtomicLong(0)
    private data class FrameStart(val sequence: Long, val runId: Long, val elapsedNs: Long)
    private val frameStarts = HashMap<Long, FrameStart>() // camera thread only
    private val sequenceByFrameNumber = ConcurrentHashMap<Long, Long>()
    private val bufferLostSequences = ConcurrentHashMap.newKeySet<Long>()
    private val activeRunId get() = lifecycle.activeRunId
    private val frameStates = ConcurrentHashMap<Long, String>()
    private val pendingCaptureBySequence = ConcurrentHashMap<Long, FrameStart>()
    private val pendingCaptureFrames = AtomicLong(0)
    private val captureSequenceDrained get() = lifecycle.captureSequenceDrained
    private val drainTimeouts = AtomicLong()
    private val peakQueueDepth = AtomicInteger()
    private var drainTimeoutRunnable: Runnable? = null
    private var lastDrainProgressCount = -1L
    private val recentStartTimes = ArrayDeque<Long>() // camera thread only
    private val pendingImages = LinkedHashMap<Long, PendingImage>() // image thread only
    private val metadataByTimestamp = HashMap<Long, MeteorFrameMetadata>() // image thread only
    private val intervalsMs = ConcurrentLinkedDeque<Double>()
    private val requestLatenciesMs = ConcurrentLinkedDeque<Double>()
    private val processingLatenciesMs = ConcurrentLinkedDeque<Double>()
    private val deliveryLatenciesMs = ConcurrentLinkedDeque<Double>()
    private val saveLatenciesMs = ConcurrentLinkedDeque<Double>()
    private var metricsTicker: Runnable? = null

    private val repeatingRequestsSubmitted = AtomicLong()
    private val capturesStarted = AtomicLong()
    private val resultsReceived = AtomicLong()
    private val imagesAcquired = AtomicLong()
    private val framesSaved = AtomicLong()
    private val captureFailures = AtomicLong()
    private val bufferLosses = AtomicLong()
    private val saveFailures = AtomicLong()
    private val unmatchedImages = AtomicLong()
    private val backpressurePauses = AtomicLong()
    private val bytesSaved = AtomicLong()

    private data class PendingImage(val image: OwnedMeteorImage, val arrivedElapsedNs: Long)

    private val storageWriter = MeteorStorageWriter(appContext, object : MeteorStorageWriter.Listener {
        override fun onSaved(frame: SavedMeteorFrame, byteCount: Long, saveLatencyMs: Double) {
            if (frame.metadata.runId != activeRunId.get()) return
            framesSaved.incrementAndGet()
            frameStates[frame.metadata.sequence] = "saved"
            Log.i(TAG, "seq=${frame.metadata.sequence} run=${frame.metadata.runId} stage=saved")
            bytesSaved.addAndGet(byteCount)
            addBounded(saveLatenciesMs, saveLatencyMs)
            frame.metadata.imageProcessingLatencyMs?.let { addBounded(processingLatenciesMs, it) }
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameUiPublishMs >= 500L) {
                lastFrameUiPublishMs = now
                mainHandler.post { listener.onFrameSaved(frame) }
            }
            imageHandler.post { drainImages(); maybeFinishStop(); maybeResumeRepeating() }
            publishMetrics()
        }

        override fun onFailure(metadata: MeteorFrameMetadata, message: String) {
            if (metadata.runId != activeRunId.get()) return
            saveFailures.incrementAndGet()
            frameStates[metadata.sequence] = "save_failed"
            Log.e(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=save_failed $message")
            lastError = message
            mainHandler.post { listener.onError(message) }
            imageHandler.post { drainImages(); maybeFinishStop(); maybeResumeRepeating() }
            publishMetrics()
            stopCapture("STORAGE_ERROR")
        }

        override fun onCapacityAvailable() {
            imageHandler.post {
                drainImages()
                maybeFinishStop()
                maybeResumeRepeating()
            }
        }
    })

    fun availableCameraIds(): List<String> = cameraManager.cameraIdList.filter { it == "0" || it == "2" }

    fun profile(cameraId: String): MeteorCameraProfile {
        val c = cameraManager.getCameraCharacteristics(cameraId)
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        fun outputs(format: Int): List<MeteorOutputSize> = map?.getOutputSizes(format)?.map { size ->
            MeteorOutputSize(size, map.getOutputMinFrameDuration(format, size), map.getOutputStallDuration(format, size))
        }?.sortedByDescending { it.size.width.toLong() * it.size.height } ?: emptyList()
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
        val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_BACK -> "Back"
            CameraCharacteristics.LENS_FACING_FRONT -> "Front"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
            else -> "Unknown"
        }
        val level = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
            else -> "Unknown"
        }
        return MeteorCameraProfile(
            cameraId, facing, level,
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps,
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps,
            outputs(ImageFormat.JPEG), outputs(ImageFormat.YUV_420_888),
            c.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.toList().orEmpty(),
            CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO in caps,
            c.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION)
        )
    }

    @SuppressLint("MissingPermission")
    fun openPreview(config: MeteorRunConfig, preview: Surface) {
        cameraHandler.post {
            if (state in setOf("RUNNING", "DRAINING")) {
                mainHandler.post { listener.onError("Stop Meteor Mode before changing camera or output settings") }
                return@post
            }
            if (!preview.isValid) {
                state = "WAITING_FOR_PREVIEW"
                mainHandler.post { listener.onStatus("Waiting for a valid preview surface") }
                publishMetrics()
                return@post
            }
            generation++
            val token = generation
            state = "OPENING"
            lastError = null
            liveIso = null
            liveExposureNs = null
            this.config = config
            previewSurface = preview
            sessionReady = false
            closeCurrentSession()
            publishMetrics()
            try {
                val characteristics = cameraManager.getCameraCharacteristics(config.cameraId)
                val expectedFormat = config.format.imageFormat
                val supported = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?.getOutputSizes(expectedFormat).orEmpty().any { it == config.size }
                require(supported) { "${config.size.width}×${config.size.height} ${config.format} is not advertised by camera ${config.cameraId}" }
                reader = ImageReader.newInstance(config.size.width, config.size.height, expectedFormat, IMAGE_READER_MAX_IMAGES).apply {
                    setOnImageAvailableListener({ source -> onImageAvailable(source) }, imageHandler)
                }
                cameraManager.openCamera(config.cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(opened: CameraDevice) {
                        if (token != generation) { opened.close(); return }
                        if (!preview.isValid) {
                            opened.close()
                            camera = null
                            sessionReady = false
                            state = "WAITING_FOR_PREVIEW"
                            mainHandler.post { listener.onStatus("Preview surface ended before camera session setup") }
                            publishMetrics()
                            return
                        }
                        camera = opened
                        try {
                            val imageSurface = reader?.surface ?: error("ImageReader surface unavailable")
                            opened.createCaptureSession(listOf(preview, imageSurface), object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(configured: CameraCaptureSession) {
                                    if (token != generation) { configured.close(); return }
                                    if (!preview.isValid) {
                                        configured.close()
                                        sessionReady = false
                                        state = "WAITING_FOR_PREVIEW"
                                        mainHandler.post { listener.onStatus("Preview surface ended during camera session setup") }
                                        publishMetrics()
                                        return
                                    }
                                    session = configured
                                    sessionReady = true
                                    try {
                                        state = "STARTING_PREVIEW"
                                        startPreviewRepeating(configured, opened, preview, characteristics, token, config)
                                        mainHandler.post { listener.onStatus("Starting camera ${config.cameraId} preview…") }
                                    } catch (e: Exception) { reportError("Could not start preview: ${describe(e)}") }
                                    publishMetrics()
                                }
                                override fun onConfigureFailed(failed: CameraCaptureSession) {
                                    if (token != generation || !preview.isValid) {
                                        failed.close()
                                        if (token == generation) {
                                            sessionReady = false
                                            state = "WAITING_FOR_PREVIEW"
                                            mainHandler.post { listener.onStatus("Preview surface ended during camera session setup") }
                                            publishMetrics()
                                        }
                                        return
                                    }
                                    reportError("Camera ${config.cameraId} rejected ${config.size.width}×${config.size.height} ${config.format} with preview. Choose a smaller supported size.")
                                    failed.close()
                                }
                            }, cameraHandler)
                        } catch (e: Exception) {
                            runCatching { opened.close() }; camera = null
                            if (!preview.isValid) {
                                state = "WAITING_FOR_PREVIEW"
                                sessionReady = false
                                mainHandler.post { listener.onStatus("Preview surface ended during camera session setup") }
                                publishMetrics()
                                return
                            }
                            reportError("Could not configure Camera2 session: ${describe(e)}")
                        }
                    }
                    override fun onDisconnected(disconnected: CameraDevice) {
                        disconnected.close()
                        if (token != generation) return
                        val wasRunning = state == "RUNNING"
                        camera = null; sessionReady = false
                        reportError("Camera ${config.cameraId} disconnected")
                        if (wasRunning) stopCapture("CAMERA_DISCONNECTED")
                    }
                    override fun onError(failed: CameraDevice, error: Int) {
                        failed.close()
                        if (token != generation) return
                        val wasRunning = state == "RUNNING"
                        camera = null; sessionReady = false
                        reportError("Camera ${config.cameraId} failed with Camera2 error $error")
                        if (wasRunning) stopCapture("CAMERA_ERROR")
                    }
                }, cameraHandler)
            } catch (e: Exception) { reportError("Could not open camera ${config.cameraId}: ${describe(e)}") }
        }
    }

    fun startCapture() {
        cameraHandler.post {
            val c = config
            val device = camera
            val activeSession = session
            val output = reader?.surface
            if (!sessionReady || c == null || device == null || activeSession == null || output == null) {
                reportError("Camera session is not ready")
                return@post
            }
            if (state == "RUNNING" || state == "DRAINING") return@post
            val freeBytes = runCatching { StatFs(appContext.getExternalFilesDir(null)?.absolutePath ?: appContext.filesDir.absolutePath).availableBytes }.getOrDefault(0L)
            if (freeBytes < MINIMUM_FREE_BYTES) {
                reportError("Meteor capture requires at least 256 MB free. Free storage before starting.")
                return@post
            }
            resetRunMetrics()
            finishScheduled.set(false)
            drainTimeoutRunnable?.let(imageHandler::removeCallbacks)
            drainTimeoutRunnable = null
            val (runId, seqGen) = lifecycle.beginRun()
            frameStates.clear()
            pendingCaptureBySequence.clear()
            pendingCaptureFrames.set(0)
            drainTimeouts.set(0)
            peakQueueDepth.set(0)
            lastDrainProgressCount = -1L
            wallStartMs = SystemClock.elapsedRealtime()
            closeWhenDrained = false
            try {
                val request = createStillRequest(device, output, c)
                activeSession.setRepeatingRequest(request, captureCallbackFor(runId, seqGen), cameraHandler)
                repeatingRequestsSubmitted.incrementAndGet()
                scheduleMetricsTicker()
                mainHandler.post { listener.onStatus("Meteor Mode running · originals are saved in the background") }
                publishMetrics()
            } catch (e: Exception) {
                repeatingCapture = false
                state = "ERROR"
                reportError("Could not start continuous capture: ${describe(e)}")
            }
        }
    }

    fun stopCapture() = stopCapture("USER_STOP")

    private fun stopCapture(reason: String) {
        cameraHandler.post {
            if (!lifecycle.beginStop()) return@post
            metricsTicker?.let(cameraHandler::removeCallbacks)
            runCatching { session?.stopRepeating() }.onFailure { lastError = "stopRepeating: ${describe(it)}" }
            closeWhenDrained = reason != "USER_STOP"
            val runId = activeRunId.get()
            imageHandler.post { drainImages(); maybeFinishStop() }
            scheduleDrainTimeout(runId, STOP_DRAIN_TIMEOUT_MS)
            mainHandler.post { listener.onStatus(if (reason == "USER_STOP") "Stopping · flushing captured originals" else "Stopping after camera error") }
            publishMetrics()
        }
    }

    fun close() {
        cameraHandler.post {
            if (state == "RUNNING" || state == "DRAINING") {
                lifecycle.beginStop()
                runCatching { session?.stopRepeating() }
                closeWhenDrained = true
                val runId = activeRunId.get()
                imageHandler.post { drainImages(); maybeFinishStop() }
                scheduleDrainTimeout(runId, STOP_DRAIN_TIMEOUT_MS)
            } else {
                generation++
                closeCurrentSession()
                storageWriter.shutdown()
                cameraThread.quitSafely()
                imageThread.quitSafely()
            }
        }
    }

    fun currentMetrics(): MeteorMetrics = buildMetrics()

    private fun captureCallbackFor(runId: Long, seqGen: Long) = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureStarted(s: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frameNumber: Long) {
            if (runId != activeRunId.get()) return
            val elapsed = SystemClock.elapsedRealtimeNanos()
            val seq = sequence.incrementAndGet()
            val started = FrameStart(seq, runId, elapsed)
            frameStarts[frameNumber] = started
            sequenceByFrameNumber[frameNumber] = seq
            pendingCaptureBySequence[seq] = started
            pendingCaptureFrames.incrementAndGet()
            frameStates[seq] = "requested"
            capturesStarted.incrementAndGet()
            Log.i(TAG, "seq=$seq run=$runId frame=$frameNumber stage=requested")
            synchronized(recentStartTimes) {
                recentStartTimes.addLast(elapsed)
                while (recentStartTimes.isNotEmpty() && elapsed - recentStartTimes.first() > FPS_WINDOW_NS) recentStartTimes.removeFirst()
            }
            publishMetrics()
        }

        override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (runId != activeRunId.get()) return
            resultsReceived.incrementAndGet()
            val callbackNs = SystemClock.elapsedRealtimeNanos()
            val sensorNs = result.get(CaptureResult.SENSOR_TIMESTAMP)
            val start = frameStarts.remove(result.frameNumber)
            val seq = start?.sequence ?: sequenceByFrameNumber[result.frameNumber] ?: sequence.incrementAndGet()
            val latency = start?.let { (callbackNs - it.elapsedNs) / 1_000_000.0 }
            frameStates[seq] = "result_received"
            Log.i(TAG, "seq=$seq run=$runId frame=${result.frameNumber} stage=result_received sensorNs=$sensorNs")
            if (latency != null) addBounded(requestLatenciesMs, latency)
            val delta = sensorNs?.let { current -> previousSensorTimestampNs?.let { current - it } }
            if (sensorNs != null) {
                if (delta != null && delta > 0) addBounded(intervalsMs, delta / 1_000_000.0)
                previousSensorTimestampNs = sensorNs
            }
            if (sensorNs == null) {
                if (start != null && pendingCaptureBySequence.remove(start.sequence) != null) pendingCaptureFrames.decrementAndGet()
                unmatchedImages.incrementAndGet()
                frameStates[seq] = "failed_no_sensor_timestamp"
                captureFailures.incrementAndGet()
                imageHandler.post { maybeFinishStop() }
                publishMetrics()
                return
            }
            val cfg = config ?: run {
                if (start != null && pendingCaptureBySequence.remove(start.sequence) != null) pendingCaptureFrames.decrementAndGet()
                imageHandler.post { maybeFinishStop() }
                return
            }
            val metadata = MeteorFrameMetadata(
                cameraId = cfg.cameraId, captureTimestamp = Instant.now().toString(), sensorTimestampNs = sensorNs,
                actualExposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME), actualIso = result.get(CaptureResult.SENSOR_SENSITIVITY),
                afMode = result.get(CaptureResult.CONTROL_AF_MODE), afState = result.get(CaptureResult.CONTROL_AF_STATE),
                aeState = result.get(CaptureResult.CONTROL_AE_STATE), width = cfg.size.width, height = cfg.size.height,
                sequence = seq, runId = runId, frameNumber = result.frameNumber, intervalFromPreviousNs = delta,
                requestLatencyMs = latency, resultCallbackElapsedRealtimeNs = callbackNs,
                imageProcessingLatencyMs = null, imageDeliveryLatencyMs = null,
                jpegQualityRequested = if (cfg.format == MeteorFormat.JPEG) cfg.jpegQuality else null,
                noiseReductionModeRequested = cfg.noiseReductionMode,
                requestStartElapsedRealtimeNs = start?.elapsedNs
            )
            liveIso = metadata.actualIso
            liveExposureNs = metadata.actualExposureNs
            imageHandler.post {
                if (runId != activeRunId.get()) return@post
                val pending = pendingImages.remove(sensorNs)
                if (pending != null) {
                    // The image arrived first. Consume this metadata directly; retaining it in the timestamp
                    // map double-counted completed frames and made stop wait forever.
                    frameStates[seq] = "image_received"
                    Log.i(TAG, "seq=$seq run=$runId stage=image_matched_pending_image sensorNs=$sensorNs")
                    submitToWriter(pending, metadata)
                } else {
                    metadataByTimestamp[sensorNs] = metadata
                    Log.i(TAG, "seq=$seq run=$runId stage=result_waiting_image sensorNs=$sensorNs")
                }
                if (start != null && pendingCaptureBySequence.remove(start.sequence) != null) {
                    pendingCaptureFrames.decrementAndGet()
                }
                pendingImageCount = pendingImages.size
                pendingMetadataCount = metadataByTimestamp.size
                drainImages()
                maybeFinishStop()
            }
            publishMetrics()
        }

        override fun onCaptureFailed(s: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
            if (runId != activeRunId.get()) return
            captureFailures.incrementAndGet()
            val start = frameStarts.remove(failure.frameNumber)
            val seq = start?.sequence ?: sequenceByFrameNumber[failure.frameNumber] ?: sequence.incrementAndGet()
            if (start != null && pendingCaptureBySequence.remove(start.sequence) != null) {
                pendingCaptureFrames.decrementAndGet()
            }
            frameStates[seq] = "capture_failed"
            Log.e(TAG, "seq=$seq run=$runId frame=${failure.frameNumber} stage=capture_failed reason=${failure.reason}")
            lastError = "Camera2 capture failed (reason ${failure.reason})"
            mainHandler.post { listener.onError(lastError ?: "Camera2 capture failed") }
            if (state == "DRAINING") imageHandler.post { maybeFinishStop() }
            publishMetrics()
        }

        override fun onCaptureBufferLost(s: CameraCaptureSession, request: CaptureRequest, target: Surface, frameNumber: Long) {
            if (runId != activeRunId.get()) return
            if (target != reader?.surface) return
            bufferLosses.incrementAndGet()
            val seq = frameStarts[frameNumber]?.sequence ?: sequenceByFrameNumber[frameNumber] ?: sequence.incrementAndGet()
            frameStates[seq] = "buffer_lost"
            bufferLostSequences.add(seq)
            Log.e(TAG, "seq=$seq run=$runId frame=$frameNumber stage=buffer_lost")
            lastError = "Camera2 reported output buffer loss at frame $frameNumber"
            mainHandler.post { listener.onError(lastError ?: "Camera2 output buffer lost") }
            publishMetrics()
        }

        override fun onCaptureSequenceCompleted(s: CameraCaptureSession, sequenceId: Int, frameNumber: Long) {
            when (lifecycle.onSequenceCompleted(runId, seqGen)) {
                MeteorLifecycleTracker.SequenceEndAction.IGNORE_STALE -> {
                    Log.i(TAG, "run=$runId seqGen=$seqGen stage=stale_sequence_completed_ignored lastFrame=$frameNumber")
                }
                MeteorLifecycleTracker.SequenceEndAction.INTENTIONAL_PAUSE_COMPLETE -> {
                    Log.i(TAG, "run=$runId seqGen=$seqGen stage=intentional_pause_sequence_completed lastFrame=$frameNumber pendingStarts=${frameStarts.size}")
                }
                MeteorLifecycleTracker.SequenceEndAction.UNEXPECTED_STOP -> {
                    Log.w(TAG, "run=$runId seqGen=$seqGen stage=unexpected_sequence_completed lastFrame=$frameNumber pendingStarts=${frameStarts.size}")
                    lastError = "Camera2 repeating capture sequence ended unexpectedly at frame $frameNumber. Captured frames are being flushed."
                    mainHandler.post { listener.onError(lastError ?: "Camera2 capture sequence ended unexpectedly") }
                    stopCapture("UNEXPECTED_SEQUENCE_END")
                }
                MeteorLifecycleTracker.SequenceEndAction.DRAIN_COMPLETE -> {
                    Log.i(TAG, "run=$runId seqGen=$seqGen stage=capture_sequence_completed lastFrame=$frameNumber pendingStarts=${frameStarts.size}")
                    imageHandler.post { drainImages(); maybeFinishStop() }
                }
            }
        }

        override fun onCaptureSequenceAborted(s: CameraCaptureSession, sequenceId: Int) {
            when (lifecycle.onSequenceAborted(runId, seqGen)) {
                MeteorLifecycleTracker.SequenceEndAction.IGNORE_STALE -> {
                    Log.i(TAG, "run=$runId seqGen=$seqGen stage=stale_sequence_aborted_ignored sequenceId=$sequenceId")
                }
                MeteorLifecycleTracker.SequenceEndAction.INTENTIONAL_PAUSE_COMPLETE -> {
                    Log.i(TAG, "run=$runId seqGen=$seqGen stage=intentional_pause_sequence_aborted sequenceId=$sequenceId pendingStarts=${frameStarts.size}")
                }
                MeteorLifecycleTracker.SequenceEndAction.UNEXPECTED_STOP -> {
                    Log.e(TAG, "run=$runId seqGen=$seqGen stage=capture_sequence_aborted sequenceId=$sequenceId pendingStarts=${frameStarts.size}")
                    lastError = "Camera2 aborted the repeating capture sequence. Captured frames are being flushed."
                    mainHandler.post { listener.onError(lastError ?: "Camera2 capture sequence aborted") }
                    stopCapture("UNEXPECTED_SEQUENCE_ABORT")
                }
                MeteorLifecycleTracker.SequenceEndAction.DRAIN_COMPLETE -> {
                    Log.e(TAG, "run=$runId seqGen=$seqGen stage=capture_sequence_aborted sequenceId=$sequenceId pendingStarts=${frameStarts.size}")
                    imageHandler.post { drainImages(); maybeFinishStop() }
                }
            }
        }
    }

    private fun createStillRequest(device: CameraDevice, output: Surface, c: MeteorRunConfig): CaptureRequest {
        val chars = cameraManager.getCameraCharacteristics(c.cameraId)
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet().orEmpty()
        val noiseModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)?.toSet().orEmpty()
        return device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
            addTarget(output)
            previewSurface?.let { addTarget(it) }
            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            if (CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in afModes) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            if (c.format == MeteorFormat.JPEG) set(CaptureRequest.JPEG_QUALITY, c.jpegQuality.coerceIn(1, 100).toByte())
            c.noiseReductionMode?.takeIf { it in noiseModes }?.let { set(CaptureRequest.NOISE_REDUCTION_MODE, it) }
        }.build()
    }

    private fun startPreviewRepeating(
        activeSession: CameraCaptureSession,
        device: CameraDevice,
        surface: Surface,
        chars: CameraCharacteristics,
        token: Int,
        cfg: MeteorRunConfig
    ) {
        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet().orEmpty()
        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            if (CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE in afModes) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }.build()
        var lastPreviewPublishMs = 0L
        activeSession.setRepeatingRequest(request, object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(s: CameraCaptureSession, req: CaptureRequest, result: TotalCaptureResult) {
                if (token != generation) return
                liveIso = result.get(CaptureResult.SENSOR_SENSITIVITY)
                liveExposureNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                val now = SystemClock.elapsedRealtime()
                if (state == "STARTING_PREVIEW" || state == "OPENING") {
                    lastError = null
                    state = "READY"
                    lastPreviewPublishMs = now
                    mainHandler.post { listener.onStatus("Camera ${cfg.cameraId} ready · ${cfg.size.width}×${cfg.size.height} ${cfg.format}") }
                    publishMetrics()
                } else if (state == "READY" && now - lastPreviewPublishMs >= 1_000L) {
                    lastPreviewPublishMs = now
                    publishMetrics()
                }
            }
        }, cameraHandler)
    }

    private fun onImageAvailable(source: ImageReader) {
        if (source !== reader) {
            // A reader callback may race a camera switch. Drain and close only that retired reader's buffers.
            runCatching { while (true) (source.acquireNextImage() ?: break).close() }
            Log.w(TAG, "stage=stale_reader_image_closed")
            return
        }
        drainImages(source)
        maybeFinishStop()
    }

    private fun drainImages(source: ImageReader? = reader): Boolean {
        val activeReader = source ?: return true
        var readerEmpty = false
        // Retry image/result pairs held when the bounded writer queue was full. Keep both halves
        // until a worker accepts the image; otherwise a capacity callback could never make progress.
        for (timestamp in pendingImages.keys.toList()) {
            if (!storageWriter.hasCapacity) break
            val metadata = metadataByTimestamp[timestamp] ?: continue
            val pending = pendingImages.remove(timestamp) ?: continue
            metadataByTimestamp.remove(timestamp)
            submitToWriter(pending, metadata)
        }
        val acquisitionLimit = if (state == "DRAINING") IMAGE_READER_MAX_IMAGES else frameBufferLimit
        while (storageWriter.outstanding + pendingImages.size + metadataByTimestamp.size < acquisitionLimit) {
            val image = try { activeReader.acquireNextImage() } catch (e: Exception) {
                lastError = "ImageReader acquisition failed: ${describe(e)}"
                mainHandler.post { listener.onError(lastError ?: "ImageReader acquisition failed") }
                null
            }
            if (image == null) {
                readerEmpty = true
                break
            }
            imagesAcquired.incrementAndGet()
            val ts = image.timestamp
            val pending = PendingImage(OwnedMeteorImage(image), SystemClock.elapsedRealtimeNanos())
            val metadata = metadataByTimestamp.remove(ts)
            if (metadata == null) {
                pendingImages[ts] = pending
                Log.i(TAG, "sensorNs=$ts stage=image_received awaiting_result")
            } else {
                frameStates[metadata.sequence] = "image_received"
                Log.i(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=image_received sensorNs=$ts")
                submitToWriter(pending, metadata)
            }
        }
        pendingImageCount = pendingImages.size
        pendingMetadataCount = metadataByTimestamp.size
        if (storageWriter.outstanding + pendingImages.size + metadataByTimestamp.size >= highWaterMark()) pauseForBackpressure()
        publishMetrics()
        return readerEmpty
    }

    private fun submitToWriter(pending: PendingImage, metadata: MeteorFrameMetadata) {
        val delivery = metadata.requestStartElapsedRealtimeNs?.let { (pending.arrivedElapsedNs - it) / 1_000_000.0 } ?: 0.0
        val frame = metadata.copy(imageProcessingLatencyMs = null, imageDeliveryLatencyMs = delivery.coerceAtLeast(0.0))
        val fmt = config?.format ?: MeteorFormat.JPEG
        if (!storageWriter.submit(pending.image, frame, fmt)) {
            frameStates[metadata.sequence] = "image_received_waiting_writer"
            val timestamp = frame.sensorTimestampNs ?: pending.image.image.timestamp
            pendingImages[timestamp] = pending
            metadataByTimestamp[timestamp] = frame
            pendingImageCount = pendingImages.size
            pendingMetadataCount = metadataByTimestamp.size
            pauseForBackpressure()
        } else {
            addBounded(deliveryLatenciesMs, frame.imageDeliveryLatencyMs ?: 0.0)
            frameStates[metadata.sequence] = "queued"
            Log.i(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=queued writerOutstanding=${storageWriter.outstanding}")
        }
    }

    private fun pauseForBackpressure() {
        cameraHandler.post {
            if (lifecycle.pauseForBackpressure()) {
                backpressurePauses.incrementAndGet()
                runCatching { session?.stopRepeating() }.onFailure { lastError = "Could not pause for storage backpressure: ${describe(it)}" }
                mainHandler.post { listener.onStatus("Capture rate limited briefly while queued originals are written") }
                publishMetrics()
            }
        }
    }

    private fun maybeResumeRepeating() {
        cameraHandler.post {
            if (state != "RUNNING" || !pausedForBackpressure || storageWriter.outstanding + pendingImageCount + pendingMetadataCount > lowWaterMark()) return@post
            val activeSession = session ?: return@post
            val c = config ?: return@post
            val device = camera ?: return@post
            val output = reader?.surface ?: return@post
            val nextSeqGen = lifecycle.beginResumeRepeating() ?: return@post
            try {
                activeSession.setRepeatingRequest(createStillRequest(device, output, c), captureCallbackFor(activeRunId.get(), nextSeqGen), cameraHandler)
                repeatingRequestsSubmitted.incrementAndGet()
                lifecycle.finishResumeRepeating(true)
                mainHandler.post { listener.onStatus("Meteor Mode running") }
                publishMetrics()
            } catch (e: Exception) {
                reportError("Could not resume capture after backpressure: ${describe(e)}")
                stopCapture("CAMERA_ERROR")
            }
        }
    }

    private fun maybeFinishStop() {
        val readerEmpty = if (state == "DRAINING" && captureSequenceDrained.get() && pendingCaptureFrames.get() <= 0L) {
            drainImages(reader)
        } else {
            false
        }
        if (!lifecycle.canFinishStop(pendingCaptureFrames.get(), readerEmpty, pendingImages.isEmpty(), metadataByTimestamp.isEmpty(), storageWriter.outstanding)) return
        finishStop()
    }

    private fun scheduleDrainTimeout(expectedRunId: Long, delayMs: Long) {
        imageHandler.post {
            drainTimeoutRunnable?.let(imageHandler::removeCallbacks)
            val runnable = Runnable { handleDrainTimeout(expectedRunId) }
            drainTimeoutRunnable = runnable
            imageHandler.postDelayed(runnable, delayMs)
        }
    }

    /** One reconciliation pass, followed by writer grace checks while writer tasks are making progress. */
    private fun handleDrainTimeout(expectedRunId: Long) {
        if (expectedRunId != activeRunId.get() || state != "DRAINING") return
        val count = drainTimeouts.incrementAndGet()
        val failedBefore = captureFailures.get() + saveFailures.get() + unmatchedImages.get()
        val source = reader
        if (source != null) {
            while (true) {
                val image = runCatching { source.acquireNextImage() }.getOrNull() ?: break
                imagesAcquired.incrementAndGet()
                val timestamp = image.timestamp
                val pending = PendingImage(OwnedMeteorImage(image), SystemClock.elapsedRealtimeNanos())
                val metadata = metadataByTimestamp.remove(timestamp)
                if (metadata == null) {
                    pendingImages[timestamp] = pending
                    Log.i(TAG, "sensorNs=$timestamp stage=drain_timeout_image_retained_for_match")
                } else {
                    Log.i(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=drain_timeout_image_matched")
                    submitToWriter(pending, metadata)
                }
            }
        }
        for ((timestamp, pending) in pendingImages.toMap()) {
            val metadata = metadataByTimestamp[timestamp]
            if (metadata != null) continue // keep matched pair bounded and retry it as writer slots free
            unmatchedImages.incrementAndGet()
            Log.e(TAG, "sensorNs=$timestamp stage=drain_timeout_unmatched_image_closed")
            runCatching { pending.image.closeOnce() }
            pendingImages.remove(timestamp)
        }
        for ((timestamp, metadata) in metadataByTimestamp.toMap()) {
            if (pendingImages.containsKey(timestamp)) continue
            if (metadata.sequence in bufferLostSequences) {
                frameStates[metadata.sequence] = "buffer_lost"
            } else {
                saveFailures.incrementAndGet()
                frameStates[metadata.sequence] = "failed_image_never_arrived"
                Log.e(TAG, "seq=${metadata.sequence} run=${metadata.runId} sensorNs=${metadata.sensorTimestampNs} stage=drain_timeout_image_never_arrived")
            }
            metadataByTimestamp.remove(timestamp)
        }
        pendingCaptureBySequence.values.forEach { started ->
            captureFailures.incrementAndGet()
            frameStates[started.sequence] = "failed_result_never_arrived"
            Log.e(TAG, "seq=${started.sequence} run=${started.runId} stage=drain_timeout_result_never_arrived")
        }
        pendingCaptureBySequence.clear()
        pendingCaptureFrames.set(0)
        captureSequenceDrained.set(true)
        pendingImageCount = pendingImages.size
        pendingMetadataCount = metadataByTimestamp.size
        val failedAfter = captureFailures.get() + saveFailures.get() + unmatchedImages.get()
        if (failedAfter > failedBefore) {
            lastError = "Capture drain timed out after ${STOP_DRAIN_TIMEOUT_MS / 1000}s; explicitly accounted for ${failedAfter - failedBefore} missing or unmatched frame(s)."
            mainHandler.post { listener.onError(lastError ?: "Capture drain timed out") }
        }
        val hasPendingPairs = pendingImages.isNotEmpty() && metadataByTimestamp.keys.any { it in pendingImages }
        val inWriterQueued = frameStates.filterValues { it == "queued" }.keys
        val currentProgress = framesSaved.get() + saveFailures.get()
        if ((storageWriter.outstanding > 0 || hasPendingPairs) && (count == 1L || (storageWriter.outstanding > 0 && currentProgress > lastDrainProgressCount))) {
            lastDrainProgressCount = currentProgress
            if (count == 1L) {
                lastError = "Drain timeout: ${storageWriter.outstanding} save operation(s) and ${pendingImages.size} retained image(s) remain. Waiting for active writer completion."
                mainHandler.post { listener.onError(lastError ?: "Storage drain is slow") }
            }
            scheduleDrainTimeout(expectedRunId, FINAL_WRITER_GRACE_MS)
            publishMetrics()
            return
        }
        if (storageWriter.outstanding > 0) {
            inWriterQueued.forEach { seq -> frameStates[seq] = "failed_writer_timeout"; saveFailures.incrementAndGet() }
            lastError = "Final drain timeout: ${storageWriter.outstanding} writer operation(s) did not finish. Affected sequence(s): ${inWriterQueued.joinToString()}."
            Log.e(TAG, lastError!!)
        }
        if (hasPendingPairs) {
            for ((timestamp, pending) in pendingImages.toMap()) {
                val metadata = metadataByTimestamp.remove(timestamp) ?: continue
                frameStates[metadata.sequence] = "failed_writer_timeout"
                saveFailures.incrementAndGet()
                runCatching { pending.image.closeOnce() }
                pendingImages.remove(timestamp)
                Log.e(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=final_drain_writer_timeout")
            }
            lastError = "Final drain timeout: retained image/result pairs could not enter the writer queue."
        }
        pendingImageCount = pendingImages.size
        pendingMetadataCount = metadataByTimestamp.size
        finishStop()
    }

    private fun finishStop() {
        if (!finishScheduled.compareAndSet(false, true)) return
        drainTimeoutRunnable?.let(imageHandler::removeCallbacks)
        drainTimeoutRunnable = null
        val c = config ?: return
        val summary = buildSummary(c)
        cameraHandler.post {
            val runToClose = lifecycle.finishRun(lastError != null)
            runCatching {
                val device = camera
                val activeSession = session
                val surface = previewSurface
                if (device != null && activeSession != null && surface != null) {
                    val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(surface)
                        set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                    }.build()
                    activeSession.setRepeatingRequest(request, null, cameraHandler)
                }
            }.onFailure { lastError = "Preview resume failed: ${describe(it)}" }
            metricsTicker?.let(cameraHandler::removeCallbacks)
            mainHandler.post {
                listener.onFinished(summary)
                listener.onStatus("Meteor Mode ${state.lowercase()} · requested ${summary.captureStarted}, results ${summary.resultsReceived}, images ${summary.imagesAcquired}, saved ${summary.framesSaved}, failed ${summary.droppedFrames}; run $runToClose")
            }
            publishMetrics()
            if (closeWhenDrained) {
                generation++
                closeCurrentSession()
                storageWriter.shutdown()
                cameraThread.quitSafely(); imageThread.quitSafely()
            }
        }
    }

    private fun closeCurrentSession() {
        sessionReady = false
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }; session = null
        runCatching { camera?.close() }; camera = null
        runCatching { reader?.setOnImageAvailableListener(null, null); reader?.close() }; reader = null
        repeatingCapture = false
    }

    private fun resetRunMetrics() {
        repeatingRequestsSubmitted.set(0)
        capturesStarted.set(0); resultsReceived.set(0); imagesAcquired.set(0); framesSaved.set(0)
        captureFailures.set(0); bufferLosses.set(0); saveFailures.set(0); unmatchedImages.set(0)
        backpressurePauses.set(0); bytesSaved.set(0)
        intervalsMs.clear(); requestLatenciesMs.clear(); processingLatenciesMs.clear(); deliveryLatenciesMs.clear(); saveLatenciesMs.clear()
        frameStarts.clear(); sequenceByFrameNumber.clear(); bufferLostSequences.clear()
        synchronized(recentStartTimes) { recentStartTimes.clear() }; previousSensorTimestampNs = null
        pendingImages.values.forEach { runCatching { it.image.closeOnce() } }; pendingImages.clear()
        metadataByTimestamp.clear(); pendingImageCount = 0; pendingMetadataCount = 0
        peakThermalStatus = thermalStatus(); lastError = null
    }

    private fun scheduleMetricsTicker() {
        val ticker = object : Runnable {
            override fun run() {
                if (state == "RUNNING" || state == "DRAINING") {
                    peakThermalStatus = max(peakThermalStatus, thermalStatus())
                    if (state == "RUNNING" && availableStorageBytes() < MINIMUM_FREE_BYTES) {
                        lastError = "Capture stopped because storage dropped below 256 MB free."
                        stopCapture("LOW_STORAGE")
                    }
                    publishMetrics()
                    cameraHandler.postDelayed(this, 1_000)
                }
            }
        }
        metricsTicker = ticker
        cameraHandler.postDelayed(ticker, 1_000)
    }

    private fun publishMetrics() {
        val queuedNow = storageWriter.outstanding + pendingImageCount + pendingMetadataCount
        peakQueueDepth.accumulateAndGet(queuedNow) { previous, current -> max(previous, current) }
        val now = SystemClock.elapsedRealtime()
        if (state == "RUNNING" && now - lastMetricsPublishMs < METRICS_THROTTLE_MS) return
        if (!metricsPostScheduled.compareAndSet(false, true)) return
        val snapshot = buildMetrics()
        mainHandler.post {
            listener.onMetrics(snapshot)
            lastMetricsPublishMs = SystemClock.elapsedRealtime()
            metricsPostScheduled.set(false)
        }
    }

    private fun buildMetrics(): MeteorMetrics {
        val cfg = config
        val elapsed = if (wallStartMs == 0L) 0 else (SystemClock.elapsedRealtime() - wallStartMs).coerceAtLeast(0)
        val starts = capturesStarted.get()
        val saved = framesSaved.get()
        val intervals = intervalsMs.toList()
        val recent = synchronized(recentStartTimes) {
            if (recentStartTimes.size >= 2) (recentStartTimes.size - 1) * 1_000_000_000.0 /
                (recentStartTimes.last() - recentStartTimes.first()).coerceAtLeast(1) else 0.0
        }
            val drops = captureFailures.get() + bufferLosses.get() + saveFailures.get() + unmatchedImages.get()
        val freeBytes = availableStorageBytes()
        return MeteorMetrics(
            state = state, cameraId = cfg?.cameraId, format = cfg?.format, width = cfg?.size?.width ?: 0, height = cfg?.size?.height ?: 0,
            elapsedMs = elapsed, captureStarted = starts, resultsReceived = resultsReceived.get(), imagesAcquired = imagesAcquired.get(),
            framesSaved = saved, captureFailures = captureFailures.get(), missedRequests = (starts - resultsReceived.get()).coerceAtLeast(0),
            droppedFrames = drops, saveFailures = saveFailures.get(), unmatchedImages = unmatchedImages.get(), backpressurePauses = backpressurePauses.get(),
            currentFps = recent, averageFps = if (elapsed > 0) saved * 1000.0 / elapsed else 0.0,
            averageIntervalMs = intervals.averageOrNull(), minimumIntervalMs = intervals.minOrNull(), maximumIntervalMs = intervals.maxOrNull(),
            averageRequestLatencyMs = requestLatenciesMs.toList().averageOrNull(), averageImageProcessingLatencyMs = processingLatenciesMs.toList().averageOrNull(),
            averageImageDeliveryLatencyMs = deliveryLatenciesMs.toList().averageOrNull(), averageSaveLatencyMs = saveLatenciesMs.toList().averageOrNull(),
            storageWriteMBps = if (elapsed > 0) bytesSaved.get() / (1024.0 * 1024.0) / (elapsed / 1000.0) else 0.0,
            bytesSaved = bytesSaved.get(),
            writerBacklog = storageWriter.outstanding + pendingImageCount + pendingMetadataCount,
            repeatingRequestsSubmitted = repeatingRequestsSubmitted.get(),
            requestedFrames = capturesStarted.get(),
            queuedFrames = frameStates.values.count { it == "queued" || it == "image_received_waiting_writer" }.toLong(),
            failedFrames = frameStates.values.count { it.startsWith("failed") || it.contains("timeout") || it == "capture_failed" || it == "buffer_lost" || it == "save_failed" }.toLong(),
            outstandingFrames = frameStates.values.count { it in setOf("requested", "result_received", "image_received", "queued", "image_received_waiting_writer") }.toLong(),
            drainTimeouts = drainTimeouts.get(),
            peakQueueDepth = peakQueueDepth.get(),
            controlledFrameBufferLimit = if (cfg == null) 0 else frameBufferLimit, imageReaderMaxImages = IMAGE_READER_MAX_IMAGES,
            freeStorageBytes = freeBytes,
            thermalStatus = thermalStatus(),
            liveIso = liveIso,
            liveExposureNs = liveExposureNs,
            lastError = lastError
        )
    }

    private fun buildSummary(c: MeteorRunConfig) = MeteorRunSummary(
        cameraId = c.cameraId, format = c.format, width = c.size.width, height = c.size.height,
        elapsedMs = if (wallStartMs == 0L) 0 else SystemClock.elapsedRealtime() - wallStartMs,
        captureStarted = capturesStarted.get(), resultsReceived = resultsReceived.get(), imagesAcquired = imagesAcquired.get(), framesSaved = framesSaved.get(),
        captureFailures = captureFailures.get(), missedRequests = (capturesStarted.get() - resultsReceived.get()).coerceAtLeast(0),
        droppedFrames = captureFailures.get() + bufferLosses.get() + saveFailures.get() + unmatchedImages.get(),
        saveFailures = saveFailures.get(), unmatchedImages = unmatchedImages.get(), backpressurePauses = backpressurePauses.get(),
        peakQueueDepth = peakQueueDepth.get(),
        averageFps = if (wallStartMs > 0) framesSaved.get() * 1000.0 / (SystemClock.elapsedRealtime() - wallStartMs).coerceAtLeast(1) else 0.0,
        averageIntervalMs = intervalsMs.toList().averageOrNull(), minimumIntervalMs = intervalsMs.toList().minOrNull(), maximumIntervalMs = intervalsMs.toList().maxOrNull(),
        averageRequestLatencyMs = requestLatenciesMs.toList().averageOrNull(), averageImageProcessingLatencyMs = processingLatenciesMs.toList().averageOrNull(),
        averageImageDeliveryLatencyMs = deliveryLatenciesMs.toList().averageOrNull(), averageSaveLatencyMs = saveLatenciesMs.toList().averageOrNull(),
        storageWriteMBps = if (wallStartMs > 0) bytesSaved.get() / (1024.0 * 1024.0) / ((SystemClock.elapsedRealtime() - wallStartMs).coerceAtLeast(1) / 1000.0) else 0.0,
        bytesSaved = bytesSaved.get(), peakThermalStatus = peakThermalStatus
    )

    private fun reportError(message: String) {
        lastError = message
        state = "ERROR"
        mainHandler.post { listener.onError(message); listener.onStatus(message) }
        publishMetrics()
    }

    private fun thermalStatus(): Int = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) powerManager.currentThermalStatus else 0
    private fun describe(e: Throwable) = e.message ?: e.javaClass.simpleName
    private fun availableStorageBytes() = runCatching { StatFs(appContext.getExternalFilesDir(null)?.absolutePath ?: appContext.filesDir.absolutePath).availableBytes }.getOrDefault(0L)
    private fun highWaterMark() = minOf(6, (frameBufferLimit - 1).coerceAtLeast(1))
    private fun lowWaterMark() = (frameBufferLimit / 3).coerceAtLeast(1)

    companion object {
        private const val TAG = "GeminidFrame"
        private const val IMAGE_READER_MAX_IMAGES = 12
        private const val FPS_WINDOW_NS = 5_000_000_000L
        private const val STOP_DRAIN_TIMEOUT_MS = 5_000L
        private const val FINAL_WRITER_GRACE_MS = 5_000L
        private const val MINIMUM_FREE_BYTES = 256L * 1024L * 1024L
        private const val METRICS_THROTTLE_MS = 250L
        private fun addBounded(queue: ConcurrentLinkedDeque<Double>, value: Double) {
            queue.addLast(value)
            while (queue.size > 2048) queue.pollFirst()
        }
        private fun List<Double>.averageOrNull(): Double? = takeIf { it.isNotEmpty() }?.average()
    }
}
