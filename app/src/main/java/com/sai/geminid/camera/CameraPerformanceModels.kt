package com.sai.geminid.camera

import android.net.Uri

data class CameraPerformanceCharacteristics(
    val cameraId: String,
    val facing: String,
    val hardwareLevel: String,
    val manualSensorSupported: Boolean,
    val isoRange: String,
    val exposureRange: String,
    val compensationRange: IntRange?,
    val compensationStepEv: Float?,
    val aeLockAvailable: Boolean,
    val burstSupported: Boolean,
    val autofocusModes: List<Int>,
    val jpegSizes: List<String>,
    val yuvSizes: List<String>
)

data class CameraCaptureMetadata(
    val cameraId: String,
    val fileName: String,
    val photoUri: Uri,
    val captureTimestamp: String,
    val actualIso: Int?,
    val actualExposureNs: Long?,
    val exposureCompensation: Int?,
    val afMode: Int?,
    val afState: Int?,
    val aeState: Int?,
    val sensorTimestampNs: Long?,
    val imageWidth: Int,
    val imageHeight: Int,
    val captureSequence: Int,
    val sessionId: String?,
    val conditionLabel: String,
    val savedAt: String
)

data class CaptureBatchResult(
    val saved: List<CameraCaptureMetadata>,
    val failures: Int,
    val error: String? = null
)
