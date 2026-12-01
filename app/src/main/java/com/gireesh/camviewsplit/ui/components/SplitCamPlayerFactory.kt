package com.gireesh.camviewsplit.ui.components

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Creates a player with a decoder strategy suited to the current Android runtime.
 *
 * Android Emulator images can expose the c2.goldfish.h264.decoder codec, which may
 * fail at runtime for otherwise ordinary AVC files. Prefer Android's software
 * decoder on emulator images; keep the platform-preferred hardware decoder order
 * on real devices.
 */
@OptIn(UnstableApi::class)
fun createSplitCamPlayer(context: Context): ExoPlayer {
    val isEmulator = Build.FINGERPRINT.startsWith("generic", ignoreCase = true) ||
        Build.FINGERPRINT.contains("emulator", ignoreCase = true) ||
        Build.MODEL.contains("emulator", ignoreCase = true) ||
        Build.MODEL.contains("Android SDK built for", ignoreCase = true) ||
        Build.HARDWARE.equals("goldfish", ignoreCase = true) ||
        Build.HARDWARE.equals("ranchu", ignoreCase = true) ||
        Build.PRODUCT.contains("sdk_gphone", ignoreCase = true)

    val codecSelector = if (isEmulator) {
        MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            MediaCodecSelector.DEFAULT
                .getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                .sortedByDescending { it.softwareOnly }
        }
    } else {
        MediaCodecSelector.DEFAULT
    }

    Log.i(
        "SplitCamPlayback",
        "Creating ExoPlayer. emulator=$isEmulator, model=${Build.MODEL}, " +
            "hardware=${Build.HARDWARE}, codecPolicy=${if (isEmulator) "software-first" else "platform-default"}"
    )

    val renderersFactory = DefaultRenderersFactory(context.applicationContext)
        .setEnableDecoderFallback(true)
        // No Media3 decoder extension is packaged in this app. Do not request
        // extension renderers that cannot exist in the APK.
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        .setMediaCodecSelector(codecSelector)

    return ExoPlayer.Builder(context.applicationContext, renderersFactory)
        .build()
        .apply {
            // CameraX microphone capture must not cause ExoPlayer to abandon audio
            // focus and silence the selected reaction video during recording.
            // The user explicitly controls mute through the app's mute setting.
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ false
            )
        }
}
