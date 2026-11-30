package com.gireesh.camviewsplit.ui.components

import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.gireesh.camviewsplit.model.ContentScaleMode
import com.gireesh.camviewsplit.model.VideoSectionState
import com.gireesh.camviewsplit.model.VideoSource
import com.gireesh.camviewsplit.ui.theme.CyanPrimary
import com.gireesh.camviewsplit.ui.theme.DarkSurface
import com.gireesh.camviewsplit.ui.theme.TextPrimary
import com.gireesh.camviewsplit.util.CompositionTransformEngine
import com.gireesh.camviewsplit.util.SectionTransformResult
import com.gireesh.camviewsplit.util.SourceVideoDimensions

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun InteractiveVideoViewport(
    title: String,
    state: VideoSectionState,
    previewView: PreviewView,
    isRecording: Boolean,
    hasCameraPermission: Boolean = true,
    onRequestCameraPermissionClick: (() -> Unit)? = null,
    onStateChange: (VideoSectionState) -> Unit,
    onSelectGalleryMediaClick: () -> Unit = {},
    onSwitchCameraClick: () -> Unit = {},
    onRemoveSourceClick: () -> Unit = {},
    onCameraZoomChange: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var galleryDimensions by remember { mutableStateOf(SourceVideoDimensions(isValid = false)) }

    LaunchedEffect(state.source) {
        val galleryUri = (state.source as? VideoSource.GalleryVideo)?.uri
        galleryDimensions = if (galleryUri != null) {
            CompositionTransformEngine.retrieveMediaDimensionsAsync(context, galleryUri)
        } else {
            SourceVideoDimensions(isValid = false)
        }
    }

    val isCameraSource = state.source is VideoSource.LiveCameraFront || state.source is VideoSource.LiveCameraRear
    val isGallerySource = state.source is VideoSource.GalleryVideo

    DisposableEffect(state.source) {
        if (state.source is VideoSource.GalleryVideo) {
            val player = createSplitCamPlayer(context).apply {
                setMediaItem(MediaItem.fromUri(state.source.uri))
                repeatMode = Player.REPEAT_MODE_ALL
                volume = if (state.isMuted) 0f else 1f
                prepare()
                playWhenReady = true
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

    LaunchedEffect(state.isMuted, exoPlayer) {
        exoPlayer?.volume = if (state.isMuted) 0f else 1f
    }

    val previewTransform = remember(state, galleryDimensions, viewportSize, isGallerySource) {
        if (isGallerySource && galleryDimensions.isValid && viewportSize.width > 0 && viewportSize.height > 0) {
            CompositionTransformEngine.calculateTransform(
                sectionState = state,
                sourceDimensions = galleryDimensions,
                viewportWidthPx = viewportSize.width.toFloat(),
                viewportHeightPx = viewportSize.height.toFloat(),
                interactiveViewportWidthPx = viewportSize.width.toFloat(),
                interactiveViewportHeightPx = viewportSize.height.toFloat()
            )
        } else {
            SectionTransformResult(
                scaleX = 1.0f,
                scaleY = 1.0f,
                normPanX = 0f,
                normPanY = 0f,
                composePanX = 0f,
                composePanY = 0f
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Color.Black)
            .onSizeChanged { viewportSize = it }
            .pointerInput(state, isRecording, isCameraSource) {
                if (!isRecording) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (isCameraSource) {
                            val newZoom = (state.zoomScale * zoom).coerceIn(1.0f, 5.0f)
                            onStateChange(state.copy(zoomScale = newZoom))
                            onCameraZoomChange?.invoke(newZoom)
                        } else {
                            val newZoom = (state.zoomScale * zoom).coerceIn(0.8f, 4.0f)
                            val newPan = state.panOffset + androidx.compose.ui.geometry.Offset(
                                pan.x / size.width.coerceAtLeast(1).toFloat(),
                                pan.y / size.height.coerceAtLeast(1).toFloat()
                            )
                            onStateChange(
                                state.copy(
                                    zoomScale = newZoom,
                                    panOffset = newPan
                                )
                            )
                        }
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isGallerySource) {
                        Modifier.graphicsLayer(
                            scaleX = previewTransform.scaleX,
                            scaleY = previewTransform.scaleY,
                            translationX = previewTransform.composePanX,
                            translationY = previewTransform.composePanY
                        )
                    } else Modifier
                )
        ) {
            when {
                isCameraSource -> {
                    if (hasCameraPermission) {
                        AndroidView(
                            factory = { previewView },
                            update = { view ->
                                view.scaleType = if (state.contentScaleMode == ContentScaleMode.FILL) {
                                    PreviewView.ScaleType.FILL_CENTER
                                } else {
                                    PreviewView.ScaleType.FIT_CENTER
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(DarkSurface)
                                .clickable { onRequestCameraPermissionClick?.invoke() }
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = null,
                                    tint = CyanPrimary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "$title Camera Permission Required",
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                isGallerySource && exoPlayer != null -> {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = false
                                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                            }
                        },
                        update = { view ->
                            view.player = exoPlayer
                            view.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(DarkSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Live Camera Preview",
                            color = Color.Gray,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
