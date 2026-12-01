package com.gireesh.camviewsplit.composition

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.gireesh.camviewsplit.model.ContentScaleMode
import com.gireesh.camviewsplit.model.DualVideoCompositionConfig
import com.gireesh.camviewsplit.model.VideoSource
import com.gireesh.camviewsplit.util.CompositionTransformEngine
import com.gireesh.camviewsplit.util.SourceVideoDimensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(UnstableApi::class)
class DualVideoComposer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val TAG = "DualVideoComposer"

    private val exportLock = Any()
    private var activeTransformer: Transformer? = null
    private var progressJob: Job? = null
    private var exportSessionId = 0L
    private var exportInProgress = false
    private var cancellationRequested = false

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _exportProgress = MutableStateFlow(0f)
    val exportProgress: StateFlow<Float> = _exportProgress.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun clearError() {
        _errorMessage.value = null
    }

    /**
     * Composes top and bottom video sources according to [config] into [outputFile].
     * Guarantees zero UI elements, buttons, timers, or overlays in exported video.
     */
    fun exportComposition(
        topVideoUri: Uri?,
        bottomVideoUri: Uri?,
        config: DualVideoCompositionConfig,
        outputFile: File,
        bottomWidthFraction: Float = 1f,
        loopBottomVideo: Boolean = false,
        outputWidth: Int = 1080,
        outputHeight: Int = 1920,
        onSuccess: (File) -> Unit,
        onError: (String) -> Unit
    ) {
        if (topVideoUri == null && bottomVideoUri == null) {
            onError("No video sources selected for composition.")
            return
        }

        val sessionId = synchronized(exportLock) {
            if (exportInProgress) {
                null
            } else {
                exportInProgress = true
                cancellationRequested = false
                exportSessionId += 1L
                exportSessionId
            }
        }
        if (sessionId == null) {
            onError("Export is already in progress or finalizing.")
            return
        }

        _isExporting.value = true
        _exportProgress.value = 0f

        scope.launch {
            var isCallbackDelivered = false

            fun finishSession(): Boolean = synchronized(exportLock) {
                if (exportSessionId != sessionId || !exportInProgress) {
                    false
                } else {
                    // Publish the terminal state before releasing the reservation so
                    // a new session cannot be hidden by stale cleanup from this one.
                    _isExporting.value = false
                    stopProgressTracking()
                    activeTransformer = null
                    cancellationRequested = false
                    exportInProgress = false
                    true
                }
            }

            fun deliverError(msg: String) {
                if (!isCallbackDelivered && finishSession()) {
                    isCallbackDelivered = true
                    if (outputFile.exists()) try { outputFile.delete() } catch (_: Exception) {}
                    _errorMessage.value = msg
                    scope.launch(Dispatchers.Main) { onError(msg) }
                }
            }

            fun deliverSuccess() {
                if (isCallbackDelivered) return
                // Read cancellation and close the reservation under the same lock. This
                // prevents a cancel request slipping between a separate check and finish.
                val wasCancelled: Boolean? = synchronized(exportLock) {
                    if (exportSessionId != sessionId || !exportInProgress) {
                        null
                    } else {
                        val cancelled = cancellationRequested
                        _isExporting.value = false
                        stopProgressTracking()
                        activeTransformer = null
                        cancellationRequested = false
                        exportInProgress = false
                        cancelled
                    }
                }
                if (wasCancelled == null) return
                isCallbackDelivered = true
                if (wasCancelled) {
                    if (outputFile.exists()) try { outputFile.delete() } catch (_: Exception) {}
                    val message = "Export cancelled."
                    _errorMessage.value = message
                    scope.launch(Dispatchers.Main) { onError(message) }
                } else {
                    scope.launch(Dispatchers.Main) { onSuccess(outputFile) }
                }
            }

            try {
                val topDimensions = if (topVideoUri != null) {
                    CompositionTransformEngine.retrieveMediaDimensionsAsync(context, topVideoUri)
                } else SourceVideoDimensions()

                val bottomDimensions = if (bottomVideoUri != null) {
                    CompositionTransformEngine.retrieveMediaDimensionsAsync(context, bottomVideoUri)
                } else SourceVideoDimensions()

                if (topVideoUri != null && !topDimensions.isValid) {
                    deliverError("Top video source media format or dimensions could not be read.")
                    return@launch
                }

                if (bottomVideoUri != null && !bottomDimensions.isValid) {
                    deliverError("Bottom video source media format or dimensions could not be read.")
                    return@launch
                }

                val sequences = mutableListOf<EditedMediaItemSequence>()
                // The local viewer should contribute only for the camera recording's
                // duration. This keeps the saved split video aligned with the recording
                // instead of extending it to the full length of the selected source clip.
                val topDurationMs = topVideoUri?.let { uri ->
                    withContext(Dispatchers.IO) {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, uri)
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                        } catch (_: Exception) {
                            0L
                        } finally {
                            try { retriever.release() } catch (_: Exception) {}
                        }
                    }
                } ?: 0L

                // Top Video Sequence
                if (topVideoUri != null) {
                    val topMediaItem = MediaItem.fromUri(topVideoUri)
                    val topEffectsList = mutableListOf<Effect>()

                    val rawTopState = config.topState.copy(contentScaleMode = ContentScaleMode.FILL)
                    val isTopCamera = rawTopState.source is VideoSource.LiveCameraFront ||
                        rawTopState.source is VideoSource.LiveCameraRear
                    // CameraX zoom is baked into the recorded camera file. Neutralize the
                    // transform here so Media3 never applies that zoom a second time.
                    val topState = if (isTopCamera) {
                        rawTopState.copy(
                            zoomScale = 1.0f,
                            panOffset = androidx.compose.ui.geometry.Offset.Zero
                        )
                    } else {
                        rawTopState
                    }
                    val splitRatio = config.splitRatio

                    val topMatrixTransform = MatrixTransformation { _ ->
                        CompositionTransformEngine.calculateExportMatrix(
                            sectionState = topState,
                            splitRatio = splitRatio,
                            isTopSection = true,
                            isSingleTopMode = (bottomVideoUri == null),
                            sourceDimensions = topDimensions,
                            outputWidthPx = outputWidth.toFloat(),
                            outputHeightPx = outputHeight.toFloat()
                        )
                    }
                    topEffectsList.add(topMatrixTransform)

                    val removeTopAudio = if (isTopCamera) {
                        topState.isMuted || !config.isMicAudioEnabled
                    } else {
                        topState.isMuted
                    }

                    val topEditedItem = EditedMediaItem.Builder(topMediaItem)
                        .setRemoveAudio(removeTopAudio)
                        .setEffects(Effects(emptyList(), topEffectsList))
                        .build()

                    sequences.add(EditedMediaItemSequence.Builder(topEditedItem).build())
                }

                // Bottom Video Sequence
                if (bottomVideoUri != null) {
                    val bottomMediaItemBuilder = MediaItem.Builder().setUri(bottomVideoUri)
                    if (!loopBottomVideo && topDurationMs > 0L) {
                        bottomMediaItemBuilder.setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(0L)
                                .setEndPositionMs(topDurationMs)
                                .build()
                        )
                    }
                    val bottomMediaItem = bottomMediaItemBuilder.build()
                    val bottomEffectsList = mutableListOf<Effect>()

                    val bottomState = config.bottomState.copy(contentScaleMode = ContentScaleMode.FILL)
                    val splitRatio = config.splitRatio.coerceIn(0.25f, 0.75f)

                    val bottomMatrixTransform = MatrixTransformation { _ ->
                        CompositionTransformEngine.calculateExportMatrix(
                            sectionState = bottomState,
                            splitRatio = splitRatio,
                            isTopSection = false,
                            sourceDimensions = bottomDimensions,
                            outputWidthPx = outputWidth.toFloat(),
                            outputHeightPx = outputHeight.toFloat(),
                            sectionWidthFraction = bottomWidthFraction
                        )
                    }
                    bottomEffectsList.add(bottomMatrixTransform)

                    val isBottomCamera = bottomState.source is VideoSource.LiveCameraFront || bottomState.source is VideoSource.LiveCameraRear
                    var bottomHasAudio = false
                    withContext(Dispatchers.IO) {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, bottomVideoUri)
                            val hasAudioStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                            bottomHasAudio = "yes".equals(hasAudioStr, ignoreCase = true) || "true".equals(hasAudioStr, ignoreCase = true)
                        } catch (_: Exception) {
                            bottomHasAudio = false
                        } finally {
                            try { retriever.release() } catch (_: Exception) {}
                        }
                    }

                    val removeBottomAudio = if (isBottomCamera) {
                        bottomState.isMuted || !config.isMicAudioEnabled
                    } else {
                        bottomState.isMuted || !bottomHasAudio
                    }

                    val bottomEditedItem = EditedMediaItem.Builder(bottomMediaItem)
                        .setRemoveAudio(removeBottomAudio)
                        .setEffects(Effects(emptyList(), bottomEffectsList))
                        .build()

                    sequences.add(EditedMediaItemSequence.Builder(bottomEditedItem).setIsLooping(loopBottomVideo).build())
                }

                val compositionEffects = listOf<Effect>(
                    Presentation.createForWidthAndHeight(outputWidth, outputHeight, Presentation.LAYOUT_SCALE_TO_FIT)
                )

                val composition = Composition.Builder(sequences)
                    .setEffects(Effects(emptyList(), compositionEffects))
                    .build()

                val isEmulator = android.os.Build.FINGERPRINT.startsWith("generic", ignoreCase = true) ||
                    android.os.Build.FINGERPRINT.contains("emulator", ignoreCase = true) ||
                    android.os.Build.MODEL.contains("emulator", ignoreCase = true) ||
                    android.os.Build.MODEL.contains("Android SDK built for", ignoreCase = true) ||
                    android.os.Build.HARDWARE.equals("goldfish", ignoreCase = true) ||
                    android.os.Build.HARDWARE.equals("ranchu", ignoreCase = true) ||
                    android.os.Build.PRODUCT.contains("sdk_gphone", ignoreCase = true)

                val codecSelector = if (isEmulator) {
                    androidx.media3.exoplayer.mediacodec.MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                        androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT
                            .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                            .sortedByDescending { it.softwareOnly }
                    }
                } else {
                    androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT
                }

                val decoderFactory = androidx.media3.transformer.DefaultDecoderFactory.Builder(context.applicationContext)
                    .setEnableDecoderFallback(true)
                    .setMediaCodecSelector(codecSelector)
                    .build()

                val assetLoaderFactory = androidx.media3.transformer.DefaultAssetLoaderFactory(
                    context.applicationContext,
                    decoderFactory,
                    androidx.media3.common.util.Clock.DEFAULT
                )

                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        Log.d(TAG, "Dual video composition exported successfully to ${outputFile.absolutePath}")
                        if (outputFile.exists() && outputFile.length() > 0) {
                            deliverSuccess()
                        } else {
                            deliverError("Export completed but output file was empty or missing.")
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        val code = exportException.errorCode
                        val codeName = exportException.errorCodeName
                        val codecInfo = exportException.codecInfo
                        val msg = exportException.localizedMessage ?: "Unknown export error"

                        Log.e(
                            TAG,
                            "Export failed [Code: $code ($codeName), CodecInfo: $codecInfo]: $msg",
                            exportException
                        )
                        deliverError("Export error [$codeName]: $msg")
                    }
                }

                val transformer = Transformer.Builder(context.applicationContext)
                    .setAssetLoaderFactory(assetLoaderFactory)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(listener)
                    .build()

                val cancelledBeforeStart = withContext(Dispatchers.Main) {
                    synchronized(exportLock) {
                        if (exportSessionId != sessionId || cancellationRequested) {
                            true
                        } else {
                            activeTransformer = transformer
                            transformer.start(composition, outputFile.absolutePath)
                            startProgressTracking(transformer)
                            false
                        }
                    }
                }
                if (cancelledBeforeStart) {
                    deliverError("Export cancelled.")
                }

            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize composition export", e)
                deliverError("Export initialization failed: ${e.localizedMessage}")
            }
        }
    }

    /**
     * Requests cancellation but keeps the export reserved until Media3 reports a terminal
     * callback. A second export cannot start while Transformer is still cleaning up.
     */
    fun cancelExport() {
        val transformer = synchronized(exportLock) {
            if (!exportInProgress) return
            cancellationRequested = true
            activeTransformer
        }
        // If preparation is still running, the export coroutine observes the request
        // immediately before Transformer.start() and terminates without starting it.
        try {
            transformer?.cancel()
        } catch (e: IllegalStateException) {
            // The terminal callback may win the race after the cancellation request.
            Log.d(TAG, "Transformer completed while cancellation was being dispatched", e)
        }
    }

    private fun startProgressTracking(transformer: Transformer) {
        stopProgressTracking()
        progressJob = scope.launch(Dispatchers.Main) {
            val progressHolder = ProgressHolder()
            while (isActive && _isExporting.value) {
                val state = transformer.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    _exportProgress.value = progressHolder.progress / 100f
                }
                delay(200)
            }
        }
    }

    private fun stopProgressTracking() {
        progressJob?.cancel()
        progressJob = null
    }
}
