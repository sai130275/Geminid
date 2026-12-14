package com.sai.geminid.camera

import android.annotation.SuppressLint
import android.content.ContentValues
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
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Phase 2 test harness only. This controller is intentionally separate from capture/processing engines. */
class CameraPerformanceController(private val context: Context) {
    interface Listener {
        fun onStatus(message: String)
        fun onError(message: String)
        fun onLiveResult(iso: Int?, exposureNs: Long?)
        fun onSaved(metadata: CameraCaptureMetadata)
    }

    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val thread = HandlerThread("GeminidCameraPerformance").apply { start() }
    private val handler = Handler(thread.looper)
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var characteristics: CameraCharacteristics? = null
    private var currentCameraId: String? = null
    private var selectedAfMode: Int = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
    private var compensation: Int = 0
    private var aeLock: Boolean = false
    private var conditionLabel: String = "Unspecified"
    private var burstSerial = 0L
    private data class CapturedJpeg(val bytes: ByteArray, val width: Int, val height: Int)
    private val imageByTimestamp = ConcurrentHashMap<Long, CapturedJpeg>()
    private val metadataByTimestamp = ConcurrentHashMap<Long, Draft>()
    private var captureInProgress = false
    private var batchExpected = 0
    private var batchSettled = 0
    private var nextCaptureResultIndex = 0
    private var batchSessionId: String? = null
    private var batchSequenceStart = 1
    private var activeBatchToken = 0
    private var batchCallback: ((CaptureBatchResult) -> Unit)? = null
    private val batchSaved = mutableListOf<CameraCaptureMetadata>()
    private var batchFailures = 0
    private var batchError: String? = null
    private var lastLiveUpdateMs = 0L
    private var openGeneration = 0
    @Volatile private var listener: Listener? = null

    private data class Draft(
        val cameraId: String,
        val iso: Int?,
        val exposureNs: Long?,
        val compensation: Int?,
        val afMode: Int?,
        val afState: Int?,
        val aeState: Int?,
        val sensorTimestampNs: Long?,
        val captureTimestamp: String,
        val condition: String,
        val savedAt: String,
        val captureSequence: Int,
        val sessionId: String?
    )

    fun getAvailableCameraIds(): List<String> = manager.cameraIdList.toList()

    fun getCharacteristics(cameraId: String): CameraPerformanceCharacteristics {
        val c = manager.getCameraCharacteristics(cameraId)
        val configs = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
        val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_BACK -> "Back"
            CameraCharacteristics.LENS_FACING_FRONT -> "Front"
            CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
            else -> "Unknown"
        }
        val hardware = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
            else -> "Unknown"
        }
        val step = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat()
        val aeRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        return CameraPerformanceCharacteristics(
            cameraId = cameraId,
            facing = facing,
            hardwareLevel = hardware,
            manualSensorSupported = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps,
            isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let { "${it.lower}–${it.upper} ISO" } ?: "Unavailable",
            exposureRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { "${it.lower}–${it.upper} ns" } ?: "Unavailable",
            compensationRange = aeRange?.let { it.lower..it.upper },
            compensationStepEv = step,
            aeLockAvailable = c.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true,
            burstSupported = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE in caps,
            autofocusModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toList().orEmpty(),
            jpegSizes = configs?.getOutputSizes(ImageFormat.JPEG)?.map(Size::toString)?.sortedByDescending(::area).orEmpty(),
            yuvSizes = configs?.getOutputSizes(ImageFormat.YUV_420_888)?.map(Size::toString)?.sortedByDescending(::area).orEmpty()
        )
    }

    @SuppressLint("MissingPermission")
    fun startPreview(cameraId: String, surface: Surface, listener: Listener) {
        this.listener = listener
        handler.post {
            val generation = ++openGeneration
            closeCameraObjects()
            currentCameraId = cameraId
            previewSurface = surface
            try {
                characteristics = manager.getCameraCharacteristics(cameraId)
                val configMap = characteristics?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?: error("Camera $cameraId has no stream configuration map")
                val jpegSize = chooseJpegSize(configMap.getOutputSizes(ImageFormat.JPEG).orEmpty())
                if (jpegSize == null) error("Camera $cameraId has no JPEG output size")
                imageReader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 10).apply {
                    setOnImageAvailableListener({ reader ->
                        var image: Image? = null
                        try {
                            image = reader.acquireNextImage()
                            val buffer = image.planes[0].buffer
                            val bytes = ByteArray(buffer.remaining())
                            buffer.get(bytes)
                            val ts = image.timestamp
                            imageByTimestamp[ts] = CapturedJpeg(bytes, image.width, image.height)
                            trySave(ts)
                        } catch (e: Exception) {
                            this@CameraPerformanceController.listener?.onError("Could not read JPEG: ${e.message}")
                        } finally { image?.close() }
                    }, handler)
                }
                manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(opened: CameraDevice) {
                        if (generation != openGeneration) { opened.close(); return }
                        camera = opened
                        try {
                            val readerSurface = imageReader?.surface ?: run { fail("JPEG output was closed"); opened.close(); return }
                            opened.createCaptureSession(listOf(surface, readerSurface), object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(configured: CameraCaptureSession) {
                                    if (generation != openGeneration) { configured.close(); return }
                                    session = configured
                                    updateRepeatingRequest("Camera $cameraId preview ready · JPEG ${jpegSize.width}×${jpegSize.height}", generation)
                                }
                                override fun onConfigureFailed(failed: CameraCaptureSession) {
                                    failed.close()
                                    if (generation != openGeneration) return
                                    fail("Camera $cameraId preview session configuration failed")
                                }
                            }, handler)
                        } catch (e: Exception) {
                            opened.close()
                            camera = null
                            fail("Could not configure camera $cameraId: ${e.message ?: e.javaClass.simpleName}")
                        }
                    }
                    override fun onDisconnected(disconnected: CameraDevice) {
                        disconnected.close()
                        if (generation != openGeneration) return
                        camera = null; failBatch("Camera $cameraId disconnected during capture"); fail("Camera $cameraId disconnected")
                    }
                    override fun onError(failed: CameraDevice, error: Int) {
                        failed.close()
                        if (generation != openGeneration) return
                        camera = null; failBatch("Camera $cameraId open failed (error $error)"); fail("Camera $cameraId open failed (error $error)")
                    }
                }, handler)
            } catch (e: Exception) {
                fail("Could not start camera $cameraId: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun setAfMode(mode: Int) { handler.post { selectedAfMode = mode; updateRepeatingRequest() } }
    fun setExposureCompensation(step: Int) { handler.post { compensation = step; updateRepeatingRequest() } }
    fun setAeLock(locked: Boolean) { handler.post { aeLock = locked; updateRepeatingRequest() } }
    fun setConditionLabel(label: String) { conditionLabel = label }

    fun stopPreview() { handler.post { openGeneration++; closeCameraObjects() } }

    fun capture(
        burstCount: Int = 1,
        sessionId: String? = null,
        sequenceStart: Int = 1,
        onComplete: ((CaptureBatchResult) -> Unit)? = null
    ) {
        handler.post {
            if (captureInProgress) {
                listener?.onError("A capture request is already in progress")
                onComplete?.invoke(CaptureBatchResult(emptyList(), 1, "Capture already in progress"))
                return@post
            }
            val c = characteristics
            val activeCamera = camera
            val activeSession = session
            val reader = imageReader
            if (c == null || activeCamera == null || activeSession == null || reader == null) {
                listener?.onError("Camera preview is not ready")
                onComplete?.invoke(CaptureBatchResult(emptyList(), 1, "Camera preview is not ready"))
                return@post
            }
            val burstSupported = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.contains(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE
            ) == true
            val count = if (burstCount > 1 && burstSupported) burstCount.coerceIn(2, 10) else 1
            if (burstCount > 1 && !burstSupported) listener?.onStatus("Burst is not advertised for this camera; capturing one photograph instead")
            ++burstSerial
            captureInProgress = true
            batchExpected = count
            batchSettled = 0
            nextCaptureResultIndex = 0
            batchSessionId = sessionId
            batchSequenceStart = sequenceStart
            batchCallback = onComplete
            batchSaved.clear()
            batchFailures = 0
            batchError = null
            val token = ++activeBatchToken
            val requests = try {
                (0 until count).map {
                    activeCamera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(reader.surface)
                        applyCurrentControls(this, c)
                        set(CaptureRequest.JPEG_QUALITY, 95.toByte())
                    }.build()
                }
            } catch (e: Exception) {
                failBatch("Could not build capture request: ${e.message}"); return@post
            }
            listener?.onStatus(if (count > 1) "Capturing $count supported burst frames…" else "Capturing one JPEG…")
            val callback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    val ts = result.get(CaptureResult.SENSOR_TIMESTAMP)
                    if (!captureInProgress || token != activeBatchToken) return
                    val index = nextCaptureResultIndex++
                    val draft = Draft(
                        currentCameraId ?: "?",
                        result.get(CaptureResult.SENSOR_SENSITIVITY),
                        result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                        result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION),
                        result.get(CaptureResult.CONTROL_AF_MODE),
                        result.get(CaptureResult.CONTROL_AF_STATE),
                        result.get(CaptureResult.CONTROL_AE_STATE),
                        ts,
                        Instant.now().toString(),
                        conditionLabel,
                        Instant.now().toString(),
                        batchSequenceStart + index,
                        batchSessionId
                    )
                    if (ts != null) {
                        metadataByTimestamp[ts] = draft
                        trySave(ts)
                    } else settleBatch(false, null, "Capture result omitted SENSOR_TIMESTAMP; could not pair photo metadata")
                    listener?.onLiveResult(draft.iso, draft.exposureNs)
                }

                override fun onCaptureFailed(s: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    if (token == activeBatchToken) settleBatch(false, null, "Capture failed (reason ${failure.reason})")
                }
            }
            try {
                if (count > 1) activeSession.captureBurst(requests, callback, handler)
                else activeSession.capture(requests.single(), callback, handler)
            } catch (e: Exception) { failBatch("Capture request failed: ${e.message}") }
            handler.postDelayed({
                if (captureInProgress && token == activeBatchToken) {
                    while (batchSettled < batchExpected) settleBatch(false, null, "Timed out waiting for Camera2 JPEG/result")
                }
            }, 45_000L)
        }
    }

    fun close() {
        handler.post { openGeneration++; closeCameraObjects(); thread.quitSafely() }
    }

    private fun updateRepeatingRequest(readyMessage: String? = null, expectedGeneration: Int = openGeneration) {
        val activeCamera = camera ?: return
        val activeSession = session ?: return
        val surface = previewSurface ?: return
        val c = characteristics ?: return
        try {
            val request = activeCamera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                applyCurrentControls(this, c)
            }.build()
            var announcedReady = readyMessage == null
            activeSession.setRepeatingRequest(request, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    if (expectedGeneration != openGeneration) return
                    if (!announcedReady) {
                        announcedReady = true
                        listener?.onStatus(readyMessage!!)
                    }
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastLiveUpdateMs >= 500) {
                        lastLiveUpdateMs = now
                        listener?.onLiveResult(result.get(CaptureResult.SENSOR_SENSITIVITY), result.get(CaptureResult.SENSOR_EXPOSURE_TIME))
                    }
                }
            }, handler)
        } catch (e: Exception) { fail("Could not apply camera controls: ${e.message}") }
    }

    private fun applyCurrentControls(builder: CaptureRequest.Builder, c: CameraCharacteristics) {
        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
        val afModes = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet().orEmpty()
        if (selectedAfMode in afModes) builder.set(CaptureRequest.CONTROL_AF_MODE, selectedAfMode)
        val aeRange = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        if (aeRange != null) builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, compensation.coerceIn(aeRange.lower, aeRange.upper))
        if (c.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) == true) builder.set(CaptureRequest.CONTROL_AE_LOCK, aeLock)
    }

    private fun trySave(timestamp: Long) {
        val image = imageByTimestamp[timestamp] ?: return
        val draft = metadataByTimestamp[timestamp] ?: return
        if (!imageByTimestamp.remove(timestamp, image) || !metadataByTimestamp.remove(timestamp, draft)) return
        var photoUri: Uri? = null
        try {
            val base = "Geminid_Cam${draft.cameraId}_${draft.sensorTimestampNs ?: System.currentTimeMillis()}_${draft.captureSequence}"
            photoUri = saveMedia(base + ".jpg", "image/jpeg", image.bytes) ?: error("MediaStore did not create JPEG")
            val metadataJson = JSONObject().apply {
                put("cameraId", draft.cameraId)
                put("fileName", base + ".jpg")
                put("captureTimestamp", draft.captureTimestamp)
                put("sensorSensitivityIso", draft.iso ?: JSONObject.NULL)
                put("sensorExposureTimeNs", draft.exposureNs ?: JSONObject.NULL)
                put("sensorExposureTimeMs", draft.exposureNs?.div(1_000_000.0) ?: JSONObject.NULL)
                put("aeExposureCompensationStep", draft.compensation ?: JSONObject.NULL)
                put("afMode", draft.afMode ?: JSONObject.NULL)
                put("afState", draft.afState ?: JSONObject.NULL)
                put("aeState", draft.aeState ?: JSONObject.NULL)
                put("sensorTimestampNs", draft.sensorTimestampNs ?: JSONObject.NULL)
                put("imageWidth", image.width)
                put("imageHeight", image.height)
                put("captureSequence", draft.captureSequence)
                put("sessionId", draft.sessionId ?: JSONObject.NULL)
                put("conditionLabel", draft.condition)
                put("savedAt", draft.savedAt)
            }.toString(2).toByteArray(Charsets.UTF_8)
            saveMedia(base + ".json", "application/json", metadataJson) ?: error("MediaStore did not create metadata JSON")
            val meta = CameraCaptureMetadata(
                cameraId = draft.cameraId,
                fileName = base + ".jpg",
                photoUri = photoUri,
                captureTimestamp = draft.captureTimestamp,
                actualIso = draft.iso,
                actualExposureNs = draft.exposureNs,
                exposureCompensation = draft.compensation,
                afMode = draft.afMode,
                afState = draft.afState,
                aeState = draft.aeState,
                sensorTimestampNs = draft.sensorTimestampNs,
                imageWidth = image.width,
                imageHeight = image.height,
                captureSequence = draft.captureSequence,
                sessionId = draft.sessionId,
                conditionLabel = draft.condition,
                savedAt = draft.savedAt
            )
            listener?.onSaved(meta)
            listener?.onStatus("Saved ${base}.jpg and matching JSON metadata in Documents/GeminidTests")
            settleBatch(true, meta, null)
        } catch (e: Exception) {
            photoUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            val message = "Could not save photograph/metadata: ${e.message}"
            listener?.onError(message)
            settleBatch(false, null, message)
        }
    }

    private fun settleBatch(success: Boolean, metadata: CameraCaptureMetadata?, error: String?) {
        if (!captureInProgress || batchSettled >= batchExpected) return
        batchSettled++
        if (success && metadata != null) batchSaved += metadata
        else {
            batchFailures++
            if (batchError == null) batchError = error
        }
        if (batchSettled >= batchExpected) {
            captureInProgress = false
            val callback = batchCallback
            batchCallback = null
            callback?.invoke(CaptureBatchResult(batchSaved.toList(), batchFailures, batchError))
        }
    }

    private fun failBatch(message: String) {
        if (!captureInProgress) return
        listener?.onError(message)
        while (batchSettled < batchExpected) settleBatch(false, null, message)
    }

    private fun saveMedia(displayName: String, mimeType: String, bytes: ByteArray): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            // Android 17 scoped storage only permits generic JSON files in Documents/Downloads.
            // Put the JPEG and its JSON sidecar together in Documents for a true basename pair.
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/GeminidTests")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = context.contentResolver.insert(collection, values) ?: return null
        try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Could not open $displayName")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                context.contentResolver.update(uri, ready, null, null)
            }
        } catch (e: Exception) { context.contentResolver.delete(uri, null, null); throw e }
        return uri
    }

    private fun chooseJpegSize(sizes: Array<out Size>): Size? = sizes.filter { it.width <= 1920 && it.height <= 1080 }.maxByOrNull { it.width.toLong() * it.height }
        ?: sizes.maxByOrNull { it.width.toLong() * it.height }

    private fun closeCameraObjects() {
        failBatch("Camera session closed before capture completed")
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }; session = null
        runCatching { camera?.close() }; camera = null
        runCatching { imageReader?.close() }; imageReader = null
        imageByTimestamp.clear(); metadataByTimestamp.clear()
    }

    private fun fail(message: String) { listener?.onError(message); listener?.onStatus("Camera test unavailable") }

    companion object {
        fun area(value: String): Long = Regex("(\\d+)x(\\d+)").matchEntire(value)?.destructured?.let { (w, h) -> w.toLong() * h.toLong() } ?: 0
    }
}
