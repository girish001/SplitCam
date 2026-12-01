package com.gireesh.camviewsplit.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.ConcurrentCamera.SingleCameraConfig
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.gireesh.camviewsplit.model.VideoSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class CameraCaptureManager(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val TAG = "CameraCaptureManager"

    private var cameraProvider: ProcessCameraProvider? = null
    private var primaryCamera: Camera? = null
    private var secondaryCamera: Camera? = null

    private var primaryPreview: Preview? = null
    private var secondaryPreview: Preview? = null
    private var imageCapture: ImageCapture? = null

    private var primaryVideoCapture: VideoCapture<Recorder>? = null
    private var secondaryVideoCapture: VideoCapture<Recorder>? = null

    private var primaryRecording: Recording? = null
    private var secondaryRecording: Recording? = null
    private var recordingInProgress = false
    private var releaseRequested = false
    private var isReleased = false
    private var timerJob: Job? = null

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _isRecordingStarting = MutableStateFlow(false)
    val isRecordingStarting: StateFlow<Boolean> = _isRecordingStarting.asStateFlow()

    private val _recordingDurationSeconds = MutableStateFlow(0L)
    val recordingDurationSeconds: StateFlow<Long> = _recordingDurationSeconds.asStateFlow()

    private val _isFlashOn = MutableStateFlow(false)
    val isFlashOn: StateFlow<Boolean> = _isFlashOn.asStateFlow()

    private val _isConcurrentCameraSupported = MutableStateFlow(false)
    val isConcurrentCameraSupported: StateFlow<Boolean> = _isConcurrentCameraSupported.asStateFlow()

    private val _isPhotoCaptureAvailable = MutableStateFlow(false)
    val isPhotoCaptureAvailable: StateFlow<Boolean> = _isPhotoCaptureAvailable.asStateFlow()

    private val _isVideoCaptureAvailable = MutableStateFlow(false)
    val isVideoCaptureAvailable: StateFlow<Boolean> = _isVideoCaptureAvailable.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun clearError() {
        _errorMessage.value = null
    }

    fun setCameraZoom(zoomRatio: Float) {
        primaryCamera?.let { camera ->
            val zoomState = camera.cameraInfo.zoomState.value
            val minRatio = zoomState?.minZoomRatio ?: 1.0f
            val maxRatio = zoomState?.maxZoomRatio ?: 5.0f
            val clampedZoom = zoomRatio.coerceIn(minRatio, maxRatio)
            camera.cameraControl.setZoomRatio(clampedZoom)
            Log.d(TAG, "CameraX setZoomRatio: $clampedZoom (range $minRatio-$maxRatio)")
        }
    }

    fun initializeCameraProvider(onReady: () -> Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context.applicationContext)
        cameraProviderFuture.addListener({
            // The async provider future may complete after the owning screen was disposed.
            if (isReleased) return@addListener
            try {
                cameraProvider = cameraProviderFuture.get()
                checkConcurrentCameraSupport()
                onReady()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize CameraProvider", e)
                _errorMessage.value = "Failed to start camera: ${e.localizedMessage}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun getConcurrentPairSelectors(topLens: Int, bottomLens: Int): Pair<CameraSelector, CameraSelector>? {
        val provider = cameraProvider ?: return null
        return try {
            val concurrentInfoList = provider.availableConcurrentCameraInfos
            for (cameraInfos in concurrentInfoList) {
                if (cameraInfos.size < 2) continue

                val info0 = cameraInfos[0]
                val info1 = cameraInfos[1]

                if (info0.lensFacing == topLens && info1.lensFacing == bottomLens) {
                    val topSel = CameraSelector.Builder().addCameraFilter { list -> list.filter { it == info0 } }.build()
                    val bottomSel = CameraSelector.Builder().addCameraFilter { list -> list.filter { it == info1 } }.build()
                    return Pair(topSel, bottomSel)
                } else if (info0.lensFacing == bottomLens && info1.lensFacing == topLens) {
                    val topSel = CameraSelector.Builder().addCameraFilter { list -> list.filter { it == info1 } }.build()
                    val bottomSel = CameraSelector.Builder().addCameraFilter { list -> list.filter { it == info0 } }.build()
                    return Pair(topSel, bottomSel)
                }
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "Exception finding concurrent pair selectors", e)
            null
        }
    }

    private fun checkConcurrentCameraSupport() {
        val provider = cameraProvider ?: return
        try {
            val concurrentInfoList = provider.availableConcurrentCameraInfos
            var foundAnyPair = false

            for (cameraInfos in concurrentInfoList) {
                if (cameraInfos.size >= 2) {
                    foundAnyPair = true
                    break
                }
            }

            _isConcurrentCameraSupported.value = foundAnyPair
            Log.d(TAG, "Concurrent camera supported: $foundAnyPair")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check availableConcurrentCameraInfos", e)
            _isConcurrentCameraSupported.value = false
        }
    }

    /**
     * Central Coordinator for top and bottom viewport camera bindings.
     */
    fun syncCameraSources(
        lifecycleOwner: LifecycleOwner,
        topSource: VideoSource,
        bottomSource: VideoSource,
        topPreviewView: PreviewView?,
        bottomPreviewView: PreviewView?
    ) {
        if (isReleased) return
        if (cameraProvider == null) {
            initializeCameraProvider {
                syncCameraSourcesInternal(lifecycleOwner, topSource, bottomSource, topPreviewView, bottomPreviewView)
            }
        } else {
            syncCameraSourcesInternal(lifecycleOwner, topSource, bottomSource, topPreviewView, bottomPreviewView)
        }
    }

    private fun syncCameraSourcesInternal(
        lifecycleOwner: LifecycleOwner,
        topSource: VideoSource,
        bottomSource: VideoSource,
        topPreviewView: PreviewView?,
        bottomPreviewView: PreviewView?
    ) {
        val provider = cameraProvider ?: return

        // Rebinding/unbinding while CameraX is finalizing a recording can truncate the file.
        if (recordingInProgress) {
            _errorMessage.value = "Please wait for the current recording to finish before changing camera sources."
            return
        }

        val hasCameraPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCameraPerm) {
            _isPhotoCaptureAvailable.value = false
            _isVideoCaptureAvailable.value = false
            return
        }

        val isTopCamera = topSource is VideoSource.LiveCameraFront || topSource is VideoSource.LiveCameraRear
        val isBottomCamera = bottomSource is VideoSource.LiveCameraFront || bottomSource is VideoSource.LiveCameraRear

        try {
            provider.unbindAll()
            primaryCamera = null
            secondaryCamera = null
            imageCapture = null
            primaryVideoCapture = null
            secondaryVideoCapture = null
            _isPhotoCaptureAvailable.value = false
            _isVideoCaptureAvailable.value = false

            if (isTopCamera && isBottomCamera) {
                val topLens = if (topSource is VideoSource.LiveCameraFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                val bottomLens = if (bottomSource is VideoSource.LiveCameraFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK

                val pairSelectors = getConcurrentPairSelectors(topLens, bottomLens)
                if (pairSelectors == null) {
                    _errorMessage.value = "The selected dual camera pair is not supported concurrently on this device hardware. Please select a Gallery Video for one section."
                    return
                }

                if (topPreviewView == null || bottomPreviewView == null) return

                val qualitySelector = QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))

                // Top Camera Config
                val topSelector = pairSelectors.first
                primaryPreview = Preview.Builder().build().also { it.setSurfaceProvider(topPreviewView.surfaceProvider) }
                val topRecorder = Recorder.Builder().setQualitySelector(qualitySelector).build()
                primaryVideoCapture = VideoCapture.withOutput(topRecorder)
                val topGroup = UseCaseGroup.Builder().addUseCase(primaryPreview!!).addUseCase(primaryVideoCapture!!).build()
                val topConfig = SingleCameraConfig(topSelector, topGroup, lifecycleOwner)

                // Bottom Camera Config
                val bottomSelector = pairSelectors.second
                secondaryPreview = Preview.Builder().build().also { it.setSurfaceProvider(bottomPreviewView.surfaceProvider) }
                val bottomRecorder = Recorder.Builder().setQualitySelector(qualitySelector).build()
                secondaryVideoCapture = VideoCapture.withOutput(bottomRecorder)
                val bottomGroup = UseCaseGroup.Builder().addUseCase(secondaryPreview!!).addUseCase(secondaryVideoCapture!!).build()
                val bottomConfig = SingleCameraConfig(bottomSelector, bottomGroup, lifecycleOwner)

                val concurrentCamera: ConcurrentCamera = provider.bindToLifecycle(listOf(topConfig, bottomConfig))
                primaryCamera = concurrentCamera.cameras.getOrNull(0)
                secondaryCamera = concurrentCamera.cameras.getOrNull(1)

                _isVideoCaptureAvailable.value = primaryVideoCapture != null && secondaryVideoCapture != null
                Log.d(TAG, "Bound dual concurrent cameras successfully: Top lens $topLens, Bottom lens $bottomLens")

            } else if (isTopCamera && topPreviewView != null) {
                val topLens = if (topSource is VideoSource.LiveCameraFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                val cameraSelector = CameraSelector.Builder().requireLensFacing(topLens).build()

                primaryPreview = Preview.Builder().build().also { it.setSurfaceProvider(topPreviewView.surfaceProvider) }
                imageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()

                val qualitySelector = QualitySelector.from(Quality.HIGHEST, FallbackStrategy.higherQualityOrLowerThan(Quality.SD))
                val recorder = Recorder.Builder().setQualitySelector(qualitySelector).build()
                primaryVideoCapture = VideoCapture.withOutput(recorder)

                primaryCamera = provider.bindToLifecycle(lifecycleOwner, cameraSelector, primaryPreview, imageCapture, primaryVideoCapture)
                _isPhotoCaptureAvailable.value = true
                _isVideoCaptureAvailable.value = primaryVideoCapture != null

                if (topLens == CameraSelector.LENS_FACING_BACK) {
                    primaryCamera?.cameraControl?.enableTorch(_isFlashOn.value)
                }

            } else if (isBottomCamera && bottomPreviewView != null) {
                val bottomLens = if (bottomSource is VideoSource.LiveCameraFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                val cameraSelector = CameraSelector.Builder().requireLensFacing(bottomLens).build()

                primaryPreview = Preview.Builder().build().also { it.setSurfaceProvider(bottomPreviewView.surfaceProvider) }
                imageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()

                val qualitySelector = QualitySelector.from(Quality.HIGHEST, FallbackStrategy.higherQualityOrLowerThan(Quality.SD))
                val recorder = Recorder.Builder().setQualitySelector(qualitySelector).build()
                primaryVideoCapture = VideoCapture.withOutput(recorder)

                primaryCamera = provider.bindToLifecycle(lifecycleOwner, cameraSelector, primaryPreview, imageCapture, primaryVideoCapture)
                _isPhotoCaptureAvailable.value = true
                _isVideoCaptureAvailable.value = primaryVideoCapture != null

                if (bottomLens == CameraSelector.LENS_FACING_BACK) {
                    primaryCamera?.cameraControl?.enableTorch(_isFlashOn.value)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Camera sync binding failed", e)
            _errorMessage.value = "Camera binding failed: ${e.localizedMessage}"
            _isPhotoCaptureAvailable.value = false
            _isVideoCaptureAvailable.value = false
        }
    }

    fun startSingleCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        targetLensFacing: Int = CameraSelector.LENS_FACING_BACK
    ) {
        val source = if (targetLensFacing == CameraSelector.LENS_FACING_FRONT) VideoSource.LiveCameraFront else VideoSource.LiveCameraRear
        syncCameraSources(lifecycleOwner, source, VideoSource.None, previewView, null)
    }

    fun toggleCameraFacing(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView
    ) {
        if (_isRecording.value) {
            _errorMessage.value = "Cannot switch camera while recording"
            return
        }
        _isFlashOn.value = false
        startSingleCamera(lifecycleOwner, previewView, CameraSelector.LENS_FACING_FRONT)
    }

    fun toggleFlash() {
        val newState = !_isFlashOn.value
        _isFlashOn.value = newState
        primaryCamera?.cameraControl?.enableTorch(newState)
    }

    fun capturePhoto(
        onSuccess: (Uri, String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!_isPhotoCaptureAvailable.value || imageCapture == null) {
            onError("Photo capture is available in single camera mode.")
            return
        }

        val capture = imageCapture!!
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(System.currentTimeMillis())
        val displayName = "SplitCam_IMG_$timestamp.jpg"

        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SplitCam/")
            }
        }

        val outputOptions = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        ).build()

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val savedUri = outputFileResults.savedUri
                    if (savedUri != null) {
                        onSuccess(savedUri, displayName)
                    } else {
                        onError("Saved photo URI was null")
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Photo capture failed: ${exception.message}", exception)
                    onError("Photo capture failed: ${exception.message}")
                }
            }
        )
    }

    fun startVideoRecording(
        onSuccess: (primaryUri: Uri, secondaryUri: Uri?) -> Unit,
        onError: (String) -> Unit
    ) {
        if (isReleased) {
            onError("Camera capture manager has already been released.")
            return
        }
        val primaryCapture = primaryVideoCapture ?: run {
            onError("Camera video recorder is not ready")
            return
        }

        if (recordingInProgress || primaryRecording != null || secondaryRecording != null) {
            onError("A camera recording is still starting, recording, or finalizing.")
            return
        }

        releaseRequested = false
        recordingInProgress = true
        _isRecordingStarting.value = true
        _isRecording.value = false
        val isDual = secondaryVideoCapture != null
        val coordinator = CameraRecordingCoordinator()
        coordinator.prepareSession(isDual)
        var primaryFailureReason: String? = null
        var secondaryFailureReason: String? = null

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(System.currentTimeMillis())
        val primaryFile = File(context.cacheDir, "SplitCam_PRI_$timestamp.mp4")
        val secondaryFile = File(context.cacheDir, "SplitCam_SEC_$timestamp.mp4")

        fun checkCoordinatorTerminal() {
            if (coordinator.isTerminated) {
                stopTimer()
                _isRecording.value = false
                _isRecordingStarting.value = false
                try { primaryRecording?.close() } catch (_: Exception) {}
                try { secondaryRecording?.close() } catch (_: Exception) {}
                primaryRecording = null
                secondaryRecording = null
                recordingInProgress = false

                if (releaseRequested) {
                    releaseCameraBindings()
                }

                if (coordinator.markCallbackDelivered()) {
                    if (coordinator.isSuccessful) {
                        onSuccess(coordinator.primaryResultUri!!, coordinator.secondaryResultUri)
                    } else {
                        if (primaryFile.exists()) try { primaryFile.delete() } catch (_: Exception) {}
                        if (secondaryFile.exists()) try { secondaryFile.delete() } catch (_: Exception) {}
                        val reasons = listOfNotNull(primaryFailureReason, secondaryFailureReason)
                        val detail = reasons.joinToString("; ").ifBlank { "CameraX did not produce a valid recording file." }
                        onError("Camera recording failed: $detail")
                    }
                }
            }
        }

        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

        try {
            var primaryPrep = primaryCapture.output.prepareRecording(context, FileOutputOptions.Builder(primaryFile).build())
            if (hasAudio) {
                try { primaryPrep = primaryPrep.withAudioEnabled() } catch (_: Exception) {}
            }

            primaryRecording = primaryPrep.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        coordinator.onPrimaryStartSuccess()
                        _isRecordingStarting.value = false
                        _isRecording.value = true
                        _recordingDurationSeconds.value = 0L
                        startTimer()
                    }
                    is VideoRecordEvent.Finalize -> {
                        val isFileValid = primaryFile.isFile && primaryFile.length() > 0L
                        // CameraX ERROR_NO_VALID_DATA (8) and ERROR_RECORDER_ERROR (7)
                        // indicate an invalid/unrecoverable recording. A non-empty file is
                        // not sufficient evidence that its MP4 container is usable.
                        val hasFinalizeError = event.hasError()
                        val uri = if (!hasFinalizeError && isFileValid) Uri.fromFile(primaryFile) else null
                        if (uri == null) {
                            primaryFailureReason = "primary stream finalize error=${event.error}" +
                                (event.cause?.localizedMessage?.let { ": $it" } ?: "") +
                                if (!isFileValid) " (missing or empty output)" else ""
                            if (primaryFile.exists()) {
                                try { primaryFile.delete() } catch (deleteError: Exception) {
                                    Log.w(TAG, "Could not delete invalid primary recording", deleteError)
                                }
                            }
                        }
                        coordinator.onPrimaryFinalized(uri, uri == null)
                        checkCoordinatorTerminal()
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Primary camera prepare/start failed", e)
            primaryFailureReason = "primary stream could not start: " + (e.localizedMessage ?: e.javaClass.simpleName)
            coordinator.onPrimaryStartFailure()
            _isRecordingStarting.value = false
            _isRecording.value = false
            if (isDual) coordinator.onSecondaryStartFailure()
            checkCoordinatorTerminal()
            return
        }

        val secondaryCapture = secondaryVideoCapture
        if (secondaryCapture != null) {
            try {
                // The primary stream owns the single microphone track. Enabling audio on
                // both concurrent CameraX recordings can contend for the mic and duplicate it
                // in the final composition.
                val secondaryPrep = secondaryCapture.output.prepareRecording(
                    context,
                    FileOutputOptions.Builder(secondaryFile).build()
                )

                secondaryRecording = secondaryPrep.start(ContextCompat.getMainExecutor(context)) { event ->
                    when (event) {
                        is VideoRecordEvent.Start -> {
                            coordinator.onSecondaryStartSuccess()
                        }
                        is VideoRecordEvent.Finalize -> {
                            val uri = if (!event.hasError() && secondaryFile.exists() && secondaryFile.length() > 0) Uri.fromFile(secondaryFile) else null
                            if (event.hasError() || uri == null) {
                                secondaryFailureReason = "secondary stream finalize error=" + event.error +
                                    (event.cause?.localizedMessage?.let { ": $it" } ?: "")
                            }
                            coordinator.onSecondaryFinalized(uri, event.hasError() || uri == null)
                            checkCoordinatorTerminal()
                        }
                    }
                }
            } catch (secEx: Exception) {
                Log.e(TAG, "Secondary camera prepare/start failed", secEx)
                secondaryFailureReason = "secondary stream could not start: " + (secEx.localizedMessage ?: secEx.javaClass.simpleName)
                coordinator.onSecondaryStartFailure()
                try { primaryRecording?.stop() } catch (_: Exception) {}
                checkCoordinatorTerminal()
            }
        }
    }

    fun stopVideoRecording() {
        try {
            primaryRecording?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Exception stopping primary recording", e)
        }
        try {
            secondaryRecording?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Exception stopping secondary recording", e)
        }
    }

    /**
     * Requests teardown without invalidating CameraX Recording handles before their
     * VideoRecordEvent.Finalize callbacks arrive. This also covers STARTING, where
     * _isRecording has not become true yet.
     */
    fun release() {
        isReleased = true
        if (recordingInProgress || primaryRecording != null || secondaryRecording != null) {
            releaseRequested = true
            stopVideoRecording()
            return
        }
        releaseCameraBindings()
    }

    private fun releaseCameraBindings() {
        stopTimer()
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.w(TAG, "Camera unbind during release failed", e)
        }
        primaryCamera = null
        secondaryCamera = null
        primaryPreview = null
        secondaryPreview = null
        imageCapture = null
        primaryVideoCapture = null
        secondaryVideoCapture = null
        primaryRecording = null
        secondaryRecording = null
        recordingInProgress = false
        releaseRequested = false
        _isPhotoCaptureAvailable.value = false
        _isVideoCaptureAvailable.value = false
        _isRecordingStarting.value = false
        _isRecording.value = false
    }

    private fun startTimer() {
        stopTimer()
        timerJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                delay(1000L)
                _recordingDurationSeconds.value += 1
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }
}
