package com.gireesh.camviewsplit

import com.gireesh.camviewsplit.model.VideoSectionState
import com.gireesh.camviewsplit.util.CompositionTransformEngine
import com.gireesh.camviewsplit.util.SourceVideoDimensions
import org.junit.Assert.assertEquals
import org.junit.Test

class CompositionSectionGeometryTest {
    private val portraitSource = SourceVideoDimensions(1080, 1920, 0)

    @Test
    fun exportSectionsFollowRequestedDividerForSupportedRatios() {
        listOf(0.25f, 0.30f, 0.50f, 0.70f, 0.75f).forEach { topRatio ->
            val top = CompositionTransformEngine.calculateExportMatrixValues(
                sectionState = VideoSectionState(), splitRatio = topRatio,
                isTopSection = true, sourceDimensions = portraitSource,
                outputWidthPx = 1080f, outputHeightPx = 1920f
            )
            val bottom = CompositionTransformEngine.calculateExportMatrixValues(
                sectionState = VideoSectionState(), splitRatio = topRatio,
                isTopSection = false, sourceDimensions = portraitSource,
                outputWidthPx = 1080f, outputHeightPx = 1920f
            )

            assertEquals(topRatio, top.scaleY, 0.001f)
            assertEquals(1f - topRatio, bottom.scaleY, 0.001f)
            assertEquals(1f - topRatio, top.translateY, 0.001f)
            assertEquals(-topRatio, bottom.translateY, 0.001f)
        }
    }

    @Test
    fun verticalPanIsRelativeToItsOwnSection() {
        val topRatio = 0.30f
        val state = VideoSectionState(
            panOffset = androidx.compose.ui.geometry.Offset(0.1f, 0.2f)
        )
        val top = CompositionTransformEngine.calculateExportMatrixValues(
            sectionState = state, splitRatio = topRatio, isTopSection = true,
            sourceDimensions = portraitSource, outputWidthPx = 1080f, outputHeightPx = 1920f
        )
        val bottom = CompositionTransformEngine.calculateExportMatrixValues(
            sectionState = state, splitRatio = topRatio, isTopSection = false,
            sourceDimensions = portraitSource, outputWidthPx = 1080f, outputHeightPx = 1920f
        )

        assertEquals(0.7f - 0.12f, top.translateY, 0.001f)
        assertEquals(-0.3f - 0.28f, bottom.translateY, 0.001f)
    }
}
