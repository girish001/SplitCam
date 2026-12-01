package com.gireesh.camviewsplit.ui.components.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gireesh.camviewsplit.ui.theme.CyanPrimary
import com.gireesh.camviewsplit.ui.theme.RecRed

@Composable
fun AdjustableSplitLayout(
    splitRatio: Float,
    onSplitRatioChange: (Float) -> Unit,
    isRecording: Boolean,
    isFullScreenBottom: Boolean,
    topContent: @Composable () -> Unit,
    bottomContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    if (isFullScreenBottom) {
        Box(modifier = modifier.fillMaxSize()) {
            bottomContent()
        }
    } else {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val dividerHeightPx = with(density) { 48.dp.toPx() }
            val contentHeightPx = (constraints.maxHeight.toFloat() - dividerHeightPx).coerceAtLeast(1f)

            val latestSplitRatio = rememberUpdatedState(splitRatio)
            val latestOnSplitRatioChange = rememberUpdatedState(onSplitRatioChange)

            Column(modifier = Modifier.fillMaxSize()) {
                // TOP SECTION
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(splitRatio.coerceIn(0.25f, 0.75f))
                ) {
                    topContent()
                }

                // 48dp draggable divider touch target.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(if (isRecording) RecRed.copy(alpha = 0.3f) else CyanPrimary.copy(alpha = 0.2f))
                        .pointerInput(contentHeightPx, isRecording) {
                            if (!isRecording) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    if (contentHeightPx > 0f) {
                                        val deltaRatio = dragAmount.y / contentHeightPx
                                        val newRatio = (latestSplitRatio.value + deltaRatio).coerceIn(0.25f, 0.75f)
                                        latestOnSplitRatioChange.value(newRatio)
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    HorizontalDivider(
                        thickness = 3.dp,
                        color = if (isRecording) RecRed else CyanPrimary
                    )
                    Box(
                        modifier = Modifier
                            .height(6.dp)
                            .fillMaxWidth(0.18f)
                            .background(if (isRecording) RecRed else CyanPrimary, CircleShape)
                    )
                }

                // BOTTOM SECTION
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight((1.0f - splitRatio).coerceIn(0.25f, 0.75f))
                ) {
                    bottomContent()
                }
            }
        }
    }
}
