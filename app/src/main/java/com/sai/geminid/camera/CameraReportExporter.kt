package com.sai.geminid.camera

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject

class CameraReportExporter(private val context: Context) {
    fun export(report: CameraCapabilityReport): String {
        val cameras = JSONArray()
        report.cameras.forEach { camera ->
            cameras.put(JSONObject().apply {
                put("id", camera.id)
                put("name", camera.name)
                put("facing", camera.facing)
                put("hardwareLevel", camera.hardwareLevel)
                put("isMainRearCamera", camera.isMainRearCamera)
                putNullable("manualSensor", camera.manualSensor)
                putNullable("rawSensor", camera.rawSensor)
                putNullable("isoRange", camera.isoRange)
                putNullable("exposureRange", camera.exposureRange)
                putNullable("minimumFocusDistance", camera.minimumFocusDistance)
                put("opticalStabilization", camera.opticalStabilization)
                putNullable("manualWhiteBalance", camera.manualWhiteBalance)
                putNullable("maxFrameDuration", camera.maxFrameDuration)
                put("availableCapabilities", JSONArray(camera.availableCapabilities))
                put("availableRequestKeys", JSONArray(camera.availableRequestKeys))
                put("cameraExtensions", JSONArray(camera.cameraExtensions))
                putNullable("exposureCompensationRange", camera.exposureCompensation)
                putNullable("exposureCompensationStep", camera.exposureCompensationStep)
                put("singleFrameExposureProbes", JSONArray().apply {
                    camera.exposureProbeResults.forEach { probe ->
                        put(JSONObject().apply {
                            put("requestedExposureNs", probe.requestedExposureNs)
                            put("status", probe.status)
                            putNullable("actualSensorExposureNs", probe.actualExposureNs)
                            putNullable("actualSensorSensitivityIso", probe.actualSensitivityIso)
                            putNullable("detail", probe.detail)
                        })
                    }
                })
                put("autoExposureCompensationProbes", JSONArray().apply {
                    camera.compensationProbeResults.forEach { probe ->
                        put(JSONObject().apply {
                            put("requestedCompensationStep", probe.requestedStep)
                            putNullable("appliedCompensationStep", probe.appliedStep)
                            put("status", probe.status)
                            putNullable("actualSensorExposureNs", probe.actualExposureNs)
                            putNullable("actualSensorSensitivityIso", probe.actualSensitivityIso)
                            putNullable("aeState", probe.aeState)
                            putNullable("detail", probe.detail)
                        })
                    }
                })
            })
        }
        val json = JSONObject().apply {
            put("generatedAt", report.generatedAt)
            put("deviceModel", report.deviceModel)
            put("cameras", cameras)
        }.toString(2)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "geminid-camera-report.json")
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create JSON report in Downloads")
        try {
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                ?: error("Could not open JSON report for writing")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            }
        } catch (failure: Throwable) {
            context.contentResolver.delete(uri, null, null)
            throw failure
        }
        return uri.toString()
    }

    private fun JSONObject.putNullable(name: String, value: Any?) {
        put(name, value ?: JSONObject.NULL)
    }
}
