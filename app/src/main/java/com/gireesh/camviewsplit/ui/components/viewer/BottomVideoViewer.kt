package com.gireesh.camviewsplit.ui.components.viewer

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gireesh.camviewsplit.model.BottomViewerSource
import com.gireesh.camviewsplit.model.LocalVideoItem
import com.gireesh.camviewsplit.ui.theme.DarkBorder
import com.gireesh.camviewsplit.ui.theme.DarkSurface

@Composable
fun BottomVideoViewer(
    activeSource: BottomViewerSource,
    onSourceChange: (BottomViewerSource) -> Unit,
    localVideoList: List<LocalVideoItem>,
    currentLocalIndex: Int,
    isFullScreen: Boolean,
    isRecording: Boolean = false,
    onLocalVideoListChange: (List<LocalVideoItem>) -> Unit,
    onLocalIndexChange: (Int) -> Unit,
    onToggleFullScreenClick: () -> Unit,
    splitRatio: Float = 0.5f,
    onSplitRatioChange: (Float) -> Unit = {},
    viewerWidthFraction: Float = 1.0f,
    onViewerWidthFractionChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Local Video Multi-Picker Launcher using OpenMultipleDocuments for persistent URI access
    val localVideoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        val accepted = mutableListOf<LocalVideoItem>()
                        var failed = 0
                        uris.forEach { uri ->
                            val fileName = resolveFileName(context, uri)
                            val hasPersistedGrant = try {
                                context.contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                                context.contentResolver.persistedUriPermissions.any {
                                    it.uri == uri && it.isReadPermission
                                }
                            } catch (_: Exception) {
                                false
                            }

                            if (hasPersistedGrant) {
                                accepted.add(LocalVideoItem(uri = uri, displayName = fileName))
                            } else {
                                // Some document providers do not offer persistable grants.
                                // Copy only those selections into app-private storage so the
                                // playlist remains playable after the picker activity closes.
                                val cacheDir = File(context.filesDir, "local_video_cache").apply { mkdirs() }
                                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                                val cachedFile = File(cacheDir, "local_${UUID.randomUUID()}_${safeName}")
                                val copied = try {
                                    context.contentResolver.openInputStream(uri)?.use { input ->
                                        FileOutputStream(cachedFile).use { output -> input.copyTo(output) }
                                    } ?: 0L
                                } catch (_: Exception) {
                                    0L
                                }
                                if (copied > 0L && cachedFile.exists()) {
                                    accepted.add(LocalVideoItem(uri = Uri.fromFile(cachedFile), displayName = fileName))
                                } else {
                                    cachedFile.delete()
                                    failed++
                                }
                            }
                        }
                        Pair(accepted, failed)
                    }

                    val newItems = result.first
                    val failedCount = result.second
                    val uniqueItems = newItems.filter { newItem ->
                        localVideoList.none { existing -> existing.uri == newItem.uri }
                    }

                    if (uniqueItems.isNotEmpty()) {
                        onLocalVideoListChange(localVideoList + uniqueItems)
                        if (localVideoList.isEmpty()) onLocalIndexChange(0)
                    }

                    val message = when {
                        uniqueItems.isNotEmpty() && failedCount > 0 ->
                            "Added ${uniqueItems.size} video(s); $failedCount could not be accessed."
                        uniqueItems.isNotEmpty() ->
                            "Added ${uniqueItems.size} video(s) to playlist."
                        failedCount > 0 ->
                            "Could not access $failedCount selected video(s). Try selecting them from the Files app."
                        newItems.isNotEmpty() ->
                            "Selected video(s) are already in the playlist."
                        else -> "No playable videos were selected."
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DarkSurface)
            .border(1.dp, DarkBorder, RoundedCornerShape(8.dp))
            .padding(4.dp)
    ) {
        // Source Platform Selector Tabs
        SocialPlatformSelector(
            selectedSource = activeSource,
            onSourceSelected = onSourceChange,
            modifier = Modifier.fillMaxWidth()
        )

        // Direct bottom-viewer size control. The value is the bottom section's
        // percentage; AdjustableSplitLayout stores the complementary top ratio.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Bottom " + ((1f - splitRatio) * 100f).toInt() + "%",
                color = com.gireesh.camviewsplit.ui.theme.TextPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = (1f - splitRatio).coerceIn(0.20f, 0.80f),
                onValueChange = { bottomRatio -> onSplitRatioChange(1f - bottomRatio) },
                valueRange = 0.20f..0.80f,
                enabled = !isRecording,
                modifier = Modifier.weight(1f).height(28.dp)
            )
            Text(
                text = "Top " + (splitRatio * 100f).toInt() + "%",
                color = com.gireesh.camviewsplit.ui.theme.TextSecondary,
                fontSize = 10.sp
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Viewer width " + (viewerWidthFraction * 100f).toInt() + "%",
                color = com.gireesh.camviewsplit.ui.theme.TextPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Slider(
                value = viewerWidthFraction.coerceIn(0.40f, 1.0f),
                onValueChange = onViewerWidthFractionChange,
                valueRange = 0.40f..1.0f,
                enabled = !isRecording,
                modifier = Modifier.weight(1f).height(28.dp)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Main Viewer Display (Social WebView vs Local Video Player)
        when (activeSource) {
            BottomViewerSource.INSTAGRAM,
            BottomViewerSource.FACEBOOK,
            BottomViewerSource.YOUTUBE -> {
                SocialWebView(
                    source = activeSource,
                    isFullScreen = isFullScreen,
                    isRecording = isRecording,
                    onToggleFullScreenClick = onToggleFullScreenClick,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
            BottomViewerSource.LOCAL_STORAGE -> {
                LocalVideoPlayer(
                    videoList = localVideoList,
                    currentIndex = currentLocalIndex,
                    isFullScreen = isFullScreen,
                    isRecording = isRecording,
                    onIndexChanged = onLocalIndexChange,
                    onSelectVideosClick = {
                        localVideoPickerLauncher.launch(arrayOf("video/*"))
                    },
                    onRemoveVideoClick = { removeIdx ->
                        val updated = localVideoList.toMutableList().apply { removeAt(removeIdx) }
                        onLocalVideoListChange(updated)
                        if (currentLocalIndex >= updated.size) {
                            onLocalIndexChange((updated.size - 1).coerceAtLeast(0))
                        }
                    },
                    onClearSelectionClick = {
                        onLocalVideoListChange(emptyList())
                        onLocalIndexChange(0)
                        Toast.makeText(context, "Cleared local video playlist", Toast.LENGTH_SHORT).show()
                    },
                    onToggleFullScreenClick = onToggleFullScreenClick,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        }
    }
}

private fun resolveFileName(context: android.content.Context, uri: Uri): String {
    var name = "Local_Video_${System.currentTimeMillis()}.mp4"
    try {
        val cursor = context.contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(android.provider.MediaStore.MediaColumns.DISPLAY_NAME)
                if (idx != -1) {
                    val displayName = it.getString(idx)
                    if (!displayName.isNullOrBlank()) name = displayName
                }
            }
        }
    } catch (_: Exception) {}
    return name
}
