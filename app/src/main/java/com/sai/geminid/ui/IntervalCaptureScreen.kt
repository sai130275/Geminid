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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sai.geminid.camera.CameraPerformanceController
import com.sai.geminid.camera.CaptureSessionHistory
import com.sai.geminid.camera.IntervalCaptureEngine
import com.sai.geminid.camera.IntervalCapturePlan
import com.sai.geminid.camera.IntervalCaptureSnapshot
import com.sai.geminid.camera.StorageMonitor
import com.sai.geminid.camera.StorageSnapshot
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@androidx.compose.runtime.Composable
fun IntervalCaptureScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(IntervalCaptureSnapshot(null, null, "IDLE", 0, 0, 0, 0, 0, null, emptyList())) }
    var cameraIds by remember { mutableStateOf(emptyList<String>()) }
    var cameraId by remember { mutableStateOf("0") }
    var surface by remember { mutableStateOf<Surface?>(null) }
    var previewReady by remember { mutableStateOf(false) }
    var cameraStatus by remember { mutableStateOf("Opening camera preview…") }
    var uiError by remember { mutableStateOf<String?>(null) }
    var latestIso by remember { mutableStateOf<Int?>(null) }
    var latestExposure by remember { mutableStateOf<Long?>(null) }
    var intervalSeconds by remember { mutableStateOf("5") }
    var totalPhotos by remember { mutableStateOf("10") }
    var durationSeconds by remember { mutableStateOf("60") }
    var burstSize by remember { mutableStateOf(1) }
    var storage by remember { mutableStateOf<StorageSnapshot?>(null) }
    var cameraMenu by remember { mutableStateOf(false) }
    val storageMonitor = remember(context) { StorageMonitor(context) }
    val controller = remember(context) { CameraPerformanceController(context) }
    val engine = remember(context) {
        IntervalCaptureEngine(context, object : IntervalCaptureEngine.Listener {
            override fun onUpdate(value: IntervalCaptureSnapshot) { snapshot = value }
            override fun onError(message: String) { uiError = message }
        })
    }
    val cameraListener = remember(controller) {
        object : CameraPerformanceController.Listener {
            override fun onStatus(message: String) {
                cameraStatus = message
                if (message.contains("preview ready")) { previewReady = true; uiError = null }
            }
            override fun onError(message: String) { uiError = message; previewReady = false }
            override fun onLiveResult(iso: Int?, exposureNs: Long?) { latestIso = iso; latestExposure = exposureNs }
            override fun onSaved(metadata: com.sai.geminid.camera.CameraCaptureMetadata) { storage = storageMonitor.snapshot() }
        }
    }
    LaunchedEffect(Unit) {
        cameraIds = runCatching { controller.getAvailableCameraIds().filter { it == "0" || it == "2" } }.getOrDefault(emptyList())
        if (cameraId !in cameraIds) cameraId = cameraIds.firstOrNull() ?: "0"
        snapshot = engine.currentSnapshot()
        storage = storageMonitor.snapshot()
    }
    LaunchedEffect(cameraId, surface) {
        val target = surface
        if (target != null) {
            previewReady = false
            controller.startPreview(cameraId, target, cameraListener)
        } else controller.stopPreview()
    }
    LaunchedEffect(Unit) {
        while (true) { storage = storageMonitor.snapshot(); delay(15_000) }
    }
    DisposableEffect(controller, engine) {
        onDispose { engine.close(); controller.close() }
    }
    val characteristics = remember(cameraId, cameraIds) { runCatching { controller.getCharacteristics(cameraId) }.getOrNull() }
    val active = snapshot.state in setOf("RUNNING", "PAUSED", "STOPPING")
    val freeText = storage?.let { "${it.readableAvailable()} free (${it.availablePercent}% of volume)" } ?: "Storage unavailable"

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Astrophotography interval capture", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
        Text("Camera stays in one Camera2 session during the sequence. Exposures remain auto-controlled unless the device advertises manual sensor support.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Camera ID")
            TextButton(enabled = !active, onClick = { cameraMenu = true }) { Text(cameraId) }
            androidx.compose.material3.DropdownMenu(expanded = cameraMenu, onDismissRequest = { cameraMenu = false }) {
                cameraIds.forEach { id ->
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Camera ID $id") }, onClick = { cameraId = id; burstSize = 1; cameraMenu = false })
                }
            }
            Text(characteristics?.let { "${it.facing} · ${it.hardwareLevel}" } ?: "")
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(150.dp),
            factory = { viewContext -> SurfaceView(viewContext).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) { surface = holder.surface }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) { surface = null; previewReady = false }
                })
            } }
        )
        Text(cameraStatus, style = MaterialTheme.typography.bodySmall)
        Text("Actual AE result: ISO ${latestIso?.toString() ?: "—"} · ${latestExposure?.let { "%.3f ms".format(it / 1_000_000.0) } ?: "exposure —"}")
        Text(freeText, style = MaterialTheme.typography.bodySmall)
        uiError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (uiError != null) TextButton(enabled = surface != null, onClick = {
            uiError = null
            surface?.let { controller.startPreview(cameraId, it, cameraListener) }
        }) { Text("Reconnect preview") }

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Capture plan", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumberField("Interval (s)", intervalSeconds, { intervalSeconds = it }, Modifier.weight(1f))
                            NumberField("Total photos", totalPhotos, { totalPhotos = it }, Modifier.weight(1f))
                        }
                        NumberField("Maximum capture duration (s)", durationSeconds, { durationSeconds = it }, Modifier.fillMaxWidth())
                        Text("The session stops when either the photo count or duration limit is reached. Bursts are one trigger; interval is between triggers.", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Burst frames")
                            FilterChip(selected = burstSize == 1, onClick = { burstSize = 1 }, label = { Text("Single") })
                            FilterChip(selected = burstSize > 1, enabled = characteristics?.burstSupported == true, onClick = { burstSize = 5 }, label = { Text("×5") })
                        }
                        if (burstSize > 1 && characteristics?.burstSupported != true) Text("Burst unsupported; select a supported burst camera or single capture.", color = MaterialTheme.colorScheme.error)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = previewReady && !active && intervalSeconds.toLongOrNull()?.let { it >= 1 } == true &&
                                totalPhotos.toIntOrNull()?.let { it > 0 } == true && durationSeconds.toLongOrNull()?.let { it > 0 } == true,
                                onClick = {
                                    uiError = null
                                    val plan = IntervalCapturePlan(cameraId, intervalSeconds.toLong() * 1000L, totalPhotos.toInt(),
                                        durationSeconds.toLong() * 1000L, if (characteristics?.burstSupported == true) burstSize else 1)
                                    engine.start(plan, controller)
                                }) { Text("Start") }
                            Button(enabled = snapshot.state == "RUNNING", onClick = { engine.pause() }) { Text("Pause") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = snapshot.state == "PAUSED", onClick = { engine.resume() }) { Text("Resume") }
                            Button(enabled = snapshot.state in setOf("RUNNING", "PAUSED"), onClick = { engine.stop() }) { Text("Stop") }
                        }
                    }
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Session progress · ${snapshot.state}", style = MaterialTheme.typography.titleMedium)
                        LinearProgressIndicator(progress = { snapshot.progress }, modifier = Modifier.fillMaxWidth())
                        Text("${snapshot.savedPhotos} / ${snapshot.totalPhotos} photos saved · ${snapshot.attemptedBatches} trigger(s) · ${formatDuration(snapshot.elapsedMs)} / ${formatDuration(snapshot.durationMs)}")
                        snapshot.sessionId?.let { Text("Session $it", style = MaterialTheme.typography.bodySmall) }
                        snapshot.lastError?.let { Text("Latest error: $it", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            item { Text("Session history", style = MaterialTheme.typography.titleMedium) }
            if (snapshot.history.isEmpty()) item { Text("No capture sessions yet.") }
            items(snapshot.history) { entry -> SessionHistoryCard(entry) }
        }
    }
}

@androidx.compose.runtime.Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(value = value, onValueChange = { newValue -> onChange(newValue.filter(Char::isDigit).take(6)) }, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = modifier)
}

@androidx.compose.runtime.Composable
private fun SessionHistoryCard(entry: CaptureSessionHistory) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${entry.cameraId} · ${entry.status} · ${entry.savedPhotos}/${entry.totalPhotos} saved", style = MaterialTheme.typography.titleSmall)
            Text("Started ${formatTimestamp(entry.startedAt)} · every ${entry.intervalMs / 1000.0}s · duration ${entry.durationMs / 1000}s", style = MaterialTheme.typography.bodySmall)
            Text("${entry.attemptedBatches} trigger(s), burst ${entry.burstSize} · session ${entry.sessionId.take(8)}", style = MaterialTheme.typography.bodySmall)
            entry.errors.lastOrNull()?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

private fun formatDuration(ms: Long): String = "${ms / 60_000}:${((ms / 1000) % 60).toString().padStart(2, '0')}"
private fun formatTimestamp(value: String): String = runCatching {
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault()).format(Instant.parse(value))
}.getOrDefault(value)
