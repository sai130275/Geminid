package com.sai.geminid.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import java.time.Instant
import java.util.Locale

class CameraCapabilityScanner(context: Context) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    fun scan(): CameraCapabilityReport {
        val ids = manager.cameraIdList.toList()
        val raw = ids.map { id -> id to manager.getCameraCharacteristics(id) }
        val rear = raw.filter { it.second.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
        val primaryRearId = rear.minByOrNull { (_, characteristics) ->
            val focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull()
            val sensorWidth = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width
            if (focal == null || sensorWidth == null || sensorWidth == 0f) Float.MAX_VALUE
            else kotlin.math.abs(focal / sensorWidth * 36f - 26f)
        }?.first
        val cameras = raw.map { (id, c) ->
            val capabilities = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
            val capabilityNames = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.map { capabilityName(it) }.orEmpty()
            val requestKeys = c.availableCaptureRequestKeys.map { it.name }.sorted()
            val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> "Back"
                CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
                else -> "Unknown"
            }
            val level = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "Limited"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "Full"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "Legacy"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "Level 3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "External"
                else -> "Unavailable"
            }
            val modes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: intArrayOf()
            val ois = when {
                modes.isEmpty() -> "Unsupported / unavailable"
                CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON in modes -> "Supported (on; modes ${modes.joinToString()})"
                else -> "Unsupported (modes ${modes.joinToString()})"
            }
            val wbModes = c.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)
            // AWB_OFF plus MANUAL_POST_PROCESSING indicates manual color-correction control;
            // Kelvin presets are not standardized by Camera2.
            val manualWb = if (wbModes == null || c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) == null) null
                else CameraMetadata.CONTROL_AWB_MODE_OFF in wbModes &&
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in capabilities
            CameraCapability(
                id = id,
                name = "$facing camera",
                facing = facing,
                hardwareLevel = level,
                isMainRearCamera = id == primaryRearId,
                manualSensor = if (c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) == null) null else CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in capabilities,
                rawSensor = if (c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) == null) null else CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in capabilities,
                isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let { "${it.lower}–${it.upper} ISO" },
                exposureRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)?.let { "${formatNs(it.lower)} – ${formatNs(it.upper)}" },
                minimumFocusDistance = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)?.let { "${String.format(Locale.US, "%.2f", it)} diopters" },
                opticalStabilization = ois,
                manualWhiteBalance = manualWb,
                maxFrameDuration = c.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION)?.let(::formatNs),
                availableCapabilities = capabilityNames,
                availableRequestKeys = requestKeys,
                cameraExtensions = readExtensions(id),
                exposureCompensation = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.let { range ->
                    val step = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
                    if (step == null) "${range.lower} to +${range.upper} steps"
                    else "${String.format(Locale.US, "%.2f", range.lower * step.toFloat())} to ${String.format(Locale.US, "%+.2f", range.upper * step.toFloat())} EV"
                },
                exposureCompensationStep = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.let { "${String.format(Locale.US, "%.3f", it.toFloat())} EV per step" }
            )
        }
        return CameraCapabilityReport(Instant.now().toString(), "${Build.MANUFACTURER} ${Build.MODEL}", cameras)
    }

    private fun readExtensions(cameraId: String): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return listOf("Camera extensions require Android 12 or newer")
        return runCatching {
            val extensionInfo = manager.getCameraExtensionCharacteristics(cameraId)
            extensionInfo.supportedExtensions.map { extension ->
                val keys = runCatching { extensionInfo.getAvailableCaptureRequestKeys(extension).map { it.name }.sorted() }.getOrDefault(emptyList())
                val name = when (extension) {
                    android.hardware.camera2.CameraExtensionCharacteristics.EXTENSION_BOKEH -> "BOKEH"
                    android.hardware.camera2.CameraExtensionCharacteristics.EXTENSION_HDR -> "HDR"
                    android.hardware.camera2.CameraExtensionCharacteristics.EXTENSION_NIGHT -> "NIGHT"
                    android.hardware.camera2.CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH -> "FACE_RETOUCH"
                    android.hardware.camera2.CameraExtensionCharacteristics.EXTENSION_AUTOMATIC -> "AUTOMATIC"
                    else -> "UNKNOWN"
                }
                "$name (request keys: ${keys.ifEmpty { listOf("none reported") }.joinToString()})"
            }.ifEmpty { listOf("No camera extensions reported") }
        }.getOrElse { listOf("Extension metadata unavailable: ${it.javaClass.simpleName}") }
    }

    private fun capabilityName(value: Int): String = when (value) {
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> "BACKWARD_COMPATIBLE"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> "MANUAL_SENSOR"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> "MANUAL_POST_PROCESSING"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING -> "PRIVATE_REPROCESSING"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS -> "READ_SENSOR_SETTINGS"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE -> "BURST_CAPTURE"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING -> "YUV_REPROCESSING"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH_OUTPUT"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO -> "CONSTRAINED_HIGH_SPEED_VIDEO"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MOTION_TRACKING -> "MOTION_TRACKING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MONOCHROME -> "MONOCHROME"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SECURE_IMAGE_DATA -> "SECURE_IMAGE_DATA"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_SYSTEM_CAMERA -> "SYSTEM_CAMERA"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_OFFLINE_PROCESSING -> "OFFLINE_PROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR -> "ULTRA_HIGH_RESOLUTION_SENSOR"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_REMOSAIC_REPROCESSING -> "REMOSAIC_REPROCESSING"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT -> "DYNAMIC_RANGE_TEN_BIT"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_STREAM_USE_CASE -> "STREAM_USE_CASE"
        CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES -> "COLOR_SPACE_PROFILES"
        else -> "CAPABILITY_$value"
    }

    private fun formatNs(ns: Long): String = when {
        ns >= 1_000_000_000L -> String.format(Locale.US, "%.3f s", ns / 1_000_000_000.0)
        ns >= 1_000_000L -> String.format(Locale.US, "%.3f ms", ns / 1_000_000.0)
        else -> "$ns ns"
    }
}
