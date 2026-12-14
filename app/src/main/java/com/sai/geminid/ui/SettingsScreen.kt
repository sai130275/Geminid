package com.sai.geminid.ui

import android.os.Build
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sai.geminid.camera.MeteorFormat
import com.sai.geminid.ui.theme.CameraAmber
import com.sai.geminid.ui.theme.CameraBlack
import com.sai.geminid.ui.theme.CameraCharcoal
import com.sai.geminid.ui.theme.CameraMutedWhite
import com.sai.geminid.ui.theme.CameraOutline
import com.sai.geminid.ui.theme.CameraWhite
import java.util.Locale

@Composable
fun SettingsScreen(
    preferences: CameraPreferences,
    onPreferencesChange: (CameraPreferences) -> Unit,
    onBack: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenPerformanceComparison: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val freeBytes = remember(context) {
        runCatching {
            StatFs(context.getExternalFilesDir(null)?.absolutePath ?: context.filesDir.absolutePath).availableBytes
        }.getOrDefault(0L)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CameraBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to camera", tint = CameraWhite)
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = CameraWhite
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SettingsSection("Camera Preferences") {
                Text("Active Camera", style = MaterialTheme.typography.bodyMedium, color = CameraWhite)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("0" to "Cam 0 · Main", "2" to "Cam 2 · Secondary").forEach { (id, label) ->
                        FilterChip(
                            selected = preferences.cameraId == id,
                            onClick = { onPreferencesChange(preferences.copy(cameraId = id, selectedResolutionLabel = "")) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                        )
                    }
                }
            }

            SettingsSection("Capture Preferences") {
                Text("Meteor Output Format", style = MaterialTheme.typography.bodyMedium, color = CameraWhite)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MeteorFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = preferences.meteorFormat == fmt,
                            onClick = { onPreferencesChange(preferences.copy(meteorFormat = fmt, selectedResolutionLabel = "")) },
                            label = { Text(if (fmt == MeteorFormat.JPEG) "JPEG" else "YUV_420_888") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                        )
                    }
                }

                if (preferences.meteorFormat == MeteorFormat.JPEG) {
                    Text("JPEG Quality", style = MaterialTheme.typography.bodyMedium, color = CameraWhite)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(100 to "100 · Highest", 95 to "95 · Smaller").forEach { (q, label) ->
                            FilterChip(
                                selected = preferences.jpegQuality == q,
                                onClick = { onPreferencesChange(preferences.copy(jpegQuality = q)) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = CameraAmber, selectedLabelColor = CameraBlack)
                            )
                        }
                    }
                }

                Text(
                    "Interval defaults: every ${preferences.intervalSeconds}s · ${preferences.totalPhotos} photos · ${preferences.durationSeconds}s total",
                    style = MaterialTheme.typography.bodySmall,
                    color = CameraMutedWhite
                )
            }

            SettingsSection("Storage Information") {
                SettingsKeyValue("Available Storage", formatStorage(freeBytes))
                SettingsKeyValue("Meteor Originals", "Documents/GeminidMeteor")
                SettingsKeyValue("Interval & Photo Originals", "Documents/GeminidTests")
                Text(
                    "Originals are saved byte-for-byte without downscaling, stacking, or silent deletion.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CameraMutedWhite
                )
            }

            SettingsSection("Metadata Options") {
                SettingsKeyValue("JSON Sidecars", "Enabled (1:1 per frame)")
                Text(
                    "Each frame records camera ID, sensor timestamp, actual exposure/ISO, AF/AE state, dimensions, sequence, and timing telemetry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CameraMutedWhite
                )
            }

            SettingsSection("App & Diagnostics") {
                SettingsKeyValue("Application", "Geminid")
                SettingsKeyValue("Device", "${Build.MANUFACTURER} ${Build.MODEL}")
                HorizontalDivider(color = CameraOutline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenCapabilities)
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Camera2 Capabilities & Probes", style = MaterialTheme.typography.bodyMedium, color = CameraWhite)
                        Text("Inspect hardware level, ISO/exposure ranges, and run probes", style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
                    }
                    Text("Open", style = MaterialTheme.typography.labelLarge, color = CameraAmber)
                }
                HorizontalDivider(color = CameraOutline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenPerformanceComparison)
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("ID 0 vs ID 2 Comparison", style = MaterialTheme.typography.bodyMedium, color = CameraWhite)
                        Text("Side-by-side Camera2 test module", style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
                    }
                    Text("Open", style = MaterialTheme.typography.labelLarge, color = CameraAmber)
                }
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Surface(
        color = CameraCharcoal,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = CameraAmber)
            content()
        }
    }
}

@Composable
private fun SettingsKeyValue(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = CameraMutedWhite)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = CameraWhite, fontWeight = FontWeight.Medium)
    }
}

private fun formatStorage(bytes: Long): String {
    if (bytes <= 0L) return "Unavailable"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) String.format(Locale.US, "%.2f GB", gb)
    else String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}
