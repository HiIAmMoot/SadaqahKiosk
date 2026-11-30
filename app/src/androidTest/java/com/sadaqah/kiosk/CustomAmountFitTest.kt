package com.sadaqah.kiosk

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.screens.MaintenanceScreen
import com.sadaqah.kiosk.ui.FitLines
import com.sadaqah.kiosk.ui.theme.SadaqahKioskTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CustomAmountFitTest {
    @get:Rule
    val composeRule = createComposeRule()

    // 800dp emulator width, minus DonationGridScreen's 48dp horizontal padding,
    // LazyVerticalGrid's 80dp horizontal content padding, and two 20dp column gaps.
    private val cellWidth = (800.dp - 48.dp - 80.dp - 40.dp) / 3
    private val languageState = mutableStateOf(Language.DUTCH)
    private val fittedSize = mutableStateOf(TextUnit.Unspecified)
    private val overflows = mutableStateMapOf<String, Boolean>()

    @After
    fun resetLanguage() {
        TranslationManager.setLanguage(Language.DUTCH)
    }

    @Test
    fun `every language fits at the design size with themed button typography`() {
        Language.entries.forEach { language ->
            TranslationManager.setLanguage(language)
            fittedSize.value = TextUnit.Unspecified
            overflows.clear()
            if (language == Language.entries.first()) {
                composeRule.setContent {
                    SadaqahKioskTheme {
                        Button(onClick = {}, modifier = Modifier.width(cellWidth)) {
                            val strings = TranslationManager.stringsFor(languageState.value)
                            FitLines(
                                lines = listOf(strings.customAmountLine1, strings.customAmountLine2),
                                style = TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.Black),
                                onFontSizeCalculated = { fittedSize.value = it },
                                onLineLayout = { line, result -> overflows[line] = result.didOverflowWidth }
                            )
                        }
                    }
                }
            }
            languageState.value = language
            composeRule.waitForIdle()
            assertEquals("${language.code} chosen size", 25.sp, fittedSize.value)
            // setLanguage recomposes the theme font before languageState updates; stale lines can remain in the map.
            // Check the expected keys instead of its size so those transient callbacks do not make this flaky.
            val expectedLines = listOf(
                TranslationManager.stringsFor(language).customAmountLine1,
                TranslationManager.stringsFor(language).customAmountLine2
            )
            expectedLines.forEach { line ->
                assertFalse("${language.code} $line overflowed", overflows.getValue(line))
            }
        }
    }

    @Test
    fun `a long word shrinks and the rendered themed line fits`() {
        TranslationManager.setLanguage(Language.ITALIAN)
        val fittedSize = mutableStateOf(TextUnit.Unspecified)
        val overflows = mutableStateMapOf<String, Boolean>()
        composeRule.setContent {
            SadaqahKioskTheme {
                Button(onClick = {}, modifier = Modifier.width(cellWidth)) {
                    FitLines(
                        lines = listOf("PERSONALIZZATO", "IMPORTO"),
                        style = TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.Black),
                        onFontSizeCalculated = { fittedSize.value = it },
                        onLineLayout = { line, result -> overflows[line] = result.didOverflowWidth }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertTrue("long word shrinks below design size", fittedSize.value < 25.sp)
        assertEquals(2, overflows.size)
        overflows.forEach { (line, overflow) -> assertFalse("$line overflowed", overflow) }
    }

    @Test
    fun `a line exactly at its themed width boundary keeps the design size`() {
        var fittedSize = TextUnit.Unspecified
        composeRule.setContent {
            SadaqahKioskTheme {
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val style = TextStyle(fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                val buttonStyle = MaterialTheme.typography.labelLarge.merge(style)
                val textWidthPx = measurer.measure(
                    text = AnnotatedString("BEDRAG"),
                    style = buttonStyle,
                    softWrap = false,
                    maxLines = 1
                ).size.width
                val buttonWidth = with(density) { textWidthPx.toDp() } + 48.dp
                Button(
                    onClick = {},
                    modifier = Modifier.width(buttonWidth),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 0.dp)
                ) {
                    FitLines(
                        lines = listOf("BEDRAG"),
                        style = style,
                        onFontSizeCalculated = { fittedSize = it }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(25.sp, fittedSize)
    }

    @Test
    fun `Arabic maintenance please-wait stays on one line`() {
        TranslationManager.setLanguage(Language.ARABIC)
        var layout: TextLayoutResult? = null
        composeRule.setContent {
            SadaqahKioskTheme {
                MaintenanceScreen(
                    settings = Settings(useArabicThankYou = false),
                    onPleaseWaitTextLayout = { layout = it }
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(1, layout?.lineCount)
    }
}
