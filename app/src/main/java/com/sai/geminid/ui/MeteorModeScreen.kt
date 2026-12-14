package com.sai.geminid.ui

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sai.geminid.camera.MeteorCameraProfile
import com.sai.geminid.camera.MeteorCaptureController
import com.sai.geminid.camera.MeteorFormat
import com.sai.geminid.camera.MeteorMetrics
import com.sai.geminid.camera.MeteorOutputSize
import com.sai.geminid.camera.MeteorRunConfig
import com.sai.geminid.camera.MeteorRunSummary
import com.sai.geminid.camera.SavedMeteorFrame
import kotlinx.coroutines.delay
import java.util.Locale

@androidx.compose.runtime.Composable
fun MeteorModeScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var metrics by remember { mutableStateOf(MeteorMetrics()) }
    var cameraId by remember { mutableStateOf("0") }
    var format by remember { mutableStateOf(MeteorFormat.JPEG) }
    var selectedSizeLabel by remember { mutableStateOf("") }
    var jpegQuality by remember { mutableStateOf(100) }
    var noiseReductionMode by remember { mutableStateOf<Int?>(null) }
    var surface by remember { mutableStateOf<Surface?>(null) }
    var cameraMenu by remember { mutableStateOf(false) }
    var sizeMenu by remember { mutableStateOf(false) }
    var noiseMenu by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Select a camera and resolution") }
    var lastFrame by remember { mutableStateOf<SavedMeteorFrame?>(null) }
    var lastSummary by remember { mutableStateOf<MeteorRunSummary?>(null) }
    val controller = remember(context) {
        MeteorCaptureController(context, object : MeteorCaptureController.Listener {
            override fun onMetrics(value: MeteorMetrics) { metrics = value }
            override fun onStatus(message: String) { status = message }
            override fun onError(message: String) { error = message }
            override fun onFrameSaved(frame: SavedMeteorFrame) { lastFrame = frame }
            override fun onFinished(summary: MeteorRunSummary) { lastSummary = summary }
        })
    }
    val cameraIds = remember(controller) { runCatching { controller.availableCameraIds() }.getOrDefault(emptyList()) }
    val profile: MeteorCameraProfile? = remember(controller, cameraId) { runCatching { controller.profile(cameraId) }.getOrNull() }
    val outputSizes = when (format) {
        MeteorFormat.JPEG -> profile?.jpegSizes.orEmpty()
        MeteorFormat.YUV_420_888 -> profile?.yuvSizes.orEmpty()
    }
    LaunchedEffect(cameraIds) { if (cameraId !in cameraIds && cameraIds.isNotEmpty()) cameraId = cameraIds.first() }
    LaunchedEffect(cameraId, format, profile) {
        selectedSizeLabel = outputSizes.firstOrNull()?.size?.let { "${it.width}×${it.height}" }.orEmpty()
    }
    val selectedOutput = outputSizes.firstOrNull { "${it.size.width}×${it.size.height}" == selectedSizeLabel } ?: outputSizes.firstOrNull()
    val configuration = selectedOutput?.let { MeteorRunConfig(cameraId, it.size, format, jpegQuality, noiseReductionMode) }
    LaunchedEffect(configuration, surface) {
        val target = surface
        if (configuration != null && target != null && metrics.state !in setOf("RUNNING", "DRAINING")) {
            error = null
            controller.openPreview(configuration, target)
        }
    }
    LaunchedEffect(Unit) {
        while (true) { metrics = controller.currentMetrics(); delay(1_000) }
    }
    DisposableEffect(controller) { onDispose { controller.close() } }
    val active = metrics.state in setOf("RUNNING", "DRAINING")
    val selectedMinFrameMs = selectedOutput?.minimumFrameDurationNs?.takeIf { it > 0 }?.div(1_000_000.0)
    val jpegMax = profile?.jpegSizes?.firstOrNull()?.size
    val yuvMax = profile?.yuvSizes?.firstOrNull()?.size

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Meteor Mode · continuous capture", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 6.dp))
        Text("Camera2 automatic exposure; original frames are written in the background. This is interval-free frame capture, not a long exposure.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Camera")
            TextButton(enabled = !active, onClick = { cameraMenu = true }) { Text("ID $cameraId") }
            DropdownMenu(expanded = cameraMenu, onDismissRequest = { cameraMenu = false }) {
                cameraIds.forEach { id -> DropdownMenuItem(text = { Text("Camera ID $id") }, onClick = { cameraId = id; cameraMenu = false }) }
            }
            Text(profile?.let { "${it.facing} · ${it.hardwareLevel}" } ?: "Unavailable")
        }
        AndroidView(factory = { viewContext ->
            SurfaceView(viewContext).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) { surface = holder.surface }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) { surface = null }
                })
            }
        }, modifier = Modifier.fillMaxWidth().height(155.dp))
        Text(status, style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Output settings", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Format")
                    FilterChip(selected = format == MeteorFormat.JPEG, enabled = !active, onClick = { format = MeteorFormat.JPEG }, label = { Text("JPEG") })
                    FilterChip(selected = format == MeteorFormat.YUV_420_888, enabled = !active, onClick = { format = MeteorFormat.YUV_420_888 }, label = { Text("YUV 4:2:0") })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Resolution")
                    TextButton(enabled = !active && outputSizes.isNotEmpty(), onClick = { sizeMenu = true }) { Text(selectedSizeLabel.ifBlank { "Unavailable" }) }
                    DropdownMenu(expanded = sizeMenu, onDismissRequest = { sizeMenu = false }) {
                        outputSizes.forEach { output ->
                            val label = "${output.size.width}×${output.size.height}"
                            DropdownMenuItem(text = { Text("$label · min frame ${duration(output.minimumFrameDurationNs)} · stall ${duration(output.stallDurationNs)}") }, onClick = { selectedSizeLabel = label; sizeMenu = false })
                        }
                    }
                }
                if (format == MeteorFormat.JPEG) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("JPEG quality")
                        FilterChip(selected = jpegQuality == 100, enabled = !active, onClick = { jpegQuality = 100 }, label = { Text("100 · highest") })
                        FilterChip(selected = jpegQuality == 95, enabled = !active, onClick = { jpegQuality = 95 }, label = { Text("95 · smaller") })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Noise reduction")
                    TextButton(enabled = !active, onClick = { noiseMenu = true }) { Text(noiseLabel(noiseReductionMode)) }
                    DropdownMenu(expanded = noiseMenu, onDismissRequest = { noiseMenu = false }) {
                        DropdownMenuItem(text = { Text("Device default") }, onClick = { noiseReductionMode = null; noiseMenu = false })
                        profile?.noiseReductionModes.orEmpty().forEach { mode ->
                            DropdownMenuItem(text = { Text(noiseLabel(mode)) }, onClick = { noiseReductionMode = mode; noiseMenu = false })
                        }
                    }
                }
                Text("Sizes advertised · JPEG ${jpegMax?.let { "${it.width}×${it.height}" } ?: "none"} · YUV ${yuvMax?.let { "${it.width}×${it.height}" } ?: "none"}", style = MaterialTheme.typography.bodySmall)
                Text("Selected output min frame duration: ${selectedMinFrameMs?.let { "%.2f ms".format(Locale.US, it) } ?: "unreported"} · JPEG stall is shown per selectable size", style = MaterialTheme.typography.bodySmall)
                Text("Noise reduction modes: ${profile?.noiseReductionModes.orEmpty().joinToString { noiseLabel(it) }.ifBlank { "unreported" }}", style = MaterialTheme.typography.bodySmall)
                Text("MANUAL_SENSOR ${supported(profile?.manualSensorSupported)} · RAW_SENSOR ${supported(profile?.rawSensorSupported)} · max frame duration ${profile?.maximumFrameDurationNs?.let(::duration) ?: "unreported"}", style = MaterialTheme.typography.bodySmall)
                Text("Constrained high-speed video capability: ${supported(profile?.constrainedHighSpeedVideoSupported)} (does not guarantee high-speed still JPEG capture)", style = MaterialTheme.typography.bodySmall)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = metrics.state in setOf("READY", "STOPPED", "STOPPED_WITH_ERRORS", "ERROR") && configuration != null,
                onClick = { error = null; lastSummary = null; controller.startCapture() }) { Text("Start capture") }
            Button(enabled = metrics.state == "RUNNING", onClick = { controller.stopCapture() }) { Text("Stop and flush") }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Live performance · ${metrics.state}", style = MaterialTheme.typography.titleMedium)
                Text("${metrics.width}×${metrics.height} ${metrics.format ?: format} · ${fmt(metrics.currentFps)} fps now · ${fmt(metrics.averageFps)} fps saved average")
                Text("Saved ${metrics.framesSaved} · started ${metrics.captureStarted} · results ${metrics.resultsReceived} · images ${metrics.imagesAcquired}")
                Text("Lifecycle counts · repeating requests ${metrics.repeatingRequestsSubmitted} · started ${metrics.requestedFrames} · queued ${metrics.queuedFrames} · saved ${metrics.framesSaved} · failed ${metrics.failedFrames} · outstanding ${metrics.outstandingFrames} · drain timeouts ${metrics.drainTimeouts}")
                Text("Dropped ${metrics.droppedFrames} · missed requests ${metrics.missedRequests} · capture failures ${metrics.captureFailures} · save failures ${metrics.saveFailures} · unmatched ${metrics.unmatchedImages}")
                Text("Frame interval avg/min/max: ${fmt(metrics.averageIntervalMs)} / ${fmt(metrics.minimumIntervalMs)} / ${fmt(metrics.maximumIntervalMs)} ms")
                Text("Request result latency avg ${fmt(metrics.averageRequestLatencyMs)} ms · image processing avg ${fmt(metrics.averageImageProcessingLatencyMs)} ms · image delivery avg ${fmt(metrics.averageImageDeliveryLatencyMs)} ms · save avg ${fmt(metrics.averageSaveLatencyMs)} ms")
                Text("Saved ${(metrics.bytesSaved / (1024.0 * 1024)).let { "%.2f".format(Locale.US, it) }} MiB · write throughput ${fmt(metrics.storageWriteMBps)} MiB/s · writer backlog ${metrics.writerBacklog} · peak queue ${metrics.peakQueueDepth} · backpressure pauses ${metrics.backpressurePauses}")
                Text("Bounded frames ${metrics.controlledFrameBufferLimit} · ImageReader acquired-image limit ${metrics.imageReaderMaxImages}; YUV is capped at 3, JPEG at 4 for >16 MP and 8 otherwise.", style = MaterialTheme.typography.bodySmall)
                Text("Remaining storage ${formatBytes(metrics.freeStorageBytes)} · thermal ${thermalLabel(metrics.thermalStatus)}")
                Text("Exposure remains automatic when MANUAL_SENSOR is unsupported. No RAW or synthesized long exposure is used.", style = MaterialTheme.typography.bodySmall)
                lastFrame?.let { Text("Latest original saved · frame ${it.metadata.sequence} · ${it.dataUri.substringAfterLast('/')}", style = MaterialTheme.typography.bodySmall) }
                metrics.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        lastSummary?.let { summary ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Last run report", style = MaterialTheme.typography.titleMedium)
                    Text("${summary.cameraId} · ${summary.format} · ${summary.width}×${summary.height} · ${summary.elapsedMs / 1000.0}s")
                    Text("${summary.framesSaved} saved of ${summary.captureStarted} started (${fmt(summary.averageFps)} fps) · ${summary.droppedFrames} dropped · ${summary.bytesSaved / 1024} KiB")
                    Text("Intervals avg/min/max ${fmt(summary.averageIntervalMs)} / ${fmt(summary.minimumIntervalMs)} / ${fmt(summary.maximumIntervalMs)} ms · request ${fmt(summary.averageRequestLatencyMs)} ms · image processing ${fmt(summary.averageImageProcessingLatencyMs)} ms · image delivery ${fmt(summary.averageImageDeliveryLatencyMs)} ms · save ${fmt(summary.averageSaveLatencyMs)} ms · write ${fmt(summary.storageWriteMBps)} MiB/s")
                    Text("Peak queue: ${summary.peakQueueDepth} · peak thermal status: ${thermalLabel(summary.peakThermalStatus)} · backpressure pauses: ${summary.backpressurePauses}")
                }
            }
        }
        Text("Originals and sidecars are saved in Documents/GeminidMeteor. Captures are not silently downscaled or removed.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 12.dp))
    }
}

private fun supported(value: Boolean?): String = when (value) { true -> "supported"; false -> "unsupported"; null -> "unreported" }
private fun fmt(value: Double?): String = value?.let { "%.2f".format(Locale.US, it) } ?: "—"
private fun duration(ns: Long): String = if (ns <= 0) "0" else "%.2f ms".format(Locale.US, ns / 1_000_000.0)
private fun noiseLabel(mode: Int?): String = when (mode) {
    null -> "Device default"
    0 -> "Off"
    1 -> "Fast"
    2 -> "High quality"
    3 -> "Minimal"
    4 -> "Zero shutter lag"
    else -> "Mode $mode"
}
private fun thermalLabel(status: Int): String = when (status) {
    0 -> "none"; 1 -> "light"; 2 -> "moderate"; 3 -> "severe"; 4 -> "critical"; 5 -> "emergency"; 6 -> "shutdown"; else -> "unknown ($status)"
}
private fun formatBytes(bytes: Long): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var amount = bytes.toDouble(); var index = 0
    while (amount >= 1024.0 && index < units.lastIndex) { amount /= 1024.0; index++ }
    return "%.2f %s".format(Locale.US, amount, units[index])
}
