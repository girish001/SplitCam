package com.gireesh.camviewsplit.ui.components.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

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
    Column(modifier = modifier.fillMaxSize()) {
        // TOP SECTION (EXACTLY 50%)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.5f)
        ) {
            topContent()
        }

        // BOTTOM SECTION (EXACTLY 50%)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.5f)
        ) {
            bottomContent()
        }
    }
}
