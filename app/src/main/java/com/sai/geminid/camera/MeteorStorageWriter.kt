package com.sai.geminid.camera

import android.content.ContentValues
import android.content.Context
import android.media.Image
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Bounded background writer. Images remain queued (and are never dropped) until a worker accepts them. */
internal class MeteorStorageWriter(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun onSaved(frame: SavedMeteorFrame, byteCount: Long, saveLatencyMs: Double)
        fun onFailure(metadata: MeteorFrameMetadata, message: String)
        fun onCapacityAvailable()
    }

    private val activeAndQueued = AtomicInteger(0)
    private val executor = ThreadPoolExecutor(
        WORKERS, WORKERS, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(MAX_OUTSTANDING - WORKERS),
        { runnable -> Thread(runnable, "GeminidMeteorStorage").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    val outstanding: Int get() = activeAndQueued.get()
    val hasCapacity: Boolean get() = outstanding < MAX_OUTSTANDING

    fun submit(ownedImage: OwnedMeteorImage, metadata: MeteorFrameMetadata, format: MeteorFormat): Boolean {
        val slot = activeAndQueued.incrementAndGet()
        if (slot > MAX_OUTSTANDING) {
            activeAndQueued.decrementAndGet()
            return false
        }
        return try {
            executor.execute {
                val startedNs = System.nanoTime()
                try {
                    val payload = encodeAndClose(ownedImage, format)
                    val savedMetadata = metadata.copy(imageProcessingLatencyMs = payload.processingLatencyMs)
                    val baseName = "Geminid_Meteor_Cam${savedMetadata.cameraId}_${savedMetadata.sensorTimestampNs ?: System.currentTimeMillis()}_${savedMetadata.sequence}"
                    val dataUri = saveMedia("$baseName.${format.extension}", format.mimeType, payload.bytes)
                        ?: error("MediaStore did not create frame data")
                    val json = savedMetadata.toJson().apply {
                        put("fileName", "$baseName.${format.extension}")
                        put("format", format.name)
                        if (format == MeteorFormat.YUV_420_888) put("planes", payload.planeInfo)
                        else put("jpegQualityRequest", metadata.jpegQualityRequested ?: JSONObject.NULL)
                    }.toString(2).toByteArray(Charsets.UTF_8)
                    val jsonUri = try {
                        saveMedia("$baseName.json", "application/json", json)
                            ?: error("MediaStore did not create frame metadata")
                    } catch (e: Exception) {
                        context.contentResolver.delete(dataUri, null, null)
                        throw e
                    }
                    listener.onSaved(SavedMeteorFrame(dataUri.toString(), jsonUri.toString(), savedMetadata),
                        payload.bytes.size.toLong() + json.size, (System.nanoTime() - startedNs) / 1_000_000.0)
                    Log.i(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=saved bytes=${payload.bytes.size + json.size}")
                } catch (e: Exception) {
                    runCatching { ownedImage.closeOnce() }
                    Log.e(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=save_failed", e)
                    listener.onFailure(metadata, "Frame ${metadata.sequence} could not be saved: ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    activeAndQueued.decrementAndGet()
                    Log.i(TAG, "seq=${metadata.sequence} run=${metadata.runId} stage=writer_released outstanding=${activeAndQueued.get()}")
                    listener.onCapacityAvailable()
                }
            }
            true
        } catch (_: Exception) {
            activeAndQueued.decrementAndGet()
            false
        }
    }

    fun shutdown() {
        executor.shutdown()
    }

    private data class EncodedPayload(val bytes: ByteArray, val planeInfo: JSONArray = JSONArray(), val processingLatencyMs: Double)

    private fun encodeAndClose(ownedImage: OwnedMeteorImage, format: MeteorFormat): EncodedPayload {
        val startedNs = System.nanoTime()
        return try {
            val image = ownedImage.image
            val (bytes, planeInfo) = if (format == MeteorFormat.JPEG) {
                val buffer = image.planes[0].buffer.duplicate()
                ByteArray(buffer.remaining()).also(buffer::get) to JSONArray()
            } else {
                val output = java.io.ByteArrayOutputStream()
                val info = JSONArray()
                image.planes.forEachIndexed { index, plane ->
                    val buffer = plane.buffer.duplicate()
                    val planeBytes = ByteArray(buffer.remaining()).also(buffer::get)
                    output.write(planeBytes)
                    info.put(JSONObject().apply {
                        put("plane", index); put("rowStride", plane.rowStride); put("pixelStride", plane.pixelStride)
                        put("byteCount", planeBytes.size); put("byteOffset", output.size() - planeBytes.size)
                    })
                }
                output.toByteArray() to info
            }
            EncodedPayload(bytes, planeInfo, (System.nanoTime() - startedNs) / 1_000_000.0)
        } finally { ownedImage.closeOnce() }
    }

    private fun saveMedia(displayName: String, mimeType: String, bytes: ByteArray): android.net.Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/GeminidMeteor")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return null
        try {
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Could not open $displayName")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) { context.contentResolver.delete(uri, null, null); throw e }
        return uri
    }

    private fun MeteorFrameMetadata.toJson() = JSONObject().apply {
        put("cameraId", cameraId); put("captureTimestamp", captureTimestamp); put("sensorTimestampNs", sensorTimestampNs ?: JSONObject.NULL)
        put("actualExposureTimeNs", actualExposureNs ?: JSONObject.NULL); put("actualSensitivityIso", actualIso ?: JSONObject.NULL)
        put("afMode", afMode ?: JSONObject.NULL); put("afState", afState ?: JSONObject.NULL); put("aeState", aeState ?: JSONObject.NULL)
        put("imageWidth", width); put("imageHeight", height); put("frameSequence", sequence); put("runId", runId); put("cameraFrameNumber", frameNumber)
        put("timeBetweenCapturesNs", intervalFromPreviousNs ?: JSONObject.NULL)
        put("requestLatencyMs", requestLatencyMs ?: JSONObject.NULL)
        put("noiseReductionModeRequested", noiseReductionModeRequested ?: JSONObject.NULL)
        put("imageProcessingLatencyMs", imageProcessingLatencyMs ?: JSONObject.NULL)
        put("imageDeliveryLatencyMs", imageDeliveryLatencyMs ?: JSONObject.NULL)
        put("jpegQualityRequested", jpegQualityRequested ?: JSONObject.NULL)
    }

    companion object {
        private const val TAG = "GeminidFrame"
        const val WORKERS = 2
        const val MAX_OUTSTANDING = 8
    }
}
