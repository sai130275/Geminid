package com.sai.geminid.camera

import android.graphics.ImageFormat
import android.util.Size

enum class MeteorFormat(val imageFormat: Int, val extension: String, val mimeType: String) {
    JPEG(ImageFormat.JPEG, "jpg", "image/jpeg"),
    YUV_420_888(ImageFormat.YUV_420_888, "yuv", "application/octet-stream")
}

data class MeteorOutputSize(
    val size: Size,
    val minimumFrameDurationNs: Long,
    val stallDurationNs: Long
)

data class MeteorCameraProfile(
    val cameraId: String,
    val facing: String,
    val hardwareLevel: String,
    val manualSensorSupported: Boolean,
    val rawSensorSupported: Boolean,
    val jpegSizes: List<MeteorOutputSize>,
    val yuvSizes: List<MeteorOutputSize>,
    val noiseReductionModes: List<Int>,
    val constrainedHighSpeedVideoSupported: Boolean,
    val maximumFrameDurationNs: Long?
)

data class MeteorRunConfig(
    val cameraId: String,
    val size: Size,
    val format: MeteorFormat,
    val jpegQuality: Int,
    val noiseReductionMode: Int?
)

data class MeteorFrameMetadata(
    val cameraId: String,
    val captureTimestamp: String,
    val sensorTimestampNs: Long?,
    val actualExposureNs: Long?,
    val actualIso: Int?,
    val afMode: Int?,
    val afState: Int?,
    val aeState: Int?,
    val width: Int,
    val height: Int,
    val sequence: Long,
    val runId: Long,
    val frameNumber: Long,
    val intervalFromPreviousNs: Long?,
    val requestLatencyMs: Double?,
    val resultCallbackElapsedRealtimeNs: Long?,
    val imageProcessingLatencyMs: Double?,
    val imageDeliveryLatencyMs: Double?,
    val jpegQualityRequested: Int?,
    val noiseReductionModeRequested: Int?,
    val requestStartElapsedRealtimeNs: Long?
)

data class MeteorMetrics(
    val state: String = "IDLE",
    val cameraId: String? = null,
    val format: MeteorFormat? = null,
    val width: Int = 0,
    val height: Int = 0,
    val elapsedMs: Long = 0,
    val captureStarted: Long = 0,
    val resultsReceived: Long = 0,
    val imagesAcquired: Long = 0,
    val framesSaved: Long = 0,
    val captureFailures: Long = 0,
    val missedRequests: Long = 0,
    val droppedFrames: Long = 0,
    val saveFailures: Long = 0,
    val unmatchedImages: Long = 0,
    val backpressurePauses: Long = 0,
    val currentFps: Double = 0.0,
    val averageFps: Double = 0.0,
    val averageIntervalMs: Double? = null,
    val minimumIntervalMs: Double? = null,
    val maximumIntervalMs: Double? = null,
    val averageRequestLatencyMs: Double? = null,
    val averageImageProcessingLatencyMs: Double? = null,
    val averageImageDeliveryLatencyMs: Double? = null,
    val averageSaveLatencyMs: Double? = null,
    val storageWriteMBps: Double = 0.0,
    val bytesSaved: Long = 0,
    val writerBacklog: Int = 0,
    val repeatingRequestsSubmitted: Long = 0,
    val requestedFrames: Long = 0,
    val queuedFrames: Long = 0,
    val failedFrames: Long = 0,
    val outstandingFrames: Long = 0,
    val drainTimeouts: Long = 0,
    val peakQueueDepth: Int = 0,
    val controlledFrameBufferLimit: Int = 0,
    val imageReaderMaxImages: Int = 0,
    val freeStorageBytes: Long = 0,
    val thermalStatus: Int = 0,
    val liveIso: Int? = null,
    val liveExposureNs: Long? = null,
    val lastError: String? = null
)

data class MeteorRunSummary(
    val cameraId: String,
    val format: MeteorFormat,
    val width: Int,
    val height: Int,
    val elapsedMs: Long,
    val captureStarted: Long,
    val resultsReceived: Long,
    val imagesAcquired: Long,
    val framesSaved: Long,
    val captureFailures: Long,
    val missedRequests: Long,
    val droppedFrames: Long,
    val saveFailures: Long,
    val unmatchedImages: Long,
    val backpressurePauses: Long,
    val peakQueueDepth: Int,
    val averageFps: Double,
    val averageIntervalMs: Double?,
    val minimumIntervalMs: Double?,
    val maximumIntervalMs: Double?,
    val averageRequestLatencyMs: Double?,
    val averageImageProcessingLatencyMs: Double?,
    val averageImageDeliveryLatencyMs: Double?,
    val averageSaveLatencyMs: Double?,
    val storageWriteMBps: Double,
    val bytesSaved: Long,
    val peakThermalStatus: Int
)

data class SavedMeteorFrame(val dataUri: String, val metadataUri: String, val metadata: MeteorFrameMetadata)

/** A Camera2 Image has one owner; closing is idempotent across error, timeout, and worker paths. */
internal class OwnedMeteorImage(val image: android.media.Image) {
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    fun closeOnce(): Boolean = if (closed.compareAndSet(false, true)) {
        image.close()
        true
    } else false
    val isClosed: Boolean get() = closed.get()
}

