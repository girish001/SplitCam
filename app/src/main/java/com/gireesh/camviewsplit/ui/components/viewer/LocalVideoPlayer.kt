package com.gireesh.camviewsplit.ui.components.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.gireesh.camviewsplit.model.ContentScaleMode
import com.gireesh.camviewsplit.model.LocalVideoItem
import com.gireesh.camviewsplit.model.VideoSectionState
import com.gireesh.camviewsplit.ui.components.createSplitCamPlayer
import com.gireesh.camviewsplit.ui.theme.CyanPrimary
import com.gireesh.camviewsplit.util.CompositionTransformEngine
import com.gireesh.camviewsplit.util.SourceVideoDimensions

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun LocalVideoPlayer(
    videoList: List<LocalVideoItem>,
    currentIndex: Int,
    isFullScreen: Boolean,
    isRecording: Boolean,
    contentScaleMode: ContentScaleMode = ContentScaleMode.FILL,
    onContentScaleModeChange: (ContentScaleMode) -> Unit = {},
    isMuted: Boolean = false,
    onMuteChange: (Boolean) -> Unit = {},
    onIndexChanged: (Int) -> Unit = {},
    onSelectVideosClick: () -> Unit,
    onRemoveVideoClick: (Int) -> Unit = {},
    onClearSelectionClick: () -> Unit = {},
    onToggleFullScreenClick: () -> Unit = {},
    sectionState: VideoSectionState = VideoSectionState(),
    onStateChange: (VideoSectionState) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentVideo = videoList.getOrNull(currentIndex)
    val uri = currentVideo?.uri
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var videoDimensions by remember(uri) { mutableStateOf(SourceVideoDimensions(isValid = false)) }

    val exoPlayer = remember(uri) {
        if (uri == null) null else createSplitCamPlayer(context).apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (isMuted || isRecording) 0f else 1f
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
    }

    LaunchedEffect(uri) {
        videoDimensions = if (uri != null) CompositionTransformEngine.retrieveMediaDimensionsAsync(context, uri)
        else SourceVideoDimensions(isValid = false)
    }

    // The lower source must remain in motion while CameraX records the upper source.
    LaunchedEffect(exoPlayer, isRecording, isMuted) {
        exoPlayer?.let { player ->
            player.volume = if (isRecording || isMuted) 0f else 1f
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            // Start the lower clip from its first frame when recording begins so
            // the exported composition (which also starts at zero) stays in sync.
            if (isRecording) player.seekTo(0L)
            player.playWhenReady = true
            player.play()
        }
    }

    val latestPlaybackIntent by rememberUpdatedState(true)
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> exoPlayer?.pause()
                Lifecycle.Event.ON_RESUME -> if (latestPlaybackIntent) exoPlayer?.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val latestState by rememberUpdatedState(sectionState)
    val latestOnStateChange by rememberUpdatedState(onStateChange)

    if (currentVideo == null || exoPlayer == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(enabled = !isRecording) { onSelectVideosClick() },
            contentAlignment = Alignment.Center
        ) {
            Text("Tap to load a video from this phone", color = Color.White)
        }
    } else {
        val transform = remember(sectionState, videoDimensions, viewportSize) {
            CompositionTransformEngine.calculateTransform(
                sectionState = sectionState,
                sourceDimensions = if (videoDimensions.isValid) videoDimensions else SourceVideoDimensions(1080, 1920, 0),
                viewportWidthPx = viewportSize.width.toFloat().coerceAtLeast(1f),
                viewportHeightPx = viewportSize.height.toFloat().coerceAtLeast(1f)
            )
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { viewportSize = it }
                .pointerInput(isRecording, viewportSize) {
                    if (!isRecording) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val state = latestState
                            val newZoom = (state.zoomScale * zoom).coerceIn(1f, 5f)
                            val width = viewportSize.width.coerceAtLeast(1).toFloat()
                            val height = viewportSize.height.coerceAtLeast(1).toFloat()
                            latestOnStateChange(
                                state.copy(
                                    zoomScale = newZoom,
                                    panOffset = Offset(
                                        (state.panOffset.x + pan.x / width).coerceIn(-1.5f, 1.5f),
                                        (state.panOffset.y + pan.y / height).coerceIn(-1.5f, 1.5f)
                                    )
                                )
                            )
                        }
                    }
                }
                .pointerInput(isRecording, uri) {
                    if (!isRecording) {
                        detectTapGestures(
                            onDoubleTap = {
                                latestOnStateChange(latestState.copy(zoomScale = 1f, panOffset = Offset.Zero))
                            }
                        )
                    }
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = if (sectionState.contentScaleMode == ContentScaleMode.FILL) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                    view.resizeMode = if (sectionState.contentScaleMode == ContentScaleMode.FILL) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else AspectRatioFrameLayout.RESIZE_MODE_FIT
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = transform.scaleX,
                        scaleY = transform.scaleY,
                        translationX = transform.composePanX,
                        translationY = transform.composePanY
                    )
            )

            // Circular photo/video picker button in bottom-left corner of bottom video section
            AnimatedVisibility(
                visible = !isRecording,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 16.dp)
            ) {
                IconButton(
                    onClick = { onSelectVideosClick() },
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                        .border(1.dp, CyanPrimary, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = "Select Local Video",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
