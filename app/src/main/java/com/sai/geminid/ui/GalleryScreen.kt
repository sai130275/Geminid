package com.sai.geminid.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sai.geminid.camera.CaptureSessionHistory
import com.sai.geminid.ui.theme.CameraAmber
import com.sai.geminid.ui.theme.CameraBlack
import com.sai.geminid.ui.theme.CameraCharcoal
import com.sai.geminid.ui.theme.CameraMutedWhite
import com.sai.geminid.ui.theme.CameraOutline
import com.sai.geminid.ui.theme.CameraSurfaceVariant
import com.sai.geminid.ui.theme.CameraWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GalleryPhotoItem(
    val uri: Uri,
    val displayName: String,
    val relativePath: String,
    val dateAddedSec: Long,
    val sizeBytes: Long,
    val sourceLabel: String,
    val sidecarUri: Uri?
)

data class GallerySidecarMetadata(
    val cameraId: String?,
    val timestamp: String?,
    val iso: String?,
    val exposureMs: String?,
    val dimensions: String?,
    val sequence: String?,
    val sessionId: String?,
    val jpegQuality: String?,
    val rawFields: List<Pair<String, String>>
)

@Composable
fun GalleryScreen(
    sessionHistory: List<CaptureSessionHistory>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var photos by remember { mutableStateOf<List<GalleryPhotoItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableStateOf(0) } // 0 = Photos, 1 = Sessions
    var selectedPhoto by remember { mutableStateOf<GalleryPhotoItem?>(null) }

    LaunchedEffect(Unit) {
        loading = true
        photos = withContext(Dispatchers.IO) { queryCapturedPhotos(context) }
        loading = false
    }

    if (selectedPhoto != null) {
        FullScreenPhotoViewer(
            item = selectedPhoto!!,
            onClose = { selectedPhoto = null },
            modifier = modifier
        )
        return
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
                text = "Gallery",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = CameraWhite,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${photos.size} originals",
                style = MaterialTheme.typography.bodySmall,
                color = CameraMutedWhite,
                modifier = Modifier.padding(end = 12.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                label = { Text("Photos (${photos.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CameraAmber,
                    selectedLabelColor = CameraBlack,
                    containerColor = CameraCharcoal,
                    labelColor = CameraWhite
                )
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                label = { Text("Interval Sessions (${sessionHistory.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CameraAmber,
                    selectedLabelColor = CameraBlack,
                    containerColor = CameraCharcoal,
                    labelColor = CameraWhite
                )
            )
        }

        if (selectedTab == 0) {
            when {
                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = CameraAmber)
                    }
                }
                photos.isEmpty() -> {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("No captured originals yet", style = MaterialTheme.typography.titleMedium, color = CameraWhite)
                            Text(
                                "Originals and JSON sidecars saved under Documents/GeminidMeteor and Documents/GeminidTests appear here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = CameraMutedWhite
                            )
                        }
                    }
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(photos, key = { it.uri.toString() }) { item ->
                            GalleryThumbnailCell(item = item, onClick = { selectedPhoto = item })
                        }
                    }
                }
            }
        } else {
            if (sessionHistory.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("No interval capture sessions recorded yet.", color = CameraMutedWhite)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(sessionHistory, key = { it.sessionId }) { session ->
                        SessionRow(session)
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryThumbnailCell(item: GalleryPhotoItem, onClick: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) { decodeSampledBitmap(context, item.uri, 320) }
    }
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(CameraCharcoal)
            .clickable(onClick = onClick)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Surface(
            color = Color.Black.copy(alpha = 0.65f),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(4.dp)
        ) {
            Text(
                text = item.sourceLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (item.sourceLabel == "Meteor") CameraAmber else CameraWhite,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun FullScreenPhotoViewer(
    item: GalleryPhotoItem,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showMetadata by remember { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) { decodeSampledBitmap(context, item.uri, 1920) }
    }
    val sidecar by produceState<GallerySidecarMetadata?>(initialValue = null, item.sidecarUri) {
        value = item.sidecarUri?.let { uri -> withContext(Dispatchers.IO) { readSidecarMetadata(context, uri) } }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CameraBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = item.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { showMetadata = !showMetadata }
            )
        } else {
            CircularProgressIndicator(color = CameraAmber, modifier = Modifier.align(Alignment.Center))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close viewer", tint = CameraWhite)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = CameraWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.sourceLabel} · ${formatEpochSec(item.dateAddedSec)} · ${formatSizeKb(item.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CameraMutedWhite
                )
            }
            TextButton(onClick = {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(item.uri, "image/jpeg")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(intent)
                }
            }) {
                Text("Open", color = CameraAmber)
            }
            IconButton(onClick = { showMetadata = !showMetadata }) {
                Icon(Icons.Outlined.Info, contentDescription = "Image metadata", tint = if (showMetadata) CameraAmber else CameraWhite)
            }
        }

        if (showMetadata) {
            Surface(
                color = CameraCharcoal.copy(alpha = 0.94f),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .border(1.dp, CameraOutline, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Original Image Metadata", style = MaterialTheme.typography.titleMedium, color = CameraWhite)
                    Text("Path: ${item.relativePath}${item.displayName}", style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
                    Text("URI: ${item.uri}", style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
                    if (sidecar != null) {
                        Spacer(Modifier.height(4.dp))
                        sidecar!!.rawFields.forEach { (key, value) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(key, style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
                                Text(value, style = MaterialTheme.typography.bodySmall, color = CameraWhite, fontWeight = FontWeight.Medium)
                            }
                        }
                    } else {
                        Text("No matching JSON sidecar found.", style = MaterialTheme.typography.bodySmall, color = CameraMutedWhite)
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(session: CaptureSessionHistory) {
    Surface(
        color = CameraSurfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "Camera ${session.cameraId} · ${session.status}",
                    style = MaterialTheme.typography.titleSmall,
                    color = CameraWhite
                )
                Text(
                    "${session.savedPhotos}/${session.totalPhotos} saved",
                    style = MaterialTheme.typography.labelMedium,
                    color = CameraAmber
                )
            }
            Text(
                "Interval ${session.intervalMs / 1000.0}s · duration ${session.durationMs / 1000}s · burst ×${session.burstSize}",
                style = MaterialTheme.typography.bodySmall,
                color = CameraMutedWhite
            )
            Text(
                "Session ${session.sessionId.take(8)} · started ${session.startedAt}",
                style = MaterialTheme.typography.bodySmall,
                color = CameraMutedWhite
            )
            session.errors.lastOrNull()?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

suspend fun loadLatestGalleryThumbnail(context: Context): Bitmap? = withContext(Dispatchers.IO) {
    val latest = queryCapturedPhotos(context, limit = 1).firstOrNull() ?: return@withContext null
    decodeSampledBitmap(context, latest.uri, 160)
}

private fun queryCapturedPhotos(context: Context, limit: Int = 200): List<GalleryPhotoItem> {
    val collection = MediaStore.Files.getContentUri("external")
    val projection = mutableListOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_ADDED,
        MediaStore.MediaColumns.SIZE
    ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.MediaColumns.RELATIVE_PATH)
        }
    }.toTypedArray()

    val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"
    val jpegs = mutableListOf<GalleryPhotoItem>()
    val sidecarsByBase = HashMap<String, Uri>()

    runCatching {
        context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else -1

            while (cursor.moveToNext()) {
                val relPath = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                val isMeteor = relPath.contains("GeminidMeteor")
                val isTests = relPath.contains("GeminidTests")
                if (!isMeteor && !isTests) continue

                val name = cursor.getString(nameCol).orEmpty()
                val id = cursor.getLong(idCol)
                val uri = ContentUris.withAppendedId(collection, id)
                val baseKey = "$relPath|${name.substringBeforeLast('.')}"
                if (name.endsWith(".json", ignoreCase = true)) {
                    sidecarsByBase[baseKey] = uri
                } else if (name.endsWith(".jpg", ignoreCase = true) || name.endsWith(".jpeg", ignoreCase = true)) {
                    if (jpegs.size < limit) {
                        jpegs.add(
                            GalleryPhotoItem(
                                uri = uri,
                                displayName = name,
                                relativePath = relPath,
                                dateAddedSec = cursor.getLong(dateCol),
                                sizeBytes = cursor.getLong(sizeCol),
                                sourceLabel = if (isMeteor) "Meteor" else "Capture",
                                sidecarUri = null
                            )
                        )
                    }
                }
            }
        }
    }

    return jpegs.map { item ->
        val baseKey = "${item.relativePath}|${item.displayName.substringBeforeLast('.')}"
        item.copy(sidecarUri = sidecarsByBase[baseKey])
    }
}

private fun decodeSampledBitmap(context: Context, uri: Uri, maxDimPx: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sampleSize = 1
    val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
    while (maxSide / sampleSize > maxDimPx) sampleSize *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}.getOrNull()

private fun readSidecarMetadata(context: Context, uri: Uri): GallerySidecarMetadata? = runCatching {
    val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return@runCatching null
    val json = JSONObject(text)
    val fields = mutableListOf<Pair<String, String>>()
    val keys = json.keys()
    while (keys.hasNext()) {
        val k = keys.next()
        val v = json.opt(k)?.takeIf { it != JSONObject.NULL }?.toString() ?: continue
        fields.add(k to v)
    }
    GallerySidecarMetadata(
        cameraId = json.optString("cameraId").ifBlank { null },
        timestamp = json.optString("captureTimestamp").ifBlank { null },
        iso = json.opt("actualSensitivityIso")?.takeIf { it != JSONObject.NULL }?.toString(),
        exposureMs = json.opt("actualExposureTimeNs")?.takeIf { it != JSONObject.NULL }?.toString()?.toLongOrNull()
            ?.let { String.format(Locale.US, "%.2f ms", it / 1_000_000.0) },
        dimensions = if (json.has("imageWidth") && json.has("imageHeight")) "${json.optInt("imageWidth")}×${json.optInt("imageHeight")}" else null,
        sequence = json.opt("frameSequence")?.takeIf { it != JSONObject.NULL }?.toString(),
        sessionId = json.optString("sessionId").ifBlank { null },
        jpegQuality = json.opt("jpegQualityRequest")?.takeIf { it != JSONObject.NULL }?.toString(),
        rawFields = fields
    )
}.getOrNull()

private fun formatEpochSec(sec: Long): String = runCatching {
    SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(sec * 1000L))
}.getOrDefault("")

private fun formatSizeKb(bytes: Long): String =
    if (bytes >= 1024 * 1024) String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    else String.format(Locale.US, "%d KB", bytes / 1024L)
