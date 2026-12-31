package com.raju.vaultx.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Sleek flat YouTube-style seek bar: thin grey inactive track, vibrant red active track,
 * and a crisp solid red circular thumb dot with smooth tap & drag scrubbing.
 */
@Composable
fun RedDotSeekBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
    trackHeight: Dp = 3.5.dp,
    thumbRadius: Dp = 7.dp,
    activeColor: Color = Color(0xFFFF0033),
    inactiveColor: Color = Color(0x889E9E9E)
) {
    val clamped = value.coerceIn(0f, 1f)
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }

    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1).toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    latestOnChange(frac)
                    latestOnFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        latestOnChange((offset.x / widthPx).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        isDragging = false
                        latestOnFinished()
                    },
                    onDragCancel = {
                        isDragging = false
                        latestOnFinished()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        latestOnChange((change.position.x / widthPx).coerceIn(0f, 1f))
                    }
                )
            }
    ) {
        val centerY = size.height / 2f
        val r = if (isDragging) thumbRadius.toPx() * 1.28f else thumbRadius.toPx()
        val startX = r
        val endX = (size.width - r).coerceAtLeast(startX + 1f)
        val thumbX = startX + (endX - startX) * clamped
        val stroke = trackHeight.toPx()

        // Inactive full track
        drawLine(
            color = inactiveColor,
            start = Offset(startX, centerY),
            end = Offset(endX, centerY),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )

        // Active red track
        if (thumbX > startX) {
            drawLine(
                color = activeColor,
                start = Offset(startX, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }

        // Solid crisp red dot thumb
        drawCircle(
            color = activeColor,
            radius = r,
            center = Offset(thumbX, centerY)
        )
    }
}
