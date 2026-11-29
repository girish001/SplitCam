package com.gireesh.camviewsplit.ui.components.viewer

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.util.Log
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.weight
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.gireesh.camviewsplit.model.BottomViewerSource
import com.gireesh.camviewsplit.ui.theme.CyanPrimary
import com.gireesh.camviewsplit.ui.theme.DarkBorder
import com.gireesh.camviewsplit.ui.theme.DarkSurface
import com.gireesh.camviewsplit.ui.theme.DarkSurfaceElevated
import com.gireesh.camviewsplit.ui.theme.TextPrimary
import com.gireesh.camviewsplit.ui.theme.TextSecondary

private const val BLOCK_WEB_MEDIA_SCRIPT = """
(function() {
  const key = '__splitCamMediaGuard';
  if (window[key]) return;
  const states = new WeakMap();
  const muteMedia = function(media) {
    if (!(media instanceof HTMLMediaElement)) return;
    if (!states.has(media)) states.set(media, { muted: media.muted, volume: media.volume });
    // Keep the reel playing visually, but silence its audio while the camera records.
    media.muted = true;
    media.volume = 0;
  };
  const onPlay = function(event) { muteMedia(event.target); };
  const onVolumeChange = function(event) { muteMedia(event.target); };
  document.addEventListener('play', onPlay, true);
  document.addEventListener('volumechange', onVolumeChange, true);
  const observer = new MutationObserver(function() {
    document.querySelectorAll('video, audio').forEach(muteMedia);
  });
  if (document.documentElement) observer.observe(document.documentElement, { childList: true, subtree: true });
  document.querySelectorAll('video, audio').forEach(muteMedia);
  window[key] = { states: states, observer: observer, onPlay: onPlay, onVolumeChange: onVolumeChange };
})();
"""

private const val RESTORE_WEB_MEDIA_SCRIPT = """
(function() {
  const key = '__splitCamMediaGuard';
  const guard = window[key];
  if (!guard) return;
  guard.observer.disconnect();
  document.removeEventListener('play', guard.onPlay, true);
  document.removeEventListener('volumechange', guard.onVolumeChange, true);
  document.querySelectorAll('video, audio').forEach(function(media) {
    const state = guard.states.get(media);
    if (!state) return;
    media.muted = state.muted;
    media.volume = state.volume;
  });
  delete window[key];
})();
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SocialWebView(
    source: BottomViewerSource,
    isFullScreen: Boolean = false,
    isRecording: Boolean = false,
    onToggleFullScreenClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val initialUrl = remember(source) {
        when (source) {
            BottomViewerSource.INSTAGRAM -> "https://www.instagram.com/reels/"
            BottomViewerSource.FACEBOOK -> "https://m.facebook.com/reels/"
            BottomViewerSource.YOUTUBE -> "https://m.youtube.com/shorts/"
            BottomViewerSource.LOCAL_STORAGE -> ""
        }
    }

    var isLoading by remember { mutableStateOf(true) }
    var pageErrorMessage by remember { mutableStateOf<String?>(null) }
    var sslErrorOccurred by remember { mutableStateOf(false) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var lastRequestedSource by remember { mutableStateOf<BottomViewerSource?>(null) }

    // Visible Popup WebView Dialog State
    var popupWebViewState by remember { mutableStateOf<WebView?>(null) }
    var popupParentWebViews by remember { mutableStateOf<List<WebView>>(emptyList()) }
    val currentIsRecording by androidx.compose.runtime.rememberUpdatedState(isRecording)

    // Create a full-featured popup WebView. Some official sign-in flows open a second
    // window from their first popup; retain the parent so closing the child returns to it.
    fun createLoginPopup(ctx: Context): WebView {
        val popup = WebView(ctx)
        popup.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
        popup.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (resultMsg == null) return false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val nestedPopup = createLoginPopup(ctx)
                transport.webView = nestedPopup
                resultMsg.sendToTarget()
                val parent = view ?: popup
                if (popupParentWebViews.lastOrNull() !== parent) {
                    popupParentWebViews = popupParentWebViews + parent
                }
                popupWebViewState = nestedPopup
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                val closing = window ?: popup
                if (popupWebViewState === closing) {
                    popupWebViewState = popupParentWebViews.lastOrNull()
                    popupParentWebViews = popupParentWebViews.dropLast(1)
                } else {
                    popupParentWebViews = popupParentWebViews.filterNot { it === closing }
                }
                try { closing.stopLoading() } catch (_: Exception) {}
                try { closing.destroy() } catch (_: Exception) {}
            }
        }
        popup.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (currentIsRecording) view?.evaluateJavascript(BLOCK_WEB_MEDIA_SCRIPT, null)
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
            }
        }
        return popup
    }

    // Guard main and every retained login popup against media playback during recording.
    LaunchedEffect(isRecording, webViewInstance, popupWebViewState, popupParentWebViews) {
        (listOfNotNull(webViewInstance, popupWebViewState) + popupParentWebViews).distinct().forEach { view ->
            view.settings.mediaPlaybackRequiresUserGesture = false
            view.evaluateJavascript(
                if (isRecording) BLOCK_WEB_MEDIA_SCRIPT else RESTORE_WEB_MEDIA_SCRIPT,
                null
            )
        }
    }

    // Destroy all WebViews only when leaving the viewer hierarchy.
    DisposableEffect(Unit) {
        onDispose {
            (popupParentWebViews + listOfNotNull(popupWebViewState)).distinct().forEach { view ->
                try { view.stopLoading() } catch (_: Exception) {}
                try { view.destroy() } catch (_: Exception) {}
            }
            popupParentWebViews = emptyList()
            popupWebViewState = null
            webViewInstance?.destroy()
            webViewInstance = null
        }
    }

    Column(modifier = modifier.fillMaxSize().background(DarkSurface)) {
        // Top Toolbar: Platform Status & Action Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(DarkSurfaceElevated)
                .border(1.dp, DarkBorder, RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = CyanPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${source.displayName} Reels / Shorts",
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { webViewInstance?.zoomOut() },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ZoomOut,
                        contentDescription = "Zoom out reels",
                        tint = Color.LightGray,
                        modifier = Modifier.size(16.dp)
                    )
                }

                IconButton(
                    onClick = { webViewInstance?.zoomIn() },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ZoomIn,
                        contentDescription = "Zoom in reels",
                        tint = Color.LightGray,
                        modifier = Modifier.size(16.dp)
                    )
                }

                IconButton(
                    onClick = { webViewInstance?.reload() },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh",
                        tint = Color.LightGray,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                if (onToggleFullScreenClick != null) {
                    IconButton(
                        onClick = onToggleFullScreenClick,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = if (isFullScreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "Fullscreen Toggle",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))
                }

                IconButton(
                    onClick = {
                        val targetAppPackage = when (source) {
                            BottomViewerSource.INSTAGRAM -> "com.instagram.android"
                            BottomViewerSource.FACEBOOK -> "com.facebook.katana"
                            BottomViewerSource.YOUTUBE -> "com.google.android.youtube"
                            else -> null
                        }

                        try {
                            val appIntent = if (
                                targetAppPackage != null &&
                                context.packageManager.getLaunchIntentForPackage(targetAppPackage) != null
                            ) {
                                Intent(Intent.ACTION_VIEW, Uri.parse(initialUrl)).apply { setPackage(targetAppPackage) }
                            } else null

                            val openedInApp = try {
                                if (appIntent != null) {
                                    context.startActivity(appIntent)
                                    true
                                } else false
                            } catch (_: Exception) {
                                false
                            }

                            if (!openedInApp) {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(initialUrl)))
                            }
                        } catch (e: Exception) {
                            Toast.makeText(context, "Could not open browser/app: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = "Open in App or Browser",
                        tint = CyanPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (sslErrorOccurred) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(imageVector = Icons.Default.Info, contentDescription = null, tint = Color.Red, modifier = Modifier.size(36.dp))
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Secure SSL Error", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "A security SSL validation error occurred while connecting to ${source.displayName}. Connection was blocked safely.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                mediaPlaybackRequiresUserGesture = false
                                useWideViewPort = true
                                loadWithOverviewMode = false
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                javaScriptCanOpenWindowsAutomatically = true
                                setSupportMultipleWindows(true)
                                // Keep Android System WebView's current UA. A hard-coded
                                // obsolete Chrome version causes modern login challenges.
                            }

                            val cookieMgr = CookieManager.getInstance()
                            cookieMgr.setAcceptCookie(true)
                            cookieMgr.setAcceptThirdPartyCookies(this, true)

                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    if (resultMsg == null) return false
                                    val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                                    val popupWebView = createLoginPopup(ctx)
                                    transport.webView = popupWebView
                                    resultMsg.sendToTarget()
                                    popupWebViewState = popupWebView
                                    if (currentIsRecording) {
                                        popupWebView.evaluateJavascript(BLOCK_WEB_MEDIA_SCRIPT, null)
                                    }
                                    return true
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    isLoading = true
                                    pageErrorMessage = null
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    isLoading = false
                                    if (currentIsRecording) {
                                        view?.evaluateJavascript(BLOCK_WEB_MEDIA_SCRIPT, null)
                                    }
                                }

                                override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                                    handler?.cancel()
                                    sslErrorOccurred = true
                                    isLoading = false
                                }

                                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame == true) {
                                        isLoading = false
                                        pageErrorMessage = error?.description?.toString()
                                            ?: "The platform page could not be loaded."
                                        Log.w("SplitCamWebView", "${source.name} main-frame load failed: $pageErrorMessage")
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?
                                ) {
                                    super.onReceivedHttpError(view, request, errorResponse)
                                    if (request?.isForMainFrame == true) {
                                        isLoading = false
                                        val status = errorResponse?.statusCode
                                        pageErrorMessage = when (status) {
                                            401, 403 -> "The platform denied access inside this embedded browser (HTTP $status). Use the official app or browser button above."
                                            429 -> "The platform is temporarily limiting requests (HTTP 429). Wait and retry."
                                            else -> "The platform returned HTTP ${status ?: "error"}."
                                        }
                                        Log.w("SplitCamWebView", "${source.name} main-frame HTTP error: $pageErrorMessage")
                                    }
                                }
                            }

                            loadUrl(initialUrl)
                            onResume()
                            lastRequestedSource = source
                            webViewInstance = this
                        }
                    },
                    update = { webView ->
                        // Load platform URL ONLY when platform source changes
                        if (lastRequestedSource != source && initialUrl.isNotEmpty()) {
                            lastRequestedSource = source
                            sslErrorOccurred = false
                            isLoading = true
                            webView.loadUrl(initialUrl)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (pageErrorMessage != null) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(DarkSurface.copy(alpha = 0.96f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Unable to load ${source.displayName}",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(pageErrorMessage.orEmpty(), color = TextSecondary, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (source == BottomViewerSource.INSTAGRAM || source == BottomViewerSource.FACEBOOK)
                                    "Meta may block sign-in in embedded browsers. Use the Open in App / Browser control above."
                                else "Use Refresh to retry, or Open in App / Browser.",
                                color = CyanPrimary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = CyanPrimary, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    }
                }
            }
        }
    }

    // Visible Popup Container Dialog for interactive login/popup windows
    if (popupWebViewState != null) {
        Dialog(
            onDismissRequest = {
                val closing = popupWebViewState
                if (closing != null) {
                    try { closing.stopLoading() } catch (_: Exception) {}
                    try { closing.destroy() } catch (_: Exception) {}
                }
                popupWebViewState = popupParentWebViews.lastOrNull()
                popupParentWebViews = popupParentWebViews.dropLast(1)
            }
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = DarkSurfaceElevated,
                border = androidx.compose.foundation.BorderStroke(1.dp, DarkBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(480.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DarkSurface)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Login / Platform Window",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(
                            onClick = {
                                val closing = popupWebViewState
                                if (closing != null) {
                                    try { closing.stopLoading() } catch (_: Exception) {}
                                    try { closing.destroy() } catch (_: Exception) {}
                                }
                                popupWebViewState = popupParentWebViews.lastOrNull()
                                popupParentWebViews = popupParentWebViews.dropLast(1)
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close Popup",
                                tint = Color.Gray,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    AndroidView(
                        factory = { popupWebViewState!! },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
