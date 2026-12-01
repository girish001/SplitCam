package com.gireesh.camviewsplit.util

import android.content.Context
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.gireesh.camviewsplit.model.ContentScaleMode
import com.gireesh.camviewsplit.model.VideoSectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SourceVideoDimensions(
    val rawWidth: Int = 1080,
    val rawHeight: Int = 1920,
    val rotationDegrees: Int = 0,
    val isValid: Boolean = true
) {
    val effectiveWidth: Float
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) rawHeight.toFloat() else rawWidth.toFloat()

    val effectiveHeight: Float
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) rawWidth.toFloat() else rawHeight.toFloat()

    val aspectRatio: Float
        get() = (effectiveWidth / effectiveHeight.coerceAtLeast(1f)).coerceIn(0.1f, 10.0f)
}

data class SectionTransformResult(
    val scaleX: Float,
    val scaleY: Float,
    val normPanX: Float,
    val normPanY: Float,
    val composePanX: Float,
    val composePanY: Float
)

data class ExportMatrixValues(
    val scaleX: Float,
    val scaleY: Float,
    val translateX: Float,
    val translateY: Float
)

object CompositionTransformEngine {

    /**
     * Asynchronously retrieves video width, height, and rotation metadata on Dispatchers.IO.
     */
    suspend fun retrieveMediaDimensionsAsync(context: Context, uri: Uri?): SourceVideoDimensions {
        if (uri == null) return SourceVideoDimensions(1080, 1920, 0, isValid = false)

        return withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val wStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val hStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val rStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)

                val w = wStr?.toIntOrNull() ?: 1080
                val h = hStr?.toIntOrNull() ?: 1920
                val r = rStr?.toIntOrNull() ?: 0

                val isValid = wStr != null && hStr != null && w > 0 && h > 0
                SourceVideoDimensions(w, h, r, isValid = isValid)
            } catch (_: Exception) {
                SourceVideoDimensions(1080, 1920, 0, isValid = false)
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        }
    }

    /**
     * Calculates unified scale factors and pan coordinates for Compose graphicsLayer and Media3.
     */
    fun calculateTransform(
        sectionState: VideoSectionState,
        sourceDimensions: SourceVideoDimensions,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        interactiveViewportWidthPx: Float = 1080f,
        interactiveViewportHeightPx: Float = 1920f
    ): SectionTransformResult {
        val srcAR = sourceDimensions.aspectRatio
        val secAR = (viewportWidthPx / viewportHeightPx.coerceAtLeast(1f)).coerceIn(0.1f, 10.0f)

        val aspectScaleX: Float
        val aspectScaleY: Float

        if (sectionState.contentScaleMode == ContentScaleMode.FILL) {
            aspectScaleX = maxOf(1.0f, srcAR / secAR)
            aspectScaleY = maxOf(1.0f, secAR / srcAR)
        } else { // FIT after the media view's full-viewport base mapping.
            aspectScaleX = minOf(1.0f, srcAR / secAR)
            aspectScaleY = minOf(1.0f, secAR / srcAR)
        }

        val zoom = sectionState.zoomScale.coerceIn(0.5f, 5.0f)
        val finalScaleX = aspectScaleX * zoom
        val finalScaleY = aspectScaleY * zoom

        // panOffset is stored as a viewport-independent fraction, not physical pixels.
        // This makes the same user gesture produce identical preview and export transforms
        // across devices with different screen densities and viewport dimensions.
        val panFracX = sectionState.panOffset.x.coerceIn(-1.5f, 1.5f)
        val panFracY = sectionState.panOffset.y.coerceIn(-1.5f, 1.5f)

        val composePanX = panFracX * viewportWidthPx
        val composePanY = panFracY * viewportHeightPx

        val normPanX = panFracX * 2.0f
        val normPanY = -panFracY * 2.0f

        return SectionTransformResult(
            scaleX = finalScaleX,
            scaleY = finalScaleY,
            normPanX = normPanX.coerceIn(-2.0f, 2.0f),
            normPanY = normPanY.coerceIn(-2.0f, 2.0f),
            composePanX = composePanX,
            composePanY = composePanY
        )
    }

    /**
     * Calculates the exact Matrix transformation values for Media3 Transformer / OpenGL NDC space.
     */
    fun calculateExportMatrixValues(
        sectionState: VideoSectionState,
        splitRatio: Float,
        isTopSection: Boolean,
        isSingleTopMode: Boolean = false,
        sourceDimensions: SourceVideoDimensions,
        outputWidthPx: Float = 1080f,
        outputHeightPx: Float = 1920f,
        sectionWidthFraction: Float = 1f
    ): ExportMatrixValues {
        if (isSingleTopMode && isTopSection) {
            val transform = calculateTransform(
                sectionState = sectionState,
                sourceDimensions = sourceDimensions,
                viewportWidthPx = outputWidthPx,
                viewportHeightPx = outputHeightPx,
                interactiveViewportWidthPx = outputWidthPx,
                interactiveViewportHeightPx = outputHeightPx
            )

            return ExportMatrixValues(
                scaleX = transform.scaleX,
                scaleY = transform.scaleY,
                translateX = transform.normPanX,
                translateY = transform.normPanY
            )
        }

        val topRatio = splitRatio.coerceIn(0.25f, 0.75f)
        val sectionRatio = if (isTopSection) topRatio else (1.0f - topRatio)
        val sectionHeightPx = outputHeightPx * sectionRatio

        val widthFraction = if (isTopSection) 1f else sectionWidthFraction.coerceIn(0.20f, 1f)
        val sectionWidthPx = outputWidthPx * widthFraction
        val transform = calculateTransform(
            sectionState = sectionState,
            sourceDimensions = sourceDimensions,
            viewportWidthPx = sectionWidthPx,
            viewportHeightPx = sectionHeightPx
        )

        val safeScaleX = (transform.scaleX * widthFraction).takeIf { it.isFinite() }?.coerceIn(0.1f, 10.0f) ?: 1.0f
        val safeScaleY = (transform.scaleY * sectionRatio).takeIf { it.isFinite() }?.coerceIn(0.1f, 10.0f) ?: sectionRatio
        val sectionCenterY = if (isTopSection) 1.0f - topRatio else -topRatio
        val safeTranslateX = (transform.normPanX * widthFraction).takeIf { it.isFinite() }?.coerceIn(-2.0f, 2.0f) ?: 0f
        val safeTranslateY = (sectionCenterY + transform.normPanY * sectionRatio)
            .takeIf { it.isFinite() }?.coerceIn(-2.0f, 2.0f) ?: sectionCenterY

        return ExportMatrixValues(safeScaleX, safeScaleY, safeTranslateX, safeTranslateY)
    }

    /**
     * Calculates the exact Matrix transformation for Media3 Transformer / OpenGL NDC space.
     * Uses the original top split ratio [splitRatio] for exact vertical positioning of both sections.
     * When [isSingleTopMode] is true, top video expands to fill 100% of full output canvas.
     */
    fun calculateExportMatrix(
        sectionState: VideoSectionState,
        splitRatio: Float,
        isTopSection: Boolean,
        isSingleTopMode: Boolean = false,
        sourceDimensions: SourceVideoDimensions,
        outputWidthPx: Float = 1080f,
        outputHeightPx: Float = 1920f,
        sectionWidthFraction: Float = 1f
    ): Matrix {
        val vals = calculateExportMatrixValues(
            sectionState = sectionState,
            splitRatio = splitRatio,
            isTopSection = isTopSection,
            isSingleTopMode = isSingleTopMode,
            sourceDimensions = sourceDimensions,
            outputWidthPx = outputWidthPx,
            outputHeightPx = outputHeightPx,
            sectionWidthFraction = sectionWidthFraction
        )
        val matrix = Matrix()
        matrix.setScale(vals.scaleX, vals.scaleY)
        matrix.postTranslate(vals.translateX, vals.translateY)
        return matrix
    }
}
