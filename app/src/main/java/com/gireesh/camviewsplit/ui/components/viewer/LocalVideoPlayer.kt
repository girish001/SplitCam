package com.gireesh.camviewsplit.ui.components.viewer

import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.gireesh.camviewsplit.model.ContentScaleMode
import com.gireesh.camviewsplit.model.LocalVideoItem
import com.gireesh.camviewsplit.model.VideoSectionState
import com.gireesh.camviewsplit.ui.components.createSplitCamPlayer
import com.gireesh.camviewsplit.ui.theme.CyanPrimary
import com.gireesh.camviewsplit.ui.theme.DarkBorder
import com.gireesh.camviewsplit.ui.theme.DarkSurface
import com.gireesh.camviewsplit.ui.theme.DarkSurfaceElevated
import com.gireesh.camviewsplit.ui.theme.RecRed
import com.gireesh.camviewsplit.ui.theme.TealAccent
import com.gireesh.camviewsplit.ui.theme.TextPrimary
import com.gireesh.camviewsplit.ui.theme.TextSecondary
import com.gireesh.camviewsplit.util.CompositionTransformEngine
import com.gireesh.camviewsplit.util.SourceVideoDimensions
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun LocalVideoPlayer(
    videoList: List<LocalVideoItem>,
    currentIndex: Int,
    isFullScreen: Boolean,
    isRecording: Boolean = false,
    contentScaleMode: ContentScaleMode = ContentScaleMode.FIT,
    onContentScaleModeChange: (ContentScaleMode) -> Unit = {},
    isMuted: Boolean = false,
    onMuteChange: (Boolean) -> Unit = {},
    onIndexChanged: (Int) -> Unit = {},
    onSelectVideosClick: () -> Unit = {},
    onRemoveVideoClick: (Int) -> Unit = {},
    onClearSelectionClick: () -> Unit = {},
    onToggleFullScreenClick: () -> Unit = {},
    sectionState: VideoSectionState = VideoSectionState(),
    onStateChange: (VideoSectionState) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentVideoList by rememberUpdatedState(videoList)
    val currentIdx by rememberUpdatedState(currentIndex)
    val currentIsRecording by rememberUpdatedState(isRecording)
    val currentOnIndexChanged by rememberUpdatedState(onIndexChanged)

    val currentVideo = videoList.getOrNull(currentIndex)

    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }

    var userPlaybackIntent by remember { mutableStateOf(true) }
    val currentUserPlaybackIntent by rememberUpdatedState(userPlaybackIntent)

    var volumeLevel by remember { mutableFloatStateOf(1f) }
    var previousVolumeBeforeRecording by remember { mutableFloatStateOf(1f) }

    var videoDimensions by remember { mutableStateOf(SourceVideoDimensions(isValid = false)) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    // Retrieve video metadata dimensions asynchronously
    LaunchedEffect(currentVideo?.uri) {
        val uri = currentVideo?.uri
        videoDimensions = if (uri != null) {
            CompositionTransformEngine.retrieveMediaDimensionsAsync(context, uri)
        } else {
            SourceVideoDimensions(isValid = false)
        }
    }

    // Audio Isolation & Mute Control
    LaunchedEffect(isRecording, isMuted) {
        exoPlayer?.let { player ->
            if (isRecording) {
                if (!isMuted && previousVolumeBeforeRecording == 1f && player.volume > 0f) {
                    previousVolumeBeforeRecording = player.volume
                }
                player.volume = 0f
                player.pause()
            } else {
                val restoreVol = if (isMuted) 0f else previousVolumeBeforeRecording
                player.volume = restoreVol
                if (currentUserPlaybackIntent) player.play() else player.pause()
            }
        }
    }

    var isAutoPlayNext by remember { mutableStateOf(true) }
    val currentAutoPlayNext by rememberUpdatedState(isAutoPlayNext)

    var currentPositionMs by remember { mutableLongStateOf(0L) }
    var totalDurationMs by remember { mutableLongStateOf(0L) }

    var playbackErrorMsg by remember { mutableStateOf<String?>(null) }
    var playbackErrorDetails by remember { mutableStateOf<String?>(null) }
    var retryCount by remember { mutableIntStateOf(0) }
    var showPlaylistDrawer by remember { mutableStateOf(false) }

    // App Lifecycle Management
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    exoPlayer?.playWhenReady = false
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (currentUserPlaybackIntent && !currentIsRecording) {
                        exoPlayer?.playWhenReady = true
                    } else {
                        exoPlayer?.playWhenReady = false
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // ExoPlayer Lifecycle and Event Management
    DisposableEffect(currentVideo, retryCount) {
        if (currentVideo != null) {
            playbackErrorMsg = null
            playbackErrorDetails = null

            val player = createSplitCamPlayer(context).apply {
                setMediaItem(MediaItem.fromUri(currentVideo.uri))
                volume = if (isMuted || isRecording) 0f else volumeLevel
                prepare()
                playWhenReady = currentUserPlaybackIntent

                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) {
                            totalDurationMs = duration.coerceAtLeast(0L)
                            playbackErrorMsg = null
                            playbackErrorDetails = null
                        } else if (state == Player.STATE_ENDED) {
                            if (currentIsRecording) {
                                seekTo(0L)
                                play()
                            } else if (currentAutoPlayNext && currentVideoList.isNotEmpty()) {
                                val nextIdx = (currentIdx + 1) % currentVideoList.size
                                currentOnIndexChanged(nextIdx)
                            }
                        }
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val causeMsg = error.cause?.localizedMessage ?: error.localizedMessage ?: "MediaCodecVideoRenderer error"
                        val codeName = error.errorCodeName
                        val code = error.errorCode

                        Log.e(
                            "LocalVideoPlayer",
                            "ExoPlayer error [Code: $code ($codeName)]: $causeMsg",
                            error
                        )

                        playbackErrorMsg = "Unplayable video format: $causeMsg"
                        playbackErrorDetails = "Code: $code ($codeName)\nCause: $causeMsg"
                    }
                })
            }
            exoPlayer = player
        } else {
            exoPlayer?.release()
            exoPlayer = null
        }

        onDispose {
            exoPlayer?.release()
            exoPlayer = null
        }
    }

    // Live position progress ticker
    LaunchedEffect(exoPlayer, isPlaying) {
        while (exoPlayer != null && isPlaying) {
            currentPositionMs = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
            delay(500)
        }
    }

    Column(modifier = modifier.fillMaxSize().background(DarkSurface)) {
        if (currentVideo == null) {
            // Clean placeholder when no video is selected
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DarkSurface)
                    .clickable { onSelectVideosClick() }
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .background(DarkSurfaceElevated, CircleShape)
                            .border(1.dp, CyanPrimary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "Select Video",
                            tint = CyanPrimary,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Tap to select a video from your phone",
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Text(
                        text = "Opens native Android system video picker directly",
                        color = CyanPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        } else {
            // Active Local Video Player Container with Finger Pinch-Zoom & Drag-Pan
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged { viewportSize = it }
                    .pointerInput(sectionState, isRecording) {
                        if (!isRecording) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newZoom = (sectionState.zoomScale * zoom).coerceIn(1.0f, 5.0f)

                                val vw = viewportSize.width.coerceAtLeast(1)
                                val vh = viewportSize.height.coerceAtLeast(1)

                                val panFracX = (sectionState.panOffset.x + pan.x / vw.toFloat()).coerceIn(-1.5f, 1.5f)
                                val panFracY = (sectionState.panOffset.y + pan.y / vh.toFloat()).coerceIn(-1.5f, 1.5f)

                                onStateChange(
                                    sectionState.copy(
                                        zoomScale = newZoom,
                                        panOffset = Offset(panFracX, panFracY)
                                    )
                                )
                            }
                        }
                    }
                    .pointerInput(sectionState, isRecording) {
                        if (!isRecording) {
                            detectTapGestures(
                                onDoubleTap = {
                                    onStateChange(
                                        sectionState.copy(
                                            zoomScale = 1.0f,
                                            panOffset = Offset.Zero
                                        )
                                    )
                                }
                            )
                        }
                    }
            ) {
                val transform = remember(sectionState, videoDimensions, viewportSize) {
                    CompositionTransformEngine.calculateTransform(
                        sectionState = sectionState,
                        sourceDimensions = if (videoDimensions.isValid) videoDimensions else SourceVideoDimensions(1080, 1920, 0),
                        viewportWidthPx = viewportSize.width.toFloat().coerceAtLeast(1f),
                        viewportHeightPx = viewportSize.height.toFloat().coerceAtLeast(1f)
                    )
                }

                if (playbackErrorMsg != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(DarkSurface)
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = Color.Red,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Playback Error",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = playbackErrorMsg!!,
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                        if (playbackErrorDetails != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = playbackErrorDetails!!,
                                color = Color.Gray,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    playbackErrorMsg = null
                                    playbackErrorDetails = null
                                    retryCount++
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CyanPrimary,
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Retry Playback", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }

                            Button(
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(currentVideo.uri, "video/*")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Play Video With"))
                                    } catch (_: Exception) {}
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TealAccent,
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("External Player", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = transform.scaleX,
                                scaleY = transform.scaleY,
                                translationX = transform.composePanX,
                                translationY = transform.composePanY
                            )
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = exoPlayer
                                    useController = false
                                    resizeMode = if (sectionState.contentScaleMode == ContentScaleMode.FILL) {
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    } else {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                }
                            },
                            update = { view ->
                                view.player = exoPlayer
                                view.resizeMode = if (sectionState.contentScaleMode == ContentScaleMode.FILL) {
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                } else {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Overlay Controls
                if (!isRecording) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Header Overlay
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DarkSurface.copy(alpha = 0.85f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = currentVideo.displayName,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Text(
                                    text = "Pinch to Zoom (${String.format("%.1f", sectionState.zoomScale)}x) • Double-tap to reset",
                                    color = TealAccent,
                                    fontSize = 10.sp
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onSelectVideosClick, modifier = Modifier.size(28.dp)) {
                                    Icon(imageVector = Icons.Default.FolderOpen, contentDescription = "Change Video", tint = CyanPrimary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = {
                                        val nextMode = if (sectionState.contentScaleMode == ContentScaleMode.FILL) ContentScaleMode.FIT else ContentScaleMode.FILL
                                        onStateChange(sectionState.copy(contentScaleMode = nextMode))
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.AspectRatio, contentDescription = "Fit/Fill Mode", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = {
                                        onStateChange(sectionState.resetAdjustments())
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Refresh, contentDescription = "Reset Zoom/Pan", tint = Color.LightGray, modifier = Modifier.size(16.dp))
                                }
                            }
                        }

                        // Footer Playback Controls
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DarkSurface.copy(alpha = 0.85f))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(formatMs(currentPositionMs), color = TextSecondary, fontSize = 10.sp)
                                Slider(
                                    value = if (totalDurationMs > 0) currentPositionMs.toFloat() / totalDurationMs.toFloat() else 0f,
                                    onValueChange = { frac ->
                                        val targetMs = (frac * totalDurationMs).toLong()
                                        exoPlayer?.seekTo(targetMs)
                                        currentPositionMs = targetMs
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = CyanPrimary,
                                        activeTrackColor = CyanPrimary,
                                        inactiveTrackColor = DarkBorder
                                    ),
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                                )
                                Text(formatMs(totalDurationMs), color = TextSecondary, fontSize = 10.sp)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            userPlaybackIntent = !userPlaybackIntent
                                            if (userPlaybackIntent) {
                                                exoPlayer?.play()
                                            } else {
                                                exoPlayer?.pause()
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = if (isPlaying) "Pause" else "Play",
                                            tint = CyanPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            val newMute = !isMuted
                                            onMuteChange(newMute)
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                            contentDescription = "Mute",
                                            tint = if (isMuted) RecRed else Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
