package com.gireesh.camviewsplit.ui.components.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gireesh.camviewsplit.ui.theme.CyanPrimary
import com.gireesh.camviewsplit.ui.theme.RecRed

@Composable
fun AdjustableSplitLayout(
    splitRatio: Float = 0.5f,
    onSplitRatioChange: (Float) -> Unit = {},
    isRecording: Boolean = false,
    isFullScreenBottom: Boolean = false,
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
            val totalHeightPx = with(LocalDensity.current) { constraints.maxHeight.toFloat() }

            Column(modifier = Modifier.fillMaxSize()) {
                // TOP SECTION
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(splitRatio.coerceIn(0.25f, 0.75f))
                ) {
                    topContent()
                }

                // DRAGGABLE DIVIDER HANDLE
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .background(if (isRecording) RecRed.copy(alpha = 0.25f) else CyanPrimary.copy(alpha = 0.15f))
                        .clickable(enabled = !isRecording) { onSplitRatioChange(0.5f) }
                        .pointerInput(totalHeightPx, isRecording) {
                            if (!isRecording) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    if (totalHeightPx > 0f) {
                                        val deltaRatio = dragAmount.y / totalHeightPx
                                        val newRatio = (splitRatio + deltaRatio).coerceIn(0.25f, 0.75f)
                                        onSplitRatioChange(newRatio)
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    HorizontalDivider(
                        thickness = 2.dp,
                        color = if (isRecording) RecRed else CyanPrimary
                    )
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .fillMaxWidth(0.12f)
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
