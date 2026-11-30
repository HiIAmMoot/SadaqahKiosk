package com.sadaqah.kiosk.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * @notice Finds the largest stepped size accepted by [fits].
 * @dev Returns [minSp] when no stepped size down from [maxSp] fits.
 */
fun largestFittingSize(
    maxSp: Float,
    minSp: Float,
    stepSp: Float,
    fits: (Float) -> Boolean
): Float {
    var size = maxSp
    while (size >= minSp) {
        if (fits(size)) return size
        size -= stepSp
    }
    return minSp
}

/**
 * @notice Measures every line and returns a font size that keeps them on one line when possible.
 * @dev A fixed 1sp decrement preserves the design size when possible; the result can be [minSp] and
 *      still clip if a line is wider than [maxWidthPx] even at that minimum.
 */
fun fittedFontSize(
    lines: List<String>,
    style: TextStyle,
    maxWidthPx: Int,
    measurer: TextMeasurer,
    minSp: Float
): TextUnit {
    require(style.fontSize.type == TextUnitType.Sp) { "style.fontSize must use sp" }
    val maxSp = style.fontSize.value
    val fittedSp = largestFittingSize(maxSp, minSp, 1f) { fontSize ->
        val measuredStyle = style.copy(fontSize = fontSize.sp)
        lines.all { line ->
            measurer.measure(
                text = AnnotatedString(line),
                style = measuredStyle,
                softWrap = false,
                maxLines = 1
            ).size.width <= maxWidthPx
        }
    }
    return fittedSp.sp
}

/**
 * @notice Displays [lines] centered, shrinking the shared font size only when a line exceeds the width.
 * @dev Each Text fills the available width so centered alignment also works for right-to-left scripts.
 */
/**
 * @notice Displays [lines] centered, shrinking the shared font size only when a line exceeds width.
 * @dev A line wider than the box at [minSp] is clipped.
 */
@Composable
fun FitLines(
    lines: List<String>,
    style: TextStyle,
    modifier: Modifier = Modifier,
    minSp: Float = 12f,
    onFontSizeCalculated: (TextUnit) -> Unit = {},
    onLineLayout: (String, TextLayoutResult) -> Unit = { _, _ -> }
) {
    BoxWithConstraints(modifier = modifier) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val drawStyle = LocalTextStyle.current.merge(style)
        val fontSize = remember(lines, drawStyle, maxWidth, density, minSp) {
            fittedFontSize(
                lines = lines,
                style = drawStyle,
                maxWidthPx = with(density) { maxWidth.roundToPx() },
                measurer = measurer,
                minSp = minSp
            )
        }
        SideEffect { onFontSizeCalculated(fontSize) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            lines.forEach { line ->
                Text(
                    text = line,
                    modifier = Modifier.fillMaxWidth(),
                    style = drawStyle.copy(fontSize = fontSize),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    onTextLayout = { onLineLayout(line, it) }
                )
            }
        }
    }
}

/**
 * @notice Displays text centered, shrinking only enough to keep every word intact on a line.
 * @dev A single word still wider than the box at [minSp] is broken by the line breaker.
 */
@Composable
fun FitWordsText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    minSp: Float = 12f,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null
) {
    BoxWithConstraints(modifier = modifier) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val drawStyle = LocalTextStyle.current.merge(style)
        val words = remember(text) { text.split(Regex("\\s+")).filter { it.isNotEmpty() } }
        val fontSize = remember(text, drawStyle, maxWidth, density, minSp) {
            fittedFontSize(
                lines = words,
                style = drawStyle,
                maxWidthPx = with(density) { maxWidth.roundToPx() },
                measurer = measurer,
                minSp = minSp
            )
        }
        val fontSizeRatio = fontSize.value / drawStyle.fontSize.value
        val fittedStyle = drawStyle.copy(
            fontSize = fontSize,
            lineHeight = if (drawStyle.lineHeight.type == TextUnitType.Sp) {
                drawStyle.lineHeight * fontSizeRatio
            } else {
                drawStyle.lineHeight
            }
        )
        Text(
            text = text,
            modifier = Modifier.fillMaxWidth(),
            style = fittedStyle,
            textAlign = TextAlign.Center,
            onTextLayout = onTextLayout ?: {}
        )
    }
}
