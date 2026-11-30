package com.gireesh.camviewsplit.ui.components.viewer

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.gireesh.camviewsplit.model.LocalVideoItem
import com.gireesh.camviewsplit.model.VideoSectionState

@Composable
fun BottomVideoViewer(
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
    contentScaleMode: com.gireesh.camviewsplit.model.ContentScaleMode = com.gireesh.camviewsplit.model.ContentScaleMode.FILL,
    onContentScaleModeChange: (com.gireesh.camviewsplit.model.ContentScaleMode) -> Unit = {},
    isMuted: Boolean = false,
    onMuteChange: (Boolean) -> Unit = {},
    sectionState: VideoSectionState = VideoSectionState(),
    onStateChange: (VideoSectionState) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri: Uri? ->
            if (uri != null) {
                try {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {
                    // Some providers grant access only for the current app session.
                }
                onLocalVideoListChange(listOf(LocalVideoItem(uri = uri, displayName = resolveVideoName(context, uri))))
                onLocalIndexChange(0)
            }
        }
    )
    Box(modifier = modifier.fillMaxSize()) {
        LocalVideoPlayer(
            videoList = localVideoList.take(1),
            currentIndex = 0,
            isFullScreen = false,
            isRecording = isRecording,
            contentScaleMode = contentScaleMode,
            onContentScaleModeChange = onContentScaleModeChange,
            isMuted = isMuted,
            onMuteChange = onMuteChange,
            onIndexChanged = {},
            onSelectVideosClick = { if (!isRecording) picker.launch(arrayOf("video/*")) },
            onRemoveVideoClick = {},
            onClearSelectionClick = {},
            onToggleFullScreenClick = {},
            sectionState = sectionState,
            onStateChange = onStateChange,
            modifier = Modifier.fillMaxSize()
        )
    }
}

private fun resolveVideoName(context: android.content.Context, uri: Uri): String {
    val resolvedName: String? = try {
        context.contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else {
                null
            }
        }
    } catch (_: Exception) {
        null
    }
    return resolvedName?.takeIf { it.isNotBlank() } ?: "Phone video"
}
