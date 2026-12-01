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
            val top = CompositionTransformEngine.calculateExportMatrix(
                sectionState = VideoSectionState(), splitRatio = topRatio,
                isTopSection = true, sourceDimensions = portraitSource,
                outputWidthPx = 1080f, outputHeightPx = 1920f
            )
            val bottom = CompositionTransformEngine.calculateExportMatrix(
                sectionState = VideoSectionState(), splitRatio = topRatio,
                isTopSection = false, sourceDimensions = portraitSource,
                outputWidthPx = 1080f, outputHeightPx = 1920f
            )
            val topValues = FloatArray(9).also(top::getValues)
            val bottomValues = FloatArray(9).also(bottom::getValues)

            assertEquals(topRatio, topValues[SCALE_Y], 0.001f)
            assertEquals(1f - topRatio, bottomValues[SCALE_Y], 0.001f)
            assertEquals(1f - topRatio, topValues[TRANS_Y], 0.001f)
            assertEquals(-topRatio, bottomValues[TRANS_Y], 0.001f)
        }
    }

    @Test
    fun verticalPanIsRelativeToItsOwnSection() {
        val topRatio = 0.30f
        val state = VideoSectionState(
            panOffset = androidx.compose.ui.geometry.Offset(0.1f, 0.2f)
        )
        val top = CompositionTransformEngine.calculateExportMatrix(
            sectionState = state, splitRatio = topRatio, isTopSection = true,
            sourceDimensions = portraitSource, outputWidthPx = 1080f, outputHeightPx = 1920f
        )
        val bottom = CompositionTransformEngine.calculateExportMatrix(
            sectionState = state, splitRatio = topRatio, isTopSection = false,
            sourceDimensions = portraitSource, outputWidthPx = 1080f, outputHeightPx = 1920f
        )
        val topValues = FloatArray(9).also(top::getValues)
        val bottomValues = FloatArray(9).also(bottom::getValues)

        assertEquals(0.7f - 0.12f, topValues[TRANS_Y], 0.001f)
        assertEquals(-0.3f - 0.28f, bottomValues[TRANS_Y], 0.001f)
    }

    private companion object {
        const val SCALE_Y = 4
        const val TRANS_Y = 5
    }
}
