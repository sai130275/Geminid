package com.sai.geminid.camera

data class CameraCapabilityReport(
    val generatedAt: String,
    val deviceModel: String,
    val cameras: List<CameraCapability>
)

data class CameraCapability(
    val id: String,
    val name: String,
    val facing: String,
    val hardwareLevel: String,
    val isMainRearCamera: Boolean,
    val manualSensor: Boolean?,
    val rawSensor: Boolean?,
    val isoRange: String?,
    val exposureRange: String?,
    val minimumFocusDistance: String?,
    val opticalStabilization: String,
    val manualWhiteBalance: Boolean?,
    val maxFrameDuration: String?,
    val availableCapabilities: List<String>,
    val availableRequestKeys: List<String>,
    val cameraExtensions: List<String>,
    val exposureProbeResults: List<ExposureProbeResult> = emptyList(),
    val exposureCompensation: String? = null,
    val exposureCompensationStep: String? = null,
    val compensationProbeResults: List<ExposureCompensationProbeResult> = emptyList()
)

data class ExposureProbeResult(
    val requestedExposureNs: Long,
    val status: String,
    val actualExposureNs: Long? = null,
    val actualSensitivityIso: Int? = null,
    val detail: String? = null
)

data class ExposureCompensationProbeResult(
    val requestedStep: Int,
    val appliedStep: Int?,
    val status: String,
    val actualExposureNs: Long? = null,
    val actualSensitivityIso: Int? = null,
    val aeState: String? = null,
    val detail: String? = null
)
