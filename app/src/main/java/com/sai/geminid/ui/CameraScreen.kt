package com.sai.geminid.ui

import android.graphics.Bitmap
import android.hardware.camera2.CaptureRequest
import android.os.StatFs
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sai.geminid.camera.CameraCaptureMetadata
import com.sai.geminid.camera.CameraPerformanceCharacteristics
import com.sai.geminid.camera.CameraPerformanceController
import com.sai.geminid.camera.CaptureSessionHistory
import com.sai.geminid.camera.IntervalCaptureEngine
import com.sai.geminid.camera.IntervalCapturePlan
import com.sai.geminid.camera.IntervalCaptureSnapshot
import com.sai.geminid.camera.MeteorCameraProfile
import com.sai.geminid.camera.MeteorCaptureController
import com.sai.geminid.camera.MeteorFormat
import com.sai.geminid.camera.MeteorMetrics
import com.sai.geminid.camera.MeteorRunConfig
import com.sai.geminid.camera.MeteorRunSummary
import com.sai.geminid.camera.SavedMeteorFrame
import com.sai.geminid.ui.theme.CameraAmber
import com.sai.geminid.ui.theme.CameraBlack
import com.sai.geminid.ui.theme.CameraCharcoal
import com.sai.geminid.ui.theme.CameraErrorRed
import com.sai.geminid.ui.theme.CameraMutedWhite
import com.sai.geminid.ui.theme.CameraOutline
import com.sai.geminid.ui.theme.CameraRecordingRed
import com.sai.geminid.ui.theme.CameraSurfaceVariant
import com.sai.geminid.ui.theme.CameraWhite
import kotlinx.coroutines.delay
import java.util.Locale

enum class CaptureMode(val label: String) {
    METEOR("Meteor"),
    INTERVAL("Interval"),
    BURST("Burst"),
    PHOTO("Photo")
}

data class CameraPreferences(
    val cameraId: String = "0",
    val meteorFormat: MeteorFormat = MeteorFormat.JPEG,
    val jpegQuality: Int = 100,
    val noiseReductionMode: Int? = null,
    val selectedResolutionLabel: String = "",
    val intervalSeconds: String = "5",
    val totalPhotos: String = "10",
    val durationSeconds: String = "60",
    val burstCount: Int = 5
)

@Composable
fun CameraScreen(
    preferences: CameraPreferences,
    onPreferencesChange: (CameraPreferences) -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onSessionHistoryUpdate: (List<CaptureSessionHistory>) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedMode by remember { mutableStateOf(CaptureMode.METEOR) }
    val context = LocalContext.current
    var latestThumb by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(Unit) {
        latestThumb = loadLatestGalleryThumbnail(context)
    }

    if (selectedMode == CaptureMode.METEOR) {
        MeteorCameraHost(
            preferences = preferences,
            onPreferencesChange = onPreferencesChange,
            selectedMode = selectedMode,
            onSelectMode = { selectedMode = it },
            latestThumb = latestThumb,
            onRefreshThumb = { latestThumb = loadLatestGalleryThumbnail(context) },
            onOpenGallery = onOpenGallery,
            onOpenSettings = onOpenSettings,
            modifier = modifier
        )
    } else {
        PerformanceCameraHost(
            preferences = preferences,
            onPreferencesChange = onPreferencesChange,
            selectedMode = selectedMode,
            onSelectMode = { selectedMode = it },
            latestThumb = latestThumb,
            onRefreshThumb = { latestThumb = loadLatestGalleryThumbnail(context) },
            onOpenGallery = onOpenGallery,
            onOpenSettings = onOpenSettings,
            onSessionHistoryUpdate = onSessionHistoryUpdate,
            modifier = modifier
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeteorCameraHost(
    preferences: CameraPreferences,
    onPreferencesChange: (CameraPreferences) -> Unit,
    selectedMode: CaptureMode,
    onSelectMode: (CaptureMode) -> Unit,
    latestThumb: Bitmap?,
    onRefreshThumb: suspend () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var metrics by remember { mutableStateOf(MeteorMetrics()) }
    var surface by remember { mutableStateOf<Surface?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Ready") }
    var lastFrame by remember { mutableStateOf<SavedMeteorFrame?>(null) }
    var lastSummary by remember { mutableStateOf<MeteorRunSummary?>(null) }
    var showAdvancedSheet by remember { mutableStateOf(false) }
    var showStatsOverlay by remember { mutableStateOf(false) }
    var thumbRefreshKey by remember { mutableStateOf(0) }

    val controller = remember(context) {
        MeteorCaptureController(context, object : MeteorCaptureController.Listener {
            override fun onMetrics(value: MeteorMetrics) { metrics = value }
            override fun onStatus(message: String) { status = message }
            override fun onError(message: String) { error = message }
            override fun onFrameSaved(frame: SavedMeteorFrame) {
                lastFrame = frame
                thumbRefreshKey++
            }
            override fun onFinished(summary: MeteorRunSummary) {
                lastSummary = summary
                thumbRefreshKey++
            }
        })
    }

    val cameraIds = remember(controller) { runCatching { controller.availableCameraIds() }.getOrDefault(listOf("0", "2")) }
    val profile: MeteorCameraProfile? = remember(controller, preferences.cameraId) {
        runCatching { controller.profile(preferences.cameraId) }.getOrNull()
    }
    val outputSizes = when (preferences.meteorFormat) {
        MeteorFormat.JPEG -> profile?.jpegSizes.orEmpty()
        MeteorFormat.YUV_420_888 -> profile?.yuvSizes.orEmpty()
    }
    val selectedOutput = outputSizes.firstOrNull {
        "${it.size.width}×${it.size.height}" == preferences.selectedResolutionLabel
    } ?: outputSizes.firstOrNull()

    val configuration = selectedOutput?.let {
        MeteorRunConfig(
            cameraId = preferences.cameraId,
            size = it.size,
            format = preferences.meteorFormat,
            jpegQuality = preferences.jpegQuality,
            noiseReductionMode = preferences.noiseReductionMode
        )
    }

    LaunchedEffect(thumbRefreshKey) {
        if (thumbRefreshKey > 0) onRefreshThumb()
    }
    LaunchedEffect(configuration, surface) {
        val target = surface
        if (configuration != null && target != null && metrics.state !in setOf("RUNNING", "DRAINING")) {
            error = null
            controller.openPreview(configuration, target)
        }
    }
    LaunchedEffect(metrics.state, metrics.cameraId) {
        if (metrics.state == "READY" && metrics.cameraId == preferences.cameraId) {
            error = null
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            metrics = controller.currentMetrics()
            delay(1_000)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, configuration, surface) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val target = surface
                if (configuration != null && target != null && target.isValid && metrics.state in setOf("ERROR", "STOPPED_WITH_ERRORS", "WAITING_FOR_PREVIEW")) {
                    error = null
                    controller.openPreview(configuration, target)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(controller) {
        onDispose { controller.close() }
    }

    val isCapturing = metrics.state == "RUNNING"
    val isDraining = metrics.state == "DRAINING"
    val active = isCapturing || isDraining
    val readyToStart = metrics.state in setOf("READY", "STOPPED", "STOPPED_WITH_ERRORS", "ERROR") && configuration != null

    val latestIsoText = (metrics.liveIso ?: lastFrame?.metadata?.actualIso)?.let { "$it" } ?: "AUTO"
    val latestShutterText = (metrics.liveExposureNs ?: lastFrame?.metadata?.actualExposureNs)?.let { formatExposureMs(it) } ?: "AUTO"
    val focusText = "AF-C"
    val resolutionText = selectedOutput?.size?.let { "${it.width}×${it.height} ${if (preferences.meteorFormat == MeteorFormat.JPEG) "JPEG" else "YUV"}" } ?: "—"
    val storageText = formatCompactBytes(metrics.freeStorageBytes)

    Box(modifier = modifier.fillMaxSize().background(CameraBlack)) {
        CameraPreviewSurface(
            onSurfaceReady = { surface = it },
            onSurfaceDestroyed = { surface = null },
            modifier = Modifier.fillMaxSize()
        )

        // Subtle top & bottom gradient scrims for legibility over live preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(270.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
        )

        // Top Toolbar + Camera Telemetry Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopCameraToolbar(
                cameraId = preferences.cameraId,
                cameraIds = cameraIds,
                canSwitchCamera = !active && cameraIds.size > 1,
                onSwitchCamera = { nextId ->
                    onPreferencesChange(preferences.copy(cameraId = nextId, selectedResolutionLabel = ""))
                },
                statusText = when {
                    isCapturing -> "REC · ${formatElapsedMs(metrics.elapsedMs)}"
                    isDraining -> "FLUSHING…"
                    error != null || metrics.lastError != null -> "ATTENTION"
                    else -> statusLabelShort(metrics.state)
                },
                isRecording = isCapturing,
                isError = error != null || metrics.lastError != null,
                flashText = "FLASH OFF",
                onOpenSettings = onOpenSettings,
                settingsEnabled = !active
            )

            CameraReadoutStrip(
                cameraLabel = friendlyCameraName(preferences.cameraId),
                resolution = resolutionText,
                storage = storageText,
                iso = latestIsoText,
                shutter = latestShutterText,
                focus = focusText,
                wb = "AUTO"
            )

            (error ?: metrics.lastError)?.let { err ->
                Surface(
                    color = CameraRecordingRed.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, CameraRecordingRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = CameraWhite,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Meteor HUD & Expandable Stats above bottom controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(
                visible = showStatsOverlay,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                MeteorCompactStatsOverlay(
                    metrics = metrics,
                    lastSummary = lastSummary,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            MeteorLiveHudPill(
                metrics = metrics,
                isCapturing = isCapturing,
                isDraining = isDraining,
                statsExpanded = showStatsOverlay,
                onToggleStats = { showStatsOverlay = !showStatsOverlay },
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            CaptureModeSelector(
                selectedMode = selectedMode,
                enabled = !active,
                onSelectMode = onSelectMode
            )

            BottomShutterBar(
                latestThumb = latestThumb,
                isCapturing = isCapturing,
                isDraining = isDraining,
                shutterEnabled = if (isCapturing) true else readyToStart,
                isContinuousMode = true,
                onGalleryClick = { if (!active) onOpenGallery() },
                onShutterClick = {
                    if (isCapturing) {
                        controller.stopCapture()
                    } else if (readyToStart) {
                        error = null
                        lastSummary = null
                        controller.startCapture()
                    }
                },
                onAdvancedClick = { showAdvancedSheet = true }
            )
        }
    }

    if (showAdvancedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAdvancedSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = CameraCharcoal,
            contentColor = CameraWhite
        ) {
            MeteorAdvancedSheetContent(
                preferences = preferences,
                onPreferencesChange = onPreferencesChange,
                cameraIds = cameraIds,
                profile = profile,
                outputSizes = outputSizes.map { "${it.size.width}×${it.size.height}" },
                metrics = metrics,
                active = active,
                onClose = { showAdvancedSheet = false }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerformanceCameraHost(
    preferences: CameraPreferences,
    onPreferencesChange: (CameraPreferences) -> Unit,
    selectedMode: CaptureMode,
    onSelectMode: (CaptureMode) -> Unit,
    latestThumb: Bitmap?,
    onRefreshThumb: suspend () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onSessionHistoryUpdate: (List<CaptureSessionHistory>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(IntervalCaptureSnapshot(null, null, "IDLE", 0, 0, 0, 0, 0, null, emptyList())) }
    var surface by remember { mutableStateOf<Surface?>(null) }
    var previewReady by remember { mutableStateOf(false) }
    var uiError by remember { mutableStateOf<String?>(null) }
    var latestIso by remember { mutableStateOf<Int?>(null) }
    var latestExposure by remember { mutableStateOf<Long?>(null) }
    var afMode by remember { mutableStateOf(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) }
    var compensation by remember { mutableStateOf(0f) }
    var aeLock by remember { mutableStateOf(false) }
    var freeBytes by remember { mutableStateOf(availableStorageBytes(context)) }
    var showAdvancedSheet by remember { mutableStateOf(false) }
    var thumbRefreshKey by remember { mutableStateOf(0) }

    val controller = remember(context) { CameraPerformanceController(context) }
    val engine = remember(context) {
        IntervalCaptureEngine(context, object : IntervalCaptureEngine.Listener {
            override fun onUpdate(value: IntervalCaptureSnapshot) {
                snapshot = value
                onSessionHistoryUpdate(value.history)
            }
            override fun onError(message: String) { uiError = message }
        })
    }
    val listener = remember(controller) {
        object : CameraPerformanceController.Listener {
            override fun onStatus(message: String) {
                if (message.contains("preview ready")) {
                    previewReady = true
                    uiError = null
                }
            }
            override fun onError(message: String) {
                uiError = message
                previewReady = false
            }
            override fun onLiveResult(iso: Int?, exposureNs: Long?) {
                latestIso = iso
                latestExposure = exposureNs
            }
            override fun onSaved(metadata: CameraCaptureMetadata) {
                freeBytes = availableStorageBytes(context)
                thumbRefreshKey++
            }
        }
    }

    val cameraIds = remember(controller) {
        runCatching { controller.getAvailableCameraIds().filter { it == "0" || it == "2" } }.getOrDefault(listOf("0", "2"))
    }
    val characteristics: CameraPerformanceCharacteristics? = remember(controller, preferences.cameraId) {
        runCatching { controller.getCharacteristics(preferences.cameraId) }.getOrNull()
    }

    LaunchedEffect(Unit) {
        snapshot = engine.currentSnapshot()
        onSessionHistoryUpdate(snapshot.history)
    }
    LaunchedEffect(thumbRefreshKey) {
        if (thumbRefreshKey > 0) onRefreshThumb()
    }
    LaunchedEffect(preferences.cameraId, surface) {
        val target = surface
        if (target != null) {
            previewReady = false
            uiError = null
            controller.startPreview(preferences.cameraId, target, listener)
            afMode = characteristics?.autofocusModes?.firstOrNull { it == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE }
                ?: characteristics?.autofocusModes?.firstOrNull()
                ?: CaptureRequest.CONTROL_AF_MODE_OFF
        } else {
            controller.stopPreview()
        }
    }
    LaunchedEffect(afMode) { controller.setAfMode(afMode) }
    LaunchedEffect(compensation) { controller.setExposureCompensation(compensation.toInt()) }
    LaunchedEffect(aeLock) { controller.setAeLock(aeLock) }
    DisposableEffect(controller) {
        onDispose {
            if (snapshot.state in setOf("RUNNING", "PAUSED")) engine.stop()
            controller.close()
        }
    }

    val intervalActive = snapshot.state in setOf("RUNNING", "PAUSED")
    val burstSupported = characteristics?.burstSupported == true
    val shutterEnabled = when (selectedMode) {
        CaptureMode.INTERVAL -> intervalActive || (
            previewReady &&
                preferences.intervalSeconds.toLongOrNull()?.let { it >= 1 } == true &&
                preferences.totalPhotos.toIntOrNull()?.let { it > 0 } == true &&
                preferences.durationSeconds.toLongOrNull()?.let { it > 0 } == true
            )
        CaptureMode.BURST -> previewReady && burstSupported
        CaptureMode.PHOTO -> previewReady
        CaptureMode.METEOR -> false
    }

    Box(modifier = modifier.fillMaxSize().background(CameraBlack)) {
        CameraPreviewSurface(
            onSurfaceReady = { surface = it },
            onSurfaceDestroyed = { surface = null },
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(270.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TopCameraToolbar(
                cameraId = preferences.cameraId,
                cameraIds = cameraIds,
                canSwitchCamera = !intervalActive && cameraIds.size > 1,
                onSwitchCamera = { nextId ->
                    compensation = 0f
                    aeLock = false
                    onPreferencesChange(preferences.copy(cameraId = nextId, selectedResolutionLabel = ""))
                },
                statusText = when {
                    snapshot.state == "RUNNING" -> "INTERVAL · ${snapshot.savedPhotos}/${snapshot.totalPhotos}"
                    snapshot.state == "PAUSED" -> "PAUSED"
                    uiError != null -> "ATTENTION"
                    previewReady -> selectedMode.label.uppercase(Locale.US)
                    else -> "INITIALIZING"
                },
                isRecording = snapshot.state == "RUNNING",
                isError = uiError != null,
                flashText = "FLASH OFF",
                onOpenSettings = onOpenSettings,
                settingsEnabled = !intervalActive
            )

            CameraReadoutStrip(
                cameraLabel = friendlyCameraName(preferences.cameraId),
                resolution = characteristics?.jpegSizes?.firstOrNull()?.let { "$it JPEG" } ?: "—",
                storage = formatCompactBytes(freeBytes),
                iso = latestIso?.toString() ?: "AUTO",
                shutter = latestExposure?.let { formatExposureMs(it) } ?: "AUTO",
                focus = afShortLabel(afMode),
                wb = "AUTO"
            )

            (uiError ?: snapshot.lastError)?.let { err ->
                Surface(
                    color = CameraRecordingRed.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().border(1.dp, CameraRecordingRed.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                ) {
                    Text(err, style = MaterialTheme.typography.bodySmall, color = CameraWhite, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (selectedMode == CaptureMode.INTERVAL) {
                IntervalStatusPill(
                    snapshot = snapshot,
                    onPauseResume = { if (snapshot.state == "RUNNING") engine.pause() else engine.resume() },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            } else if (selectedMode == CaptureMode.BURST && !burstSupported) {
                Surface(color = CameraCharcoal.copy(alpha = 0.85f), shape = RoundedCornerShape(20.dp)) {
                    Text(
                        "Burst unsupported on this camera",
                        style = MaterialTheme.typography.bodySmall,
                        color = CameraErrorRed,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            CaptureModeSelector(
                selectedMode = selectedMode,
                enabled = !intervalActive,
                onSelectMode = onSelectMode
            )

            BottomShutterBar(
                latestThumb = latestThumb,
                isCapturing = intervalActive,
                isDraining = false,
                shutterEnabled = shutterEnabled,
                isContinuousMode = selectedMode == CaptureMode.INTERVAL,
                onGalleryClick = { if (!intervalActive) onOpenGallery() },
                onShutterClick = {
                    uiError = null
                    when (selectedMode) {
                        CaptureMode.INTERVAL -> {
                            if (intervalActive) {
                                engine.stop()
                            } else {
                                val plan = IntervalCapturePlan(
                                    cameraId = preferences.cameraId,
                                    intervalMs = preferences.intervalSeconds.toLong() * 1000L,
                                    totalPhotos = preferences.totalPhotos.toInt(),
                                    durationMs = preferences.durationSeconds.toLong() * 1000L,
                                    burstSize = if (burstSupported) preferences.burstCount.coerceAtLeast(1) else 1
                                )
                                engine.start(plan, controller)
                            }
                        }
                        CaptureMode.BURST -> if (burstSupported) controller.capture(preferences.burstCount.coerceAtLeast(2))
                        CaptureMode.PHOTO -> controller.capture(1)
                        CaptureMode.METEOR -> Unit
                    }
                },
                onAdvancedClick = { showAdvancedSheet = true }
            )
        }
    }

    if (showAdvancedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAdvancedSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = CameraCharcoal,
            contentColor = CameraWhite
        ) {
            PerformanceAdvancedSheetContent(
                preferences = preferences,
                onPreferencesChange = onPreferencesChange,
                selectedMode = selectedMode,
                cameraIds = cameraIds,
                characteristics = characteristics,
                afMode = afMode,
                onAfModeChange = { afMode = it },
                compensation = compensation,
                onCompensationChange = { compensation = it },
                aeLock = aeLock,
                onAeLockChange = { aeLock = it },
                active = intervalActive,
                onClose = { showAdvancedSheet = false }
            )
        }
    }
}

@Composable
private fun CameraPreviewSurface(
    onSurfaceReady: (Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            SurfaceView(viewContext).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) { onSurfaceReady(holder.surface) }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) { onSurfaceDestroyed() }
                })
            }
        }
    )
}

@Composable
private fun TopCameraToolbar(
    cameraId: String,
    cameraIds: List<String>,
    canSwitchCamera: Boolean,
    onSwitchCamera: (String) -> Unit,
    statusText: String,
    isRecording: Boolean,
    isError: Boolean,
    flashText: String,
    onOpenSettings: () -> Unit,
    settingsEnabled: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            color = CameraCharcoal.copy(alpha = 0.78f),
            shape = CircleShape,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(enabled = canSwitchCamera) {
                    val idx = cameraIds.indexOf(cameraId)
                    val next = cameraIds[(idx + 1).coerceAtLeast(0) % cameraIds.size]
                    onSwitchCamera(next)
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Switch camera", tint = if (canSwitchCamera) CameraWhite else CameraMutedWhite, modifier = Modifier.size(16.dp))
                Text("Cam $cameraId", style = MaterialTheme.typography.labelLarge, color = CameraWhite)
            }
        }

        Surface(
            color = if (isRecording) CameraRecordingRed.copy(alpha = 0.25f) else CameraCharcoal.copy(alpha = 0.78f),
            shape = CircleShape,
            modifier = if (isRecording) Modifier.border(1.dp, CameraRecordingRed, CircleShape) else Modifier
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isRecording) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(CameraRecordingRed))
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isError && !isRecording) CameraErrorRed else CameraWhite
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Surface(color = CameraCharcoal.copy(alpha = 0.65f), shape = CircleShape) {
                Text(
                    text = flashText,
                    style = MaterialTheme.typography.labelSmall,
                    color = CameraMutedWhite,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            IconButton(
                onClick = onOpenSettings,
                enabled = settingsEnabled,
                modifier = Modifier.size(44.dp).clip(CircleShape).background(CameraCharcoal.copy(alpha = 0.78f))
            ) {
                Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = if (settingsEnabled) CameraWhite else CameraMutedWhite, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun CameraReadoutStrip(
    cameraLabel: String,
    resolution: String,
    storage: String,
    iso: String,
    shutter: String,
    focus: String,
    wb: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$cameraLabel · $resolution", style = MaterialTheme.typography.bodySmall, color = CameraWhite)
            Text("$storage free", style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TelemetryBadge("ISO", iso, Modifier.weight(1f))
            TelemetryBadge("SHUTTER", shutter, Modifier.weight(1f))
            TelemetryBadge("FOCUS", focus, Modifier.weight(1f))
            TelemetryBadge("WB", wb, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TelemetryBadge(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = CameraCharcoal.copy(alpha = 0.72f),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = CameraMutedWhite)
            Text(value, style = MaterialTheme.typography.labelMedium, color = CameraWhite, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun MeteorLiveHudPill(
    metrics: MeteorMetrics,
    isCapturing: Boolean,
    isDraining: Boolean,
    statsExpanded: Boolean,
    onToggleStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CameraCharcoal.copy(alpha = 0.85f),
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.border(1.dp, CameraOutline, RoundedCornerShape(24.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (isCapturing) CameraRecordingRed else if (isDraining) CameraAmber else CameraMutedWhite)
                )
                Text(formatElapsedMs(metrics.elapsedMs), style = MaterialTheme.typography.titleSmall, color = CameraWhite)
                Text("${metrics.framesSaved} frames", style = MaterialTheme.typography.bodySmall, color = CameraWhite)
                Text("${fmtDouble(metrics.currentFps)} fps", style = MaterialTheme.typography.bodySmall, color = CameraAmber)
                if (metrics.droppedFrames > 0 || metrics.missedRequests > 0) {
                    Text(
                        "${metrics.droppedFrames + metrics.missedRequests} missed",
                        style = MaterialTheme.typography.labelSmall,
                        color = CameraErrorRed
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onToggleStats)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Stats", style = MaterialTheme.typography.labelMedium, color = CameraAmber)
                Icon(
                    imageVector = if (statsExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                    contentDescription = "Toggle stats",
                    tint = CameraAmber,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun MeteorCompactStatsOverlay(
    metrics: MeteorMetrics,
    lastSummary: MeteorRunSummary?,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CameraCharcoal.copy(alpha = 0.92f),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, CameraOutline, RoundedCornerShape(16.dp))
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Meteor Capture Telemetry", style = MaterialTheme.typography.labelLarge, color = CameraAmber)
            Text(
                "Started ${metrics.captureStarted} · Results ${metrics.resultsReceived} · Acquired ${metrics.imagesAcquired} · Saved ${metrics.framesSaved}",
                style = MaterialTheme.typography.bodySmall,
                color = CameraWhite
            )
            Text(
                "Interval avg/min/max: ${fmtDouble(metrics.averageIntervalMs)} / ${fmtDouble(metrics.minimumIntervalMs)} / ${fmtDouble(metrics.maximumIntervalMs)} ms",
                style = MaterialTheme.typography.bodySmall,
                color = CameraMutedWhite
            )
            Text(
                "Write ${fmtDouble(metrics.storageWriteMBps)} MiB/s · Backlog ${metrics.writerBacklog} · Pauses ${metrics.backpressurePauses} · Thermal ${thermalName(metrics.thermalStatus)}",
                style = MaterialTheme.typography.bodySmall,
                color = CameraMutedWhite
            )
            lastSummary?.let {
                Text(
                    "Last run: ${it.framesSaved}/${it.captureStarted} saved (${fmtDouble(it.averageFps)} fps, ${it.droppedFrames} dropped)",
                    style = MaterialTheme.typography.bodySmall,
                    color = CameraAmber
                )
            }
        }
    }
}

@Composable
private fun IntervalStatusPill(
    snapshot: IntervalCaptureSnapshot,
    onPauseResume: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CameraCharcoal.copy(alpha = 0.85f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth().border(1.dp, CameraOutline, RoundedCornerShape(18.dp))
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${snapshot.state} · ${snapshot.savedPhotos}/${snapshot.totalPhotos} saved",
                    style = MaterialTheme.typography.labelLarge,
                    color = CameraWhite
                )
                if (snapshot.state in setOf("RUNNING", "PAUSED")) {
                    TextButton(onClick = onPauseResume) {
                        Text(if (snapshot.state == "RUNNING") "Pause" else "Resume", color = CameraAmber)
                    }
                } else {
                    Text("${formatElapsedMs(snapshot.elapsedMs)} / ${formatElapsedMs(snapshot.durationMs)}", style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
                }
            }
            if (snapshot.state in setOf("RUNNING", "PAUSED")) {
                LinearProgressIndicator(
                    progress = { snapshot.progress },
                    color = CameraAmber,
                    trackColor = CameraSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun CaptureModeSelector(
    selectedMode: CaptureMode,
    enabled: Boolean,
    onSelectMode: (CaptureMode) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CaptureMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            Surface(
                color = if (selected) CameraAmber else Color.Transparent,
                shape = CircleShape,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = enabled) { onSelectMode(mode) }
            ) {
                Text(
                    text = mode.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) CameraBlack else if (enabled) CameraWhite else CameraMutedWhite,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun BottomShutterBar(
    latestThumb: Bitmap?,
    isCapturing: Boolean,
    isDraining: Boolean,
    shutterEnabled: Boolean,
    isContinuousMode: Boolean,
    onGalleryClick: () -> Unit,
    onShutterClick: () -> Unit,
    onAdvancedClick: () -> Unit
) {
    val innerSize by animateDpAsState(targetValue = if (isCapturing && isContinuousMode) 28.dp else 60.dp, label = "shutterSize")
    val innerCorner by animateDpAsState(targetValue = if (isCapturing && isContinuousMode) 8.dp else 30.dp, label = "shutterCorner")
    val innerColor by animateColorAsState(
        targetValue = when {
            !shutterEnabled -> CameraMutedWhite.copy(alpha = 0.4f)
            isCapturing && isContinuousMode -> CameraRecordingRed
            isContinuousMode -> CameraAmber
            else -> CameraWhite
        },
        label = "shutterColor"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(CameraCharcoal)
                .border(1.5.dp, CameraOutline, CircleShape)
                .clickable(onClick = onGalleryClick),
            contentAlignment = Alignment.Center
        ) {
            if (latestThumb != null) {
                Image(
                    bitmap = latestThumb.asImageBitmap(),
                    contentDescription = "Open gallery",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text("GAL", style = MaterialTheme.typography.labelSmall, color = CameraMutedWhite)
            }
        }

        Box(
            modifier = Modifier
                .size(78.dp)
                .clip(CircleShape)
                .border(3.5.dp, if (isDraining) CameraAmber else CameraWhite, CircleShape)
                .clickable(enabled = shutterEnabled && !isDraining, onClick = onShutterClick),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(innerSize)
                    .clip(RoundedCornerShape(innerCorner))
                    .background(innerColor)
            )
        }

        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(CameraCharcoal)
                .border(1.5.dp, CameraOutline, CircleShape)
                .clickable(onClick = onAdvancedClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Info, contentDescription = "Advanced controls", tint = CameraWhite, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun MeteorAdvancedSheetContent(
    preferences: CameraPreferences,
    onPreferencesChange: (CameraPreferences) -> Unit,
    cameraIds: List<String>,
    profile: MeteorCameraProfile?,
    outputSizes: List<String>,
    metrics: MeteorMetrics,
    active: Boolean,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Meteor Controls & Telemetry", style = MaterialTheme.typography.titleLarge, color = CameraWhite)
            TextButton(onClick = onClose) { Text("Done", color = CameraAmber) }
        }

        Text("Camera", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cameraIds.forEach { id ->
                FilterChip(
                    selected = preferences.cameraId == id,
                    enabled = !active,
                    onClick = { onPreferencesChange(preferences.copy(cameraId = id, selectedResolutionLabel = "")) },
                    label = { Text(friendlyCameraName(id)) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                )
            }
        }

        Text("Output Format", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MeteorFormat.entries.forEach { fmt ->
                FilterChip(
                    selected = preferences.meteorFormat == fmt,
                    enabled = !active,
                    onClick = { onPreferencesChange(preferences.copy(meteorFormat = fmt, selectedResolutionLabel = "")) },
                    label = { Text(if (fmt == MeteorFormat.JPEG) "JPEG" else "YUV_420_888") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                )
            }
        }

        if (preferences.meteorFormat == MeteorFormat.JPEG) {
            Text("JPEG Quality", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(100 to "100 · Highest", 95 to "95 · Smaller").forEach { (q, label) ->
                    FilterChip(
                        selected = preferences.jpegQuality == q,
                        enabled = !active,
                        onClick = { onPreferencesChange(preferences.copy(jpegQuality = q)) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                    )
                }
            }
        }

        Text("Resolution", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            outputSizes.take(6).forEach { label ->
                val isSelected = preferences.selectedResolutionLabel == label || (preferences.selectedResolutionLabel.isBlank() && label == outputSizes.firstOrNull())
                FilterChip(
                    selected = isSelected,
                    enabled = !active,
                    onClick = { onPreferencesChange(preferences.copy(selectedResolutionLabel = label)) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                )
            }
        }

        if (!profile?.noiseReductionModes.isNullOrEmpty()) {
            Text("Noise Reduction", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = preferences.noiseReductionMode == null,
                    enabled = !active,
                    onClick = { onPreferencesChange(preferences.copy(noiseReductionMode = null)) },
                    label = { Text("Default") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                )
                profile?.noiseReductionModes.orEmpty().take(4).forEach { mode ->
                    FilterChip(
                        selected = preferences.noiseReductionMode == mode,
                        enabled = !active,
                        onClick = { onPreferencesChange(preferences.copy(noiseReductionMode = mode)) },
                        label = { Text(noiseShortLabel(mode)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                    )
                }
            }
        }

        Text("Performance Statistics", style = MaterialTheme.typography.labelLarge, color = CameraAmber)
        Text(
            "Repeating requests: ${metrics.repeatingRequestsSubmitted} · Started: ${metrics.captureStarted} · Saved: ${metrics.framesSaved} · Dropped: ${metrics.droppedFrames}",
            style = MaterialTheme.typography.bodySmall,
            color = CameraWhite
        )
        Text(
            "Latencies (ms) · Request ${fmtDouble(metrics.averageRequestLatencyMs)} · Delivery ${fmtDouble(metrics.averageImageDeliveryLatencyMs)} · Save ${fmtDouble(metrics.averageSaveLatencyMs)}",
            style = MaterialTheme.typography.bodySmall,
            color = CameraMutedWhite
        )
        Text(
            "Queue limit ${metrics.controlledFrameBufferLimit} · Reader max ${metrics.imageReaderMaxImages} · Peak queue ${metrics.peakQueueDepth} · Drain timeouts ${metrics.drainTimeouts}",
            style = MaterialTheme.typography.bodySmall,
            color = CameraMutedWhite
        )
        if (profile?.manualSensorSupported != true) {
            Text(
                "Manual shutter/ISO is not exposed by this device's Camera2 API (LIMITED hardware, no MANUAL_SENSOR). Captures use Auto Exposure; no synthetic frame stacking is used.",
                style = MaterialTheme.typography.bodySmall,
                color = CameraMutedWhite
            )
        }
    }
}

@Composable
private fun PerformanceAdvancedSheetContent(
    preferences: CameraPreferences,
    onPreferencesChange: (CameraPreferences) -> Unit,
    selectedMode: CaptureMode,
    cameraIds: List<String>,
    characteristics: CameraPerformanceCharacteristics?,
    afMode: Int,
    onAfModeChange: (Int) -> Unit,
    compensation: Float,
    onCompensationChange: (Float) -> Unit,
    aeLock: Boolean,
    onAeLockChange: (Boolean) -> Unit,
    active: Boolean,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${selectedMode.label} Controls", style = MaterialTheme.typography.titleLarge, color = CameraWhite)
            TextButton(onClick = onClose) { Text("Done", color = CameraAmber) }
        }

        Text("Camera", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cameraIds.forEach { id ->
                FilterChip(
                    selected = preferences.cameraId == id,
                    enabled = !active,
                    onClick = { onPreferencesChange(preferences.copy(cameraId = id)) },
                    label = { Text(friendlyCameraName(id)) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                )
            }
        }

        if (selectedMode == CaptureMode.INTERVAL) {
            Text("Interval Plan", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                SheetNumberField("Interval (s)", preferences.intervalSeconds, { onPreferencesChange(preferences.copy(intervalSeconds = it)) }, Modifier.weight(1f))
                SheetNumberField("Photos", preferences.totalPhotos, { onPreferencesChange(preferences.copy(totalPhotos = it)) }, Modifier.weight(1f))
                SheetNumberField("Duration (s)", preferences.durationSeconds, { onPreferencesChange(preferences.copy(durationSeconds = it)) }, Modifier.weight(1f))
            }
        }

        if (selectedMode == CaptureMode.BURST || selectedMode == CaptureMode.INTERVAL) {
            Text("Burst Count", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = preferences.burstCount == 1,
                    enabled = !active,
                    onClick = { onPreferencesChange(preferences.copy(burstCount = 1)) },
                    label = { Text("Single") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                )
                FilterChip(
                    selected = preferences.burstCount == 5,
                    enabled = !active && characteristics?.burstSupported == true,
                    onClick = { onPreferencesChange(preferences.copy(burstCount = 5)) },
                    label = { Text("×5 Burst") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                )
            }
        }

        if (!characteristics?.autofocusModes.isNullOrEmpty()) {
            Text("Focus Mode", style = MaterialTheme.typography.labelLarge, color = CameraMutedWhite)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                characteristics?.autofocusModes.orEmpty().take(4).forEach { mode ->
                    FilterChip(
                        selected = afMode == mode,
                        onClick = { onAfModeChange(mode) },
                        label = { Text(afShortLabel(mode)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                    )
                }
            }
        }

        val range = characteristics?.compensationRange
        val stepEv = characteristics?.compensationStepEv ?: 0f
        if (range != null) {
            Text(
                "Exposure Compensation: ${String.format(Locale.US, "%+.1f EV", compensation * stepEv)}",
                style = MaterialTheme.typography.labelLarge,
                color = CameraMutedWhite
            )
            Slider(
                value = compensation,
                onValueChange = onCompensationChange,
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = (range.last - range.first - 1).coerceAtLeast(0),
                colors = SliderDefaults.colors(thumbColor = CameraAmber, activeTrackColor = CameraAmber)
            )
        }

        if (characteristics?.aeLockAvailable == true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = aeLock, onCheckedChange = onAeLockChange)
                Text("AE Lock", color = CameraWhite)
            }
        }
    }
}

@Composable
private fun SheetNumberField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(6)) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = modifier
    )
}

private fun friendlyCameraName(cameraId: String): String = when (cameraId) {
    "0" -> "Cam 0 · Main"
    "2" -> "Cam 2 · Secondary"
    else -> "Cam $cameraId"
}

private fun statusLabelShort(state: String): String = when (state) {
    "READY" -> "READY"
    "OPENING" -> "OPENING"
    "STARTING_PREVIEW" -> "STARTING"
    "STOPPED" -> "SAVED"
    "STOPPED_WITH_ERRORS" -> "ERRORS"
    else -> state
}

private fun formatExposureMs(ns: Long): String =
    if (ns >= 1_000_000_000L) String.format(Locale.US, "%.2fs", ns / 1_000_000_000.0)
    else String.format(Locale.US, "%.1fms", ns / 1_000_000.0)

private fun formatElapsedMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%02d:%02d".format(Locale.US, totalSec / 60L, totalSec % 60L)
}

private fun fmtDouble(value: Double?): String = value?.let { String.format(Locale.US, "%.1f", it) } ?: "—"

private fun formatCompactBytes(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) String.format(Locale.US, "%.1f GB", gb)
    else String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0))
}

private fun afShortLabel(mode: Int): String = when (mode) {
    CaptureRequest.CONTROL_AF_MODE_OFF -> "FIXED"
    CaptureRequest.CONTROL_AF_MODE_AUTO -> "AF"
    CaptureRequest.CONTROL_AF_MODE_MACRO -> "MACRO"
    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO -> "AF-V"
    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE -> "AF-C"
    CaptureRequest.CONTROL_AF_MODE_EDOF -> "EDOF"
    else -> "AF"
}

private fun noiseShortLabel(mode: Int): String = when (mode) {
    0 -> "Off"
    1 -> "Fast"
    2 -> "HQ"
    3 -> "Minimal"
    4 -> "ZSL"
    else -> "M$mode"
}

private fun thermalName(status: Int): String = when (status) {
    0 -> "None"; 1 -> "Light"; 2 -> "Moderate"; 3 -> "Severe"; 4 -> "Critical"; else -> "$status"
}

private fun availableStorageBytes(context: android.content.Context): Long =
    runCatching {
        StatFs(context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath).availableBytes
    }.getOrDefault(0L)
