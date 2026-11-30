package com.sadaqah.kiosk

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.test.junit4.createComposeRule
import com.sadaqah.kiosk.ui.fittedFontSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CustomAmountFitTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `every language fits at the design size`() {
        lateinit var sizes: Map<Language, androidx.compose.ui.unit.TextUnit>
        composeRule.setContent {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val widthPx = with(density) { ((800.dp - 48.dp - 80.dp - 40.dp) / 3 - 48.dp).roundToPx() }
            sizes = Language.entries.associateWith { language ->
                val strings = TranslationManager.stringsFor(language)
                fittedFontSize(
                    listOf(strings.customAmountLine1, strings.customAmountLine2),
                    TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold),
                    widthPx,
                    measurer,
                    12f
                )
            }
        }
        composeRule.waitForIdle()
        Language.entries.forEach { language ->
            assertEquals("${language.code} fits at 25sp", 25.sp, sizes.getValue(language))
        }
    }

    @Test
    fun `a long word shrinks below the design size and fits`() {
        var fitted = androidx.compose.ui.unit.TextUnit.Unspecified
        var wordWidth = androidx.compose.ui.unit.IntSize.Zero
        var widthPx = 0
        composeRule.setContent {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            widthPx = with(density) { ((800.dp - 48.dp - 80.dp - 40.dp) / 3 - 48.dp).roundToPx() }
            val style = TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold)
            fitted = fittedFontSize(listOf("PERSONALIZZATO", "IMPORTO"), style, widthPx, measurer, 12f)
            wordWidth = measurer.measure(
                text = "PERSONALIZZATO",
                style = style.copy(fontSize = fitted),
                softWrap = false,
                maxLines = 1
            ).size
        }
        composeRule.waitForIdle()
        assertTrue("long word shrinks below 25sp", fitted < 25.sp)
        assertTrue("long word fits available width", wordWidth.width <= widthPx)
    }

    @Test
    fun `a line exactly at the width boundary does not shrink`() {
        var fitted = androidx.compose.ui.unit.TextUnit.Unspecified
        composeRule.setContent {
            val measurer = rememberTextMeasurer()
            val style = TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold)
            val exactWidth = measurer.measure(
                text = "BEDRAG",
                style = style,
                softWrap = false,
                maxLines = 1
            ).size.width
            fitted = fittedFontSize(listOf("BEDRAG"), style, exactWidth, measurer, 12f)
        }
        composeRule.waitForIdle()
        assertEquals(25.sp, fitted)
    }
}
