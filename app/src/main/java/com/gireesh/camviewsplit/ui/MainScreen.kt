package com.gireesh.camviewsplit.ui

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.camera.view.PreviewView
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.gireesh.camviewsplit.data.DeleteResult
import com.gireesh.camviewsplit.ui.components.GallerySection
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.content.Intent
import com.gireesh.camviewsplit.camera.CameraCaptureManager
import com.gireesh.camviewsplit.composition.DualVideoComposer
import com.gireesh.camviewsplit.data.MediaRepository
import com.gireesh.camviewsplit.model.DualVideoCompositionConfig
import com.gireesh.camviewsplit.model.MediaItem
import com.gireesh.camviewsplit.model.VideoSectionState
import com.gireesh.camviewsplit.model.VideoSource
import com.gireesh.camviewsplit.ui.components.AudioControlPanel
import androidx.compose.material.icons.filled.Settings
import com.gireesh.camviewsplit.ui.components.ExportSettingsBottomSheet
import com.gireesh.camviewsplit.ui.components.InteractiveVideoViewport
import com.gireesh.camviewsplit.ui.components.LayoutPresetBar
import com.gireesh.camviewsplit.ui.components.PhotoViewer
import com.gireesh.camviewsplit.model.LocalVideoItem
import com.gireesh.camviewsplit.model.OperatingMode
import com.gireesh.camviewsplit.model.RecordingSession
import com.gireesh.camviewsplit.ui.components.viewer.AdjustableSplitLayout
import com.gireesh.camviewsplit.ui.components.viewer.BottomVideoViewer
import com.gireesh.camviewsplit.ui.components.VideoPlayerView
import com.gireesh.camviewsplit.util.CompositionSourceResolver
import com.gireesh.camviewsplit.ui.theme.CyanPrimary
import com.gireesh.camviewsplit.ui.theme.DarkBackground
import com.gireesh.camviewsplit.ui.theme.DarkBorder
import com.gireesh.camviewsplit.ui.theme.DarkSurface
import com.gireesh.camviewsplit.ui.theme.DarkSurfaceElevated
import com.gireesh.camviewsplit.ui.theme.RecRed
import com.gireesh.camviewsplit.ui.theme.TealAccent
import com.gireesh.camviewsplit.ui.theme.TextPrimary
import com.gireesh.camviewsplit.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun MainScreen(
    onNavigateBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Repositories & Managers
    val mediaRepository = remember { MediaRepository(context) }
    val cameraCaptureManager = remember { CameraCaptureManager(context, scope) }
    val dualVideoComposer = remember { DualVideoComposer(context, scope) }

    // Deletion Progress Guard
    var isDeletingMedia by remember { mutableStateOf(false) }
    val prefs = remember { context.getSharedPreferences("splitcam_prefs", Context.MODE_PRIVATE) }

    // Dual Video Composition Configuration (Restores saved splitRatio clamped to 25-75%)
    var config by remember {
        val savedRatio = prefs.getFloat("split_ratio", 0.5f).coerceIn(0.25f, 0.75f)
        mutableStateOf(DualVideoCompositionConfig(splitRatio = savedRatio))
    }

    // Persist split ratio on change (clamped to 25-75%)
    LaunchedEffect(config.splitRatio) {
        prefs.edit().putFloat("split_ratio", config.splitRatio.coerceIn(0.25f, 0.75f)).apply()
    }

    // Operating Mode Selection (Dual Camera Composition vs Local Video Viewer)
    var currentOperatingMode by remember { mutableStateOf(OperatingMode.LOCAL_VIDEO_VIEWER) }

    // Bottom Section Viewer States (Local Storage only)
    var localVideoPlaylist by remember { mutableStateOf<List<LocalVideoItem>>(emptyList()) }
    var currentLocalVideoIndex by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var isFullScreenBottomViewer by remember { mutableStateOf(false) }
    var bottomViewerWidthFraction by remember {
        mutableStateOf(prefs.getFloat("bottom_viewer_width", 1.0f).coerceIn(0.40f, 1.0f))
    }

    LaunchedEffect(bottomViewerWidthFraction) {
        prefs.edit().putFloat("bottom_viewer_width", bottomViewerWidthFraction).apply()
    }

    // Export Settings Bottom Sheet visibility state
    var showExportSettingsSheet by remember { mutableStateOf(false) }

    // Session Camera Recordings State
    var sessionCameraRecordings by remember { mutableStateOf<RecordingSession?>(null) }

    // PreviewView instances for top and bottom viewports
    val topPreviewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val bottomPreviewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // In Local Video Viewer mode, route the selected local playlist item into the
    // composition pipeline. CameraX records the live camera and Media3 composes that
    // camera recording with this exact local video into a clean full-screen output.
    val selectedLocalVideo = localVideoPlaylist.getOrNull(currentLocalVideoIndex)
    val effectiveBottomSource = remember(config.bottomState.source, currentOperatingMode, selectedLocalVideo) {
        if (currentOperatingMode == OperatingMode.LOCAL_VIDEO_VIEWER) {
            selectedLocalVideo?.let { VideoSource.GalleryVideo(it.uri, it.displayName) } ?: VideoSource.None
        } else {
            config.bottomState.source
        }
    }

    val effectiveConfig = remember(config, currentOperatingMode, effectiveBottomSource) {
        if (currentOperatingMode == OperatingMode.LOCAL_VIDEO_VIEWER) {
            config.copy(bottomState = config.bottomState.copy(source = effectiveBottomSource))
        } else {
            config
        }
    }

    // Playlist restoration completion flag to prevent initial empty state race
    var isPlaylistLoaded by remember { mutableStateOf(false) }

    // Restore only the last selected phone video, never an in-app playlist.
    LaunchedEffect(Unit) {
        val (savedList, _) = mediaRepository.loadLocalPlaylist()
        savedList.firstOrNull()?.let { saved ->
            localVideoPlaylist = listOf(saved)
            currentLocalVideoIndex = 0
        }
        isPlaylistLoaded = true
    }

    // Persist Local Video Playlist ONLY AFTER initial restoration has completed
    LaunchedEffect(localVideoPlaylist, currentLocalVideoIndex, isPlaylistLoaded) {
        if (isPlaylistLoaded) {
            mediaRepository.saveLocalPlaylist(localVideoPlaylist, currentLocalVideoIndex)
        }
    }

    // Gallery media selection state (for picking video into top or bottom section)
    var targetSectionForPicker by remember { mutableStateOf<String?>(null) } // "TOP" or "BOTTOM"

    // System Video Picker Launcher (supports Gallery, Downloads, Files, and PC-transferred videos)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            if (uri != null && targetSectionForPicker != null) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {}

                scope.launch {
                    val batchResult = mediaRepository.importMediaUris(listOf(uri))
                    val importedItem = batchResult.importedItems.firstOrNull()
                    if (importedItem != null) {
                        val source = VideoSource.GalleryVideo(uri = importedItem.uri, displayName = importedItem.displayName)
                        if (targetSectionForPicker == "TOP") {
                            config = config.copy(topState = config.topState.copy(source = source))
                        } else {
                            config = config.copy(bottomState = config.bottomState.copy(source = source))
                        }
                    } else {
                        snackbarHostState.showSnackbar(batchResult.failureMessage)
                    }
                }
            }
            targetSectionForPicker = null
        }
    )

    // Permissions check
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasWriteStoragePermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { permissions ->
            hasCameraPermission = permissions[Manifest.permission.CAMERA] == true ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            hasAudioPermission = permissions[Manifest.permission.RECORD_AUDIO] == true ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            hasWriteStoragePermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                    permissions[Manifest.permission.WRITE_EXTERNAL_STORAGE] == true ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    )

    LaunchedEffect(hasCameraPermission) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    // Refresh permission state on app ON_RESUME
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                hasAudioPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                hasWriteStoragePermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Central Camera Source Coordinator Effect
    LaunchedEffect(config.topState.source, effectiveBottomSource, hasCameraPermission, lifecycleOwner) {
        if (hasCameraPermission) {
            cameraCaptureManager.syncCameraSources(
                lifecycleOwner = lifecycleOwner,
                topSource = config.topState.source,
                bottomSource = effectiveBottomSource,
                topPreviewView = topPreviewView,
                bottomPreviewView = if (currentOperatingMode == OperatingMode.CAMERA_COMPOSITION) bottomPreviewView else null
            )
        }
    }

    // Observing States
    val isCameraRecording by cameraCaptureManager.isRecording.collectAsState()
    val isCameraRecordingStarting by cameraCaptureManager.isRecordingStarting.collectAsState()
    val isCameraCaptureBusy = isCameraRecording || isCameraRecordingStarting
    val recordingDurationSeconds by cameraCaptureManager.recordingDurationSeconds.collectAsState()
    val cameraError by cameraCaptureManager.errorMessage.collectAsState()
    val isPhotoCaptureAvailable by cameraCaptureManager.isPhotoCaptureAvailable.collectAsState()
    val isVideoCaptureAvailable by cameraCaptureManager.isVideoCaptureAvailable.collectAsState()
    val hasAnyCameraSource =
        effectiveConfig.topState.source is VideoSource.LiveCameraFront ||
        effectiveConfig.topState.source is VideoSource.LiveCameraRear ||
        effectiveBottomSource is VideoSource.LiveCameraFront ||
        effectiveBottomSource is VideoSource.LiveCameraRear
    val canStartCapture = !hasAnyCameraSource || isVideoCaptureAvailable

    val isExportingComposition by dualVideoComposer.isExporting.collectAsState()
    val exportProgress by dualVideoComposer.exportProgress.collectAsState()
    val composerError by dualVideoComposer.errorMessage.collectAsState()

    val mediaList by mediaRepository.mediaItems.collectAsState()

    // Preview / Player overlay state
    var selectedVideo by remember { mutableStateOf<MediaItem?>(null) }
    var selectedPhoto by remember { mutableStateOf<MediaItem?>(null) }

    // Pending Delete Consent State
    var pendingDeleteItem by remember { mutableStateOf<MediaItem?>(null) }
    var isApi30ConsentFlow by remember { mutableStateOf(false) }

    val deleteConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
        onResult = { result ->
            val item = pendingDeleteItem
            val wasApi30Flow = isApi30ConsentFlow
            isApi30ConsentFlow = false
            pendingDeleteItem = null

            if (result.resultCode == android.app.Activity.RESULT_OK && item != null) {
                scope.launch {
                    try {
                        val confirmed = if (wasApi30Flow) {
                            mediaRepository.confirmApi30Deletion(item)
                        } else {
                            mediaRepository.confirmApi29Deletion(item)
                        }
                        if (confirmed) {
                            if (selectedVideo?.id == item.id) selectedVideo = null
                            if (selectedPhoto?.id == item.id) selectedPhoto = null
                            snackbarHostState.showSnackbar("Media deleted")
                        } else {
                            snackbarHostState.showSnackbar("Could not delete media. Please try again.")
                        }
                    } finally {
                        isDeletingMedia = false
                    }
                }
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar("Deletion permission denied.")
                }
                isDeletingMedia = false
            }
        }
    )

    fun performMediaDeletion(item: MediaItem) {
        if (!isDeletingMedia) {
            isDeletingMedia = true
            scope.launch {
                var isConsentLaunched = false
                try {
                    when (val res = mediaRepository.deleteMediaItemWithResult(item)) {
                        is DeleteResult.Success -> {
                            if (selectedVideo?.id == item.id) selectedVideo = null
                            if (selectedPhoto?.id == item.id) selectedPhoto = null
                            snackbarHostState.showSnackbar("Media deleted")
                        }
                        is DeleteResult.PermissionRequiredApi29 -> {
                            pendingDeleteItem = item
                            isApi30ConsentFlow = false
                            try {
                                deleteConsentLauncher.launch(
                                    IntentSenderRequest.Builder(res.intentSender).build()
                                )
                                isConsentLaunched = true
                            } catch (e: Exception) {
                                isConsentLaunched = false
                                pendingDeleteItem = null
                                snackbarHostState.showSnackbar("Could not delete media. Please try again.")
                            }
                        }
                        is DeleteResult.PermissionRequiredApi30 -> {
                            pendingDeleteItem = item
                            isApi30ConsentFlow = true
                            try {
                                deleteConsentLauncher.launch(
                                    IntentSenderRequest.Builder(res.intentSender).build()
                                )
                                isConsentLaunched = true
                            } catch (e: Exception) {
                                isConsentLaunched = false
                                pendingDeleteItem = null
                                snackbarHostState.showSnackbar("Could not delete media. Please try again.")
                            }
                        }
                        is DeleteResult.Failed -> {
                            snackbarHostState.showSnackbar("Could not delete media. Please try again.")
                        }
                    }
                } finally {
                    if (!isConsentLaunched) {
                        isDeletingMedia = false
                    }
                }
            }
        }
    }

    // Camera / Export Error Handlers
    LaunchedEffect(cameraError) {
        cameraError?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            cameraCaptureManager.clearError()
        }
    }

    LaunchedEffect(composerError) {
        composerError?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            dualVideoComposer.clearError()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Do not leave CameraX sessions or Media3 Transformer work running after
            // the screen that owns their callbacks has been disposed.
            cameraCaptureManager.release()
            dualVideoComposer.cancelExport()
        }
    }

    Box(Modifier.fillMaxSize().background(DarkBackground)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AdjustableSplitLayout(
                    splitRatio = config.splitRatio,
                    onSplitRatioChange = { ratio -> config = config.copy(splitRatio = ratio) },
                    isRecording = isCameraCaptureBusy || isExportingComposition,
                    isFullScreenBottom = false,
                    topContent = {
                        InteractiveVideoViewport(
                            title = "TOP",
                            state = config.topState,
                            previewView = topPreviewView,
                            isRecording = isCameraCaptureBusy || isExportingComposition,
                            hasCameraPermission = hasCameraPermission,
                            onRequestCameraPermissionClick = {
                                val perms = mutableListOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.RECORD_AUDIO
                                )
                                permissionLauncher.launch(perms.toTypedArray())
                            },
                            onStateChange = { newState -> config = config.copy(topState = newState) },
                            onSelectGalleryMediaClick = {
                                targetSectionForPicker = "TOP"
                                mediaPickerLauncher.launch("video/*")
                            },
                            onSwitchCameraClick = {
                                val newSource = if (config.topState.source is VideoSource.LiveCameraFront) {
                                    VideoSource.LiveCameraRear
                                } else {
                                    VideoSource.LiveCameraFront
                                }
                                config = config.copy(topState = config.topState.copy(source = newSource))
                            },
                            onRemoveSourceClick = {
                                config = config.copy(topState = config.topState.copy(source = VideoSource.None))
                            },
                            onCameraZoomChange = { zoom ->
                                cameraCaptureManager.setCameraZoom(zoom)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    },
                    bottomContent = {
                        BottomVideoViewer(
                            localVideoList = localVideoPlaylist,
                            currentLocalIndex = currentLocalVideoIndex,
                            isFullScreen = false,
                            isRecording = isCameraCaptureBusy || isExportingComposition,
                            onLocalVideoListChange = { items -> localVideoPlaylist = items.take(1) },
                            onLocalIndexChange = { currentLocalVideoIndex = 0 },
                            onToggleFullScreenClick = {},
                            splitRatio = config.splitRatio,
                            onSplitRatioChange = { ratio -> config = config.copy(splitRatio = ratio) },
                            viewerWidthFraction = 1f,
                            onViewerWidthFractionChange = {},
                            contentScaleMode = config.bottomState.contentScaleMode,
                            onContentScaleModeChange = { mode -> config = config.copy(bottomState = config.bottomState.copy(contentScaleMode = mode)) },
                            isMuted = config.bottomState.isMuted,
                            onMuteChange = { muted -> config = config.copy(bottomState = config.bottomState.copy(isMuted = muted)) },
                            sectionState = config.bottomState,
                            onStateChange = { state -> config = config.copy(bottomState = state) },
                            modifier = Modifier.fillMaxSize()
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier.fillMaxWidth().height(82.dp).background(DarkBackground),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                                    onClick = {
                                        val isTopCamera = effectiveConfig.topState.source is VideoSource.LiveCameraFront || effectiveConfig.topState.source is VideoSource.LiveCameraRear
                                        val isBottomCamera = effectiveBottomSource is VideoSource.LiveCameraFront || effectiveBottomSource is VideoSource.LiveCameraRear

                                        if (currentOperatingMode == OperatingMode.LOCAL_VIDEO_VIEWER && effectiveBottomSource !is VideoSource.GalleryVideo) {
                                            scope.launch { snackbarHostState.showSnackbar("Select a local video for the bottom section before recording.") }
                                            return@Surface
                                        }

                                        if ((isTopCamera || isBottomCamera) && !hasCameraPermission) {
                                            val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

                                            permissionLauncher.launch(perms.toTypedArray())
                                            return@Surface
                                        }

                                        if (isCameraRecording) {
                                            // Stop only after CameraX confirms the recording has started.
                                            cameraCaptureManager.stopVideoRecording()
                                        } else if (isCameraRecordingStarting) {
                                            scope.launch { snackbarHostState.showSnackbar("Camera is starting. Please wait a moment.") }
                                        } else if (!isExportingComposition) {
                                            if (!isTopCamera && !isBottomCamera) {
                                                // Combination 4: Gallery Video + Gallery Video (Direct Export)
                                                val topGalleryUri = (effectiveConfig.topState.source as? VideoSource.GalleryVideo)?.uri
                                                val bottomGalleryUri = (effectiveBottomSource as? VideoSource.GalleryVideo)?.uri

                                                if (topGalleryUri == null && bottomGalleryUri == null) {
                                                    scope.launch { snackbarHostState.showSnackbar("Please select at least one video or live camera source.") }
                                                    return@Surface
                                                }

                                                scope.launch {
                                                    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS_SSS", Locale.US).format(System.currentTimeMillis())
                                                    val cleanFileName = "SplitCam_CLEAN_$timestamp.mp4"
                                                    val moviesDir = context.getExternalFilesDir("Movies") ?: context.filesDir
                                                    val cleanOutputFile = File(moviesDir, cleanFileName)

                                                    dualVideoComposer.exportComposition(
                                                        topVideoUri = topGalleryUri,
                                                        bottomVideoUri = bottomGalleryUri,
                                                        config = effectiveConfig,
                                                        bottomWidthFraction = if (currentOperatingMode == OperatingMode.LOCAL_VIDEO_VIEWER) bottomViewerWidthFraction else 1f,
                                                        loopBottomVideo = currentOperatingMode == OperatingMode.LOCAL_VIDEO_VIEWER,
                                                        outputFile = cleanOutputFile,
                                                        onSuccess = { exportedFile ->
                                                            scope.launch(Dispatchers.IO) {
                                                                val savedUri = saveVideoToPublicGallery(context, exportedFile, cleanFileName)
                                                                if (savedUri != null) {
                                                                    val newItem = mediaRepository.addCapturedMedia(
                                                                        uri = savedUri,
                                                                        isVideo = true,
                                                                        displayName = cleanFileName
                                                                    )
                                                                    withContext(Dispatchers.Main) {
                                                                        selectedVideo = newItem
                                                                        snackbarHostState.showSnackbar("Clean dual video saved to Movies/SplitCam/$cleanFileName")
                                                                    }
                                                                } else {
                                                                    withContext(Dispatchers.Main) {
                                                                        snackbarHostState.showSnackbar("Failed to save video to gallery.")
                                                                    }
                                                                }
                                                            }
                                                        },
                                                        onError = { err ->
                                                            scope.launch { snackbarHostState.showSnackbar("Export error: $err") }
                                                        }
                                                    )
                                                }
                                            } else {
                                                // Combinations 1, 2, 3: Live Camera(s) + Optional Gallery Video
                                                cameraCaptureManager.startVideoRecording(
                                                    onSuccess = { primaryCameraUri, secondaryCameraUri ->
                                                        sessionCameraRecordings = RecordingSession(
                                                            topSource = effectiveConfig.topState.source,
                                                            bottomSource = effectiveBottomSource,
                                                            primaryCameraUri = primaryCameraUri,
                                                            secondaryCameraUri = secondaryCameraUri
                                                        )
                                                        val resolved = CompositionSourceResolver.resolve(effectiveConfig, sessionCameraRecordings, isLocalViewerMode = (currentOperatingMode == OperatingMode.LOCAL_VIDEO_VIEWER))
                                                        if (!resolved.isValid || resolved.topUri == null && resolved.bottomUri == null) {
                                                            scope.launch {
                                                                snackbarHostState.showSnackbar(
                                                                    resolved.errorMessage ?: "Camera recording finished, but no valid video source was produced."
                                                                )
                                                            }
                                                            return@startVideoRecording
                                                        }

                                                        scope.launch {
                                                            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(System.currentTimeMillis())
                                                            val cleanFileName = "SplitCam_CLEAN_$timestamp.mp4"
                                                            val moviesDir = context.getExternalFilesDir("Movies") ?: context.filesDir
                                                            val cleanOutputFile = File(moviesDir, cleanFileName)

                                                            dualVideoComposer.exportComposition(
                                                                topVideoUri = resolved.topUri,
                                                                bottomVideoUri = resolved.bottomUri,
                                                                config = effectiveConfig,
                                                                 bottomWidthFraction = 1f,
                                                                 loopBottomVideo = true,
                                                                outputFile = cleanOutputFile,
                                                                onSuccess = { exportedFile ->
                                                                    scope.launch(Dispatchers.IO) {
                                                                        val savedUri = saveVideoToPublicGallery(context, exportedFile, cleanFileName)
                                                                        if (savedUri != null) {
                                                                            val newItem = mediaRepository.addCapturedMedia(
                                                                                uri = savedUri,
                                                                                isVideo = true,
                                                                                displayName = cleanFileName
                                                                            )
                                                                            val isIndexedInGallery = savedUri.authority?.contains("media") == true
                                                                            val message = if (isIndexedInGallery) {
                                                                                "Saved to Gallery! (Movies/SplitCam/$cleanFileName)"
                                                                            } else {
                                                                                "Video saved to Movies/SplitCam/$cleanFileName (Gallery indexing pending)"
                                                                            }
                                                                            withContext(Dispatchers.Main) {
                                                                                selectedVideo = newItem
                                                                                snackbarHostState.showSnackbar(message)
                                                                            }
                                                                        } else {
                                                                            withContext(Dispatchers.Main) {
                                                                                snackbarHostState.showSnackbar(
                                                                                    "Video was created but Gallery save failed. File retained at: " + exportedFile.absolutePath
                                                                                )
                                                                            }
                                                                        }
                                                                    }
                                                                },
                                                                onError = { err ->
                                                                    scope.launch { snackbarHostState.showSnackbar("Export error: $err") }
                                                                }
                                                            )
                                                        }
                                                    },
                                                    onError = { err ->
                                                        scope.launch { snackbarHostState.showSnackbar("Recording error: $err") }
                                                    }
                                                )
                                            }
                                        }
                                    },
                                    enabled = isCameraRecording || (!isCameraRecordingStarting && !isExportingComposition && canStartCapture),
                                    shape = CircleShape,
                                    color = Color.Transparent,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .border(3.dp, RecRed, CircleShape)
                                        .padding(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                RecRed,
                                                if (isCameraCaptureBusy) RoundedCornerShape(12.dp) else CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isCameraRecordingStarting) {
                                            CircularProgressIndicator(
                                                color = Color.White,
                                                strokeWidth = 3.dp,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = if (isCameraRecording) Icons.Default.Stop else Icons.Default.Videocam,
                                                contentDescription = if (isCameraRecording) "Stop Recording" else "Record Camera + Local Video",
                                                tint = Color.White,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                    }
                                }
            }
        }
        SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
        if (isExportingComposition) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(progress = { exportProgress }, color = CyanPrimary)
                    Spacer(Modifier.height(12.dp))
                    Text("Saving video… ${(exportProgress * 100).toInt()}%", color = Color.White)
                }
            }
        }
    }

}

private suspend fun scanMediaFileAsync(context: Context, filePath: String, mimeType: String): Uri? {
    return withTimeoutOrNull(5000L) {
        suspendCancellableCoroutine { continuation ->
            val isCompleted = java.util.concurrent.atomic.AtomicBoolean(false)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(filePath),
                arrayOf(mimeType)
            ) { _, uri ->
                if (isCompleted.compareAndSet(false, true)) {
                    if (continuation.isActive) {
                        continuation.resume(uri)
                    }
                }
            }

            continuation.invokeOnCancellation {
                isCompleted.set(true)
            }
        }
    }
}

private fun queryMediaStoreByPath(context: Context, filePath: String): Uri? {
    return try {
        val projection = arrayOf(MediaStore.Video.Media._ID)
        val selection = "${MediaStore.Video.Media.DATA} = ?"
        val selectionArgs = arrayOf(filePath)
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID))
                ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
            } else null
        }
    } catch (_: Exception) {
        null
    }
}

private suspend fun saveVideoToPublicGallery(context: Context, sourceFile: File, displayName: String): Uri? = withContext(Dispatchers.IO) {
    val sourceLength = sourceFile.length()
    if (!sourceFile.exists() || sourceLength <= 0L) {
        android.util.Log.e("MainScreen", "saveVideoToPublicGallery: sourceFile does not exist or is empty.")
        return@withContext null
    }

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        // Android 8/9 (API 26-28): Runtime storage permission check
        val writePermissionGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED

        if (!writePermissionGranted) {
            android.util.Log.e("MainScreen", "saveVideoToPublicGallery (<API29): WRITE_EXTERNAL_STORAGE permission denied.")
            return@withContext null
        }

        try {
            val publicMoviesDir = File(
                android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MOVIES),
                "SplitCam"
            ).apply { if (!exists()) mkdirs() }
            val publicFile = File(publicMoviesDir, displayName)

            val bytesCopied = sourceFile.inputStream().use { input ->
                publicFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            if (bytesCopied != sourceLength || !publicFile.exists() || publicFile.length() != sourceLength) {
                android.util.Log.e("MainScreen", "saveVideoToPublicGallery (<API29): bytesCopied ($bytesCopied) != sourceLength ($sourceLength).")
                if (publicFile.exists()) publicFile.delete()
                return@withContext null
            }

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.DATA, publicFile.absolutePath)
            }

            var resultUri: Uri? = null
            try {
                resultUri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
            } catch (e: Exception) {
                android.util.Log.e("MainScreen", "saveVideoToPublicGallery (<API29): insert failed: ${e.localizedMessage}")
            }

            if (resultUri == null) {
                resultUri = scanMediaFileAsync(context, publicFile.absolutePath, "video/mp4")
            }

            if (resultUri == null) {
                resultUri = queryMediaStoreByPath(context, publicFile.absolutePath)
            }

            // Verify final URI is a valid content:// URI that can be opened and has exact matching file size
            if (resultUri != null && resultUri?.scheme == "content") {
                val isValid = try {
                    context.contentResolver.openFileDescriptor(resultUri!!, "r")?.use { pfd ->
                        pfd.statSize == sourceLength
                    } ?: false
                } catch (_: Exception) { false }

                if (isValid) {
                    return@withContext resultUri
                }
            }

            // Safe content:// URI fallback via FileProvider if file exists and byte length matches exactly
            if (publicFile.exists() && publicFile.length() == sourceLength) {
                return@withContext try {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        publicFile
                    )
                } catch (_: Exception) {
                    null
                }
            }

            // Failure path: Clean up incomplete file if size mismatch
            if (publicFile.exists()) publicFile.delete()
            return@withContext null
        } catch (e: Exception) {
            android.util.Log.e("MainScreen", "saveVideoToPublicGallery (<API29) failed: ${e.localizedMessage}", e)
            return@withContext null
        }
    }

    // Android 10+ (API 29+) IS_PENDING Workflow
    val contentValues = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SplitCam/")
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }

    val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
    if (uri == null) {
        android.util.Log.e("MainScreen", "saveVideoToPublicGallery (API29+): MediaStore insert returned null.")
        return@withContext null
    }

    var bytesCopied = 0L
    try {
        val outputStream = context.contentResolver.openOutputStream(uri) ?: run {
            android.util.Log.e("MainScreen", "saveVideoToPublicGallery (API29+): openOutputStream returned null.")
            context.contentResolver.delete(uri, null, null)
            return@withContext null
        }

        outputStream.use { output ->
            sourceFile.inputStream().use { input ->
                bytesCopied = input.copyTo(output)
            }
        }

        if (bytesCopied != sourceLength) {
            android.util.Log.e("MainScreen", "saveVideoToPublicGallery (API29+): bytesCopied ($bytesCopied) != sourceLength ($sourceLength).")
            context.contentResolver.delete(uri, null, null)
            return@withContext null
        }

        val updateValues = ContentValues().apply {
            put(MediaStore.Video.Media.IS_PENDING, 0)
        }
        val updatedRows = context.contentResolver.update(uri, updateValues, null, null)
        if (updatedRows <= 0) {
            val isReadable = try {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    pfd.statSize > 0L
                } ?: false
            } catch (_: Exception) { false }

            if (!isReadable) {
                android.util.Log.e("MainScreen", "saveVideoToPublicGallery (API29+): IS_PENDING update returned 0 rows and file unreadable.")
                context.contentResolver.delete(uri, null, null)
                return@withContext null
            }
        }

        return@withContext uri
    } catch (e: Exception) {
        android.util.Log.e("MainScreen", "saveVideoToPublicGallery (API29+) failed: ${e.localizedMessage}", e)
        try {
            context.contentResolver.delete(uri, null, null)
        } catch (_: Exception) {}
        return@withContext null
    }
}
