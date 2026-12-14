package com.sai.geminid

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sai.geminid.camera.CameraCapabilityReport
import com.sai.geminid.camera.CameraCapabilityScanner
import com.sai.geminid.camera.CameraExposureCompensationProbe
import com.sai.geminid.camera.CameraExposureProbe
import com.sai.geminid.camera.CameraReportExporter
import com.sai.geminid.camera.CaptureSessionHistory
import com.sai.geminid.ui.CameraPerformanceScreen
import com.sai.geminid.ui.CameraPreferences
import com.sai.geminid.ui.CameraScreen
import com.sai.geminid.ui.GalleryScreen
import com.sai.geminid.ui.SettingsScreen
import com.sai.geminid.ui.theme.CameraBlack
import com.sai.geminid.ui.theme.CameraMutedWhite
import com.sai.geminid.ui.theme.CameraWhite
import com.sai.geminid.ui.theme.GeminidTheme
import java.util.Locale

private enum class AppDestination {
    CAMERA,
    GALLERY,
    SETTINGS,
    CAPABILITIES,
    PERFORMANCE_COMPARISON
}

class MainActivity : ComponentActivity() {
    private val scanner by lazy { CameraCapabilityScanner(this) }
    private val exposureProbe by lazy { CameraExposureProbe(this) }
    private val compensationProbe by lazy { CameraExposureCompensationProbe(this) }
    private val exporter by lazy { CameraReportExporter(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            GeminidTheme {
                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED
                    )
                }
                var permissionError by remember { mutableStateOf<String?>(null) }
                var destination by remember { mutableStateOf(AppDestination.CAMERA) }
                var preferences by remember { mutableStateOf(CameraPreferences()) }
                var sessionHistory by remember { mutableStateOf<List<CaptureSessionHistory>>(emptyList()) }
                var report by remember { mutableStateOf<CameraCapabilityReport?>(null) }
                var exportMessage by remember { mutableStateOf<String?>(null) }
                var probeRunning by remember { mutableStateOf(false) }
                var probeMessage by remember { mutableStateOf<String?>(null) }
                var evProbeRunning by remember { mutableStateOf(false) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasCameraPermission = granted
                    if (granted) {
                        permissionError = null
                        report = scanner.scan()
                    } else {
                        permissionError = "Camera permission is required for Geminid."
                    }
                }

                LaunchedEffect(Unit) {
                    if (hasCameraPermission) {
                        report = scanner.scan()
                    } else {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                }

                BackHandler(enabled = destination != AppDestination.CAMERA) {
                    destination = when (destination) {
                        AppDestination.CAPABILITIES, AppDestination.PERFORMANCE_COMPARISON -> AppDestination.SETTINGS
                        AppDestination.GALLERY, AppDestination.SETTINGS -> AppDestination.CAMERA
                        AppDestination.CAMERA -> AppDestination.CAMERA
                    }
                }

                if (!hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(CameraBlack)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text("Geminid", style = MaterialTheme.typography.headlineMedium, color = CameraWhite)
                            Text(
                                permissionError ?: "Camera permission is required to open the viewfinder.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = CameraMutedWhite
                            )
                            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("Grant Camera Permission")
                            }
                        }
                    }
                } else {
                    AnimatedContent(
                        targetState = destination,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "appNavigation"
                    ) { screen ->
                        when (screen) {
                            AppDestination.CAMERA -> {
                                CameraScreen(
                                    preferences = preferences,
                                    onPreferencesChange = { preferences = it },
                                    onOpenGallery = { destination = AppDestination.GALLERY },
                                    onOpenSettings = { destination = AppDestination.SETTINGS },
                                    onSessionHistoryUpdate = { sessionHistory = it }
                                )
                            }
                            AppDestination.GALLERY -> {
                                GalleryScreen(
                                    sessionHistory = sessionHistory,
                                    onBack = { destination = AppDestination.CAMERA }
                                )
                            }
                            AppDestination.SETTINGS -> {
                                SettingsScreen(
                                    preferences = preferences,
                                    onPreferencesChange = { preferences = it },
                                    onBack = { destination = AppDestination.CAMERA },
                                    onOpenCapabilities = { destination = AppDestination.CAPABILITIES },
                                    onOpenPerformanceComparison = { destination = AppDestination.PERFORMANCE_COMPARISON }
                                )
                            }
                            AppDestination.PERFORMANCE_COMPARISON -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(CameraBlack)
                                        .statusBarsPadding()
                                        .navigationBarsPadding()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        IconButton(onClick = { destination = AppDestination.SETTINGS }) {
                                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CameraWhite)
                                        }
                                        Text("Performance Comparison", style = MaterialTheme.typography.titleMedium, color = CameraWhite)
                                    }
                                    CameraPerformanceScreen(Modifier.weight(1f))
                                }
                            }
                            AppDestination.CAPABILITIES -> {
                                CapabilitiesReportScreen(
                                    report = report,
                                    exportMessage = exportMessage,
                                    probeRunning = probeRunning,
                                    probeMessage = probeMessage,
                                    evProbeRunning = evProbeRunning,
                                    onRescan = { report = scanner.scan(); exportMessage = null },
                                    onExport = { current ->
                                        exportMessage = runCatching { exporter.export(current) }
                                            .fold({ "JSON saved to Downloads (${it.substringAfterLast('/')})" }, { "Export failed: ${it.message ?: "unknown error"}" })
                                    },
                                    onRunExposureProbe = { current ->
                                        val mainRear = current.cameras.firstOrNull { it.isMainRearCamera }
                                        if (mainRear == null) {
                                            probeMessage = "No rear camera available to probe."
                                        } else {
                                            probeRunning = true
                                            probeMessage = "Running independent Camera2 still captures; 5s and 10s tests can take time."
                                            exposureProbe.run(mainRear.id) { results ->
                                                report = current.copy(cameras = current.cameras.map {
                                                    if (it.id == mainRear.id) it.copy(exposureProbeResults = results) else it
                                                })
                                                probeRunning = false
                                                probeMessage = "Exposure probe finished."
                                            }
                                        }
                                    },
                                    onRunEvProbe = { current ->
                                        val mainRear = current.cameras.firstOrNull { it.isMainRearCamera }
                                        if (mainRear != null) {
                                            evProbeRunning = true
                                            compensationProbe.run(mainRear.id) { evResults ->
                                                val latest = report ?: current
                                                report = latest.copy(cameras = latest.cameras.map {
                                                    if (it.id == mainRear.id) it.copy(compensationProbeResults = evResults) else it
                                                })
                                                evProbeRunning = false
                                            }
                                        }
                                    },
                                    onBack = { destination = AppDestination.SETTINGS }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilitiesReportScreen(
    report: CameraCapabilityReport?,
    exportMessage: String?,
    probeRunning: Boolean,
    probeMessage: String?,
    evProbeRunning: Boolean,
    onRescan: () -> Unit,
    onExport: (CameraCapabilityReport) -> Unit,
    onRunExposureProbe: (CameraCapabilityReport) -> Unit,
    onRunEvProbe: (CameraCapabilityReport) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CameraBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CameraWhite)
            }
            Text("Camera2 Capabilities & Probes", style = MaterialTheme.typography.titleLarge, color = CameraWhite)
        }

        report?.let { current ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRescan) { Text("Rescan") }
                    Button(onClick = { onExport(current) }) { Text("Export JSON") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !probeRunning && !evProbeRunning, onClick = { onRunExposureProbe(current) }) {
                        Text(if (probeRunning) "Probing…" else "Probe exposures")
                    }
                    Button(enabled = !evProbeRunning && !probeRunning, onClick = { onRunEvProbe(current) }) {
                        Text(if (evProbeRunning) "Testing EV…" else "Probe AE EV")
                    }
                }
                exportMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite) }
                probeMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite) }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(current.cameras) { camera ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("${camera.name} · ID ${camera.id}", style = MaterialTheme.typography.titleMedium)
                            Text("Facing: ${camera.facing} · ${camera.hardwareLevel}")
                            Text("MANUAL_SENSOR: ${camera.manualSensor.display()} · RAW_SENSOR: ${camera.rawSensor.display()}")
                            Text("ISO range: ${camera.isoRange ?: "Unsupported / unavailable"}")
                            Text("Exposure time: ${camera.exposureRange ?: "Unsupported / unavailable"}")
                            Text("EV compensation: ${camera.exposureCompensation ?: "Unavailable"} · ${camera.exposureCompensationStep ?: "step unavailable"}")
                            Text("Minimum focus distance: ${camera.minimumFocusDistance ?: "Unsupported / unavailable"}")
                            Text("Optical stabilization: ${camera.opticalStabilization}")
                            Text("Manual white balance: ${camera.manualWhiteBalance.display()}")
                            Text("Max frame duration: ${camera.maxFrameDuration ?: "Unsupported / unavailable"}")
                            if (camera.compensationProbeResults.isNotEmpty()) {
                                Text("AE compensation results", style = MaterialTheme.typography.titleSmall)
                                camera.compensationProbeResults.forEach { ev ->
                                    val requestedEv = ev.requestedStep * (camera.exposureCompensationStep?.substringBefore(" EV")?.toFloatOrNull() ?: 0f)
                                    Text("${String.format(Locale.US, "%+.1f", requestedEv)} EV: ${ev.status}")
                                }
                            }
                            if (camera.exposureProbeResults.isNotEmpty()) {
                                Text("Exposure probe results", style = MaterialTheme.typography.titleSmall)
                                camera.exposureProbeResults.forEach { result ->
                                    Text("${result.requestedExposureNs / 1_000_000.0}ms: ${result.status}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Boolean?.display(): String = when (this) {
    true -> "Supported"
    false -> "Unsupported"
    null -> "Unavailable"
}
