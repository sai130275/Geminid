package com.sai.geminid.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.layout.ContentScale
import com.sai.geminid.camera.CameraCaptureMetadata
import com.sai.geminid.camera.CameraPerformanceCharacteristics
import com.sai.geminid.camera.CameraPerformanceController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@androidx.compose.runtime.Composable
fun CameraPerformanceScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val controller = remember(context) { CameraPerformanceController(context) }
    var cameraIds by remember { mutableStateOf(emptyList<String>()) }
    var selectedCameraId by remember { mutableStateOf<String?>(null) }
    var surface by remember { mutableStateOf<Surface?>(null) }
    var status by remember { mutableStateOf("Finding cameras…") }
    var error by remember { mutableStateOf<String?>(null) }
    var liveIso by remember { mutableStateOf<Int?>(null) }
    var liveExposure by remember { mutableStateOf<Long?>(null) }
    var afMode by remember { mutableStateOf(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) }
    var compensation by remember { mutableStateOf(0f) }
    var aeLock by remember { mutableStateOf(false) }
    var condition by remember { mutableStateOf("Unspecified") }
    var cameraMenu by remember { mutableStateOf(false) }
    var afMenu by remember { mutableStateOf(false) }
    var conditionMenu by remember { mutableStateOf(false) }
    var comparisonVisible by remember { mutableStateOf(true) }
    val latestByCamera = remember { mutableStateMapOf<String, CameraCaptureMetadata>() }

    LaunchedEffect(Unit) {
        runCatching { controller.getAvailableCameraIds() }
            .onSuccess { ids ->
                cameraIds = ids
                selectedCameraId = ids.firstOrNull()
                status = "${ids.size} Camera2 camera(s) available"
            }
            .onFailure { error = "Could not enumerate cameras: ${it.message}"; status = "Camera scan failed" }
    }
    val selectedCharacteristics = remember(selectedCameraId, cameraIds) {
        selectedCameraId?.let { runCatching { controller.getCharacteristics(it) }.getOrNull() }
    }
    val listener = remember(controller) {
        object : CameraPerformanceController.Listener {
            override fun onStatus(message: String) { status = message }
            override fun onError(message: String) { error = message }
            override fun onLiveResult(iso: Int?, exposureNs: Long?) { liveIso = iso; liveExposure = exposureNs }
            override fun onSaved(metadata: CameraCaptureMetadata) { latestByCamera[metadata.cameraId] = metadata }
        }
    }
    LaunchedEffect(selectedCameraId, surface) {
        val id = selectedCameraId
        val target = surface
        if (id != null && target != null) {
            error = null
            controller.startPreview(id, target, listener)
            afMode = selectedCharacteristics?.autofocusModes?.firstOrNull { it == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE }
                ?: selectedCharacteristics?.autofocusModes?.firstOrNull() ?: CaptureRequest.CONTROL_AF_MODE_OFF
        } else controller.stopPreview()
    }
    LaunchedEffect(afMode) { controller.setAfMode(afMode) }
    LaunchedEffect(compensation) { controller.setExposureCompensation(compensation.toInt()) }
    LaunchedEffect(aeLock) { controller.setAeLock(aeLock) }
    LaunchedEffect(condition) { controller.setConditionLabel(condition) }
    DisposableEffect(controller) { onDispose { controller.close() } }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text("Camera performance testing", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
        Text("Independent Camera2 test module · controls shown only when the selected camera advertises support.", style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Camera ID", style = MaterialTheme.typography.titleMedium)
            Box {
                TextButton(onClick = { cameraMenu = true }) { Text(selectedCameraId ?: "Select") }
                DropdownMenu(expanded = cameraMenu, onDismissRequest = { cameraMenu = false }) {
                    cameraIds.forEach { id ->
                        DropdownMenuItem(text = { Text("Camera ID $id") }, onClick = {
                            cameraMenu = false
                            selectedCameraId = id
                            afMode = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                            compensation = 0f
                            aeLock = false
                        })
                    }
                }
            }
            Text(selectedCharacteristics?.let { "${it.facing} · ${it.hardwareLevel}" } ?: "")
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(185.dp),
            factory = { viewContext ->
                SurfaceView(viewContext).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) { surface = holder.surface }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { /* surfaceCreated already supplied this surface */ }
                        override fun surfaceDestroyed(holder: SurfaceHolder) { surface = null }
                    })
                }
            }
        )
        Text(status, style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("AE result: ISO ${liveIso?.toString() ?: "—"} · exposure ${liveExposure?.let { String.format(Locale.US, "%.3f ms", it / 1_000_000.0) } ?: "—"}")
        selectedCharacteristics?.let { characteristics ->
            if (!characteristics.manualSensorSupported) Text("Manual ISO/shutter unsupported. Preview and capture use auto exposure.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            val c = selectedCharacteristics
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Characteristics", style = MaterialTheme.typography.titleMedium)
                    if (c == null) Text("Unavailable") else {
                        Text("Camera ${c.cameraId} · ${c.facing} · ${c.hardwareLevel}")
                        Text("MANUAL_SENSOR: ${if (c.manualSensorSupported) "supported" else "unsupported"}")
                        Text("ISO range (capability only): ${c.isoRange}")
                        Text("Exposure range (capability only): ${c.exposureRange}")
                        Text("JPEG outputs (${c.jpegSizes.size}): ${c.jpegSizes.joinToString()}")
                        Text("YUV_420_888 outputs (${c.yuvSizes.size}): ${c.yuvSizes.joinToString()}")
                        Text("Burst: ${if (c.burstSupported) "supported" else "unsupported"}")
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Camera controls", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Autofocus")
                        Box {
                            TextButton(onClick = { afMenu = true }) { Text(afLabel(afMode)) }
                            DropdownMenu(expanded = afMenu, onDismissRequest = { afMenu = false }) {
                                selectedCharacteristics?.autofocusModes.orEmpty().forEach { mode ->
                                    DropdownMenuItem(text = { Text(afLabel(mode)) }, onClick = { afMenu = false; afMode = mode })
                                }
                            }
                        }
                    }
                    if (selectedCharacteristics?.autofocusModes.isNullOrEmpty()) Text("Autofocus unsupported")
                    val range = selectedCharacteristics?.compensationRange
                    val stepEv = selectedCharacteristics?.compensationStepEv ?: 0f
                    if (range != null) {
                        Text("AE compensation: ${String.format(Locale.US, "%+.1f", compensation * stepEv)} EV")
                        Slider(
                            value = compensation,
                            onValueChange = { compensation = it },
                            valueRange = range.first.toFloat()..range.last.toFloat(),
                            steps = (range.last - range.first - 1).coerceAtLeast(0)
                        )
                    } else Text("Exposure compensation unsupported")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = aeLock, enabled = selectedCharacteristics?.aeLockAvailable == true, onCheckedChange = { aeLock = it })
                        Text(if (selectedCharacteristics?.aeLockAvailable == true) "AE lock" else "AE lock unsupported")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Test condition")
                        Box {
                            TextButton(onClick = { conditionMenu = true }) { Text(condition) }
                            DropdownMenu(expanded = conditionMenu, onDismissRequest = { conditionMenu = false }) {
                                listOf("Unspecified", "Daylight", "Low light").forEach { label ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = { condition = label; conditionMenu = false })
                                }
                            }
                        }
                    }
                    Text("Condition is a test label supplied by the operator; it does not change camera exposure or verify illuminance.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = selectedCameraId != null, onClick = { error = null; controller.capture(1) }) { Text("Capture JPEG") }
                        Button(enabled = selectedCharacteristics?.burstSupported == true, onClick = { error = null; controller.capture(5) }) { Text("Burst ×5") }
                    }
                }
            }
        }
        item {
            TextButton(onClick = { comparisonVisible = !comparisonVisible }) {
                Text(if (comparisonVisible) "Hide ID 0 vs ID 2 comparison" else "Show ID 0 vs ID 2 comparison")
            }
            if (comparisonVisible) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComparisonCard("Camera ID 0", latestByCamera["0"], Modifier.weight(1f))
                    ComparisonCard("Camera ID 2", latestByCamera["2"], Modifier.weight(1f))
                }
                Text("Capture each camera above to populate this side-by-side comparison. Photos and matching JSON sidecars save under Documents/GeminidTests.", style = MaterialTheme.typography.bodySmall)
            }
        }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ComparisonCard(title: String, metadata: CameraCaptureMetadata?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, metadata?.photoUri) {
        value = metadata?.photoUri?.let { uri -> withContext(Dispatchers.IO) { decode(context, uri) } }
    }
    Card(modifier) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (bitmap != null) Image(bitmap!!.asImageBitmap(), contentDescription = "$title latest capture", modifier = Modifier.fillMaxWidth().aspectRatio(1.25f), contentScale = ContentScale.Crop)
            else Text("No capture yet", modifier = Modifier.height(80.dp))
            Text("${metadata?.actualExposureNs?.let { String.format(Locale.US, "%.3f ms", it / 1_000_000.0) } ?: "Exposure —"}")
            Text("${metadata?.actualIso?.let { "ISO $it" } ?: "ISO —"}")
            Text(metadata?.conditionLabel ?: "—")
        }
    }
}

private suspend fun decode(context: android.content.Context, uri: Uri): Bitmap? = runCatching {
    context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
}.getOrNull()

private fun afLabel(mode: Int): String = when (mode) {
    CaptureRequest.CONTROL_AF_MODE_OFF -> "Off / fixed"
    CaptureRequest.CONTROL_AF_MODE_AUTO -> "Auto"
    CaptureRequest.CONTROL_AF_MODE_MACRO -> "Macro"
    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO -> "Continuous video"
    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE -> "Continuous photo"
    CaptureRequest.CONTROL_AF_MODE_EDOF -> "Extended depth"
    else -> "Mode $mode"
}
