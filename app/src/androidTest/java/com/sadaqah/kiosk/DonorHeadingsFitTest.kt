package com.sadaqah.kiosk

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.screens.CustomAmountNumpadScreen
import com.sadaqah.kiosk.screens.DonationGridScreen
import com.sadaqah.kiosk.screens.MaintenanceScreen
import com.sadaqah.kiosk.screens.NoInternetScreen
import com.sadaqah.kiosk.screens.ThankYouScreen
import com.sadaqah.kiosk.ui.theme.SadaqahKioskTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DonorHeadingsFitTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val settings = Settings(useArabicThankYou = false)
    private val heading = mutableStateOf<(@androidx.compose.runtime.Composable () -> Unit)?>(null)
    private val layouts = mutableStateMapOf<String, TextLayoutResult>()

    @After
    fun resetLanguage() {
        TranslationManager.setLanguage(Language.DUTCH)
    }

    @Test
    fun `every localized donor heading wraps only between words`() {
        val splitWords = mutableListOf<String>()
        composeRule.setContent {
            SadaqahKioskTheme {
                androidx.compose.foundation.layout.Box(Modifier.width(800.dp)) {
                    heading.value?.invoke()
                }
            }
        }

        Language.entries.forEach { language ->
            TranslationManager.setLanguage(language)
            listOf(
                "noInternet" to @androidx.compose.runtime.Composable {
                    NoInternetScreen(
                        settings,
                        onOpenSettings = {},
                        onHeadingTextLayout = { layouts["noInternet"] = it }
                    )
                },
                "maintenance" to @androidx.compose.runtime.Composable {
                    MaintenanceScreen(
                        settings,
                        onTitleTextLayout = { layouts["maintenance"] = it },
                        onPleaseWaitTextLayout = { layouts["pleaseWait"] = it }
                    )
                },
                "chooseAmount" to @androidx.compose.runtime.Composable {
                    DonationGridScreen({}, {}, settings, {}, {}, onHeadingTextLayout = { layouts["chooseAmount"] = it })
                },
                "enterAmount" to @androidx.compose.runtime.Composable {
                    CustomAmountNumpadScreen("25", {}, {}, {}, settings, onHeadingTextLayout = { layouts["enterAmount"] = it })
                },
                "thankYou" to @androidx.compose.runtime.Composable {
                    ThankYouScreen(settings, onHeadingTextLayout = { layouts["thankYou"] = it })
                }
            ).forEach { (name, content) ->
                layouts.remove(name)
                if (name == "maintenance") layouts.remove("pleaseWait")
                heading.value = content
                composeRule.waitForIdle()
                val result = requireNotNull(layouts[name]) { "${language.code} $name layout not reported" }
                val text = result.layoutInput.text.text
                for (line in 0 until result.lineCount - 1) {
                    val lineEnd = result.getLineEnd(line, visibleEnd = false)
                    if (!text[lineEnd - 1].isWhitespace() && !text[lineEnd].isWhitespace()) {
                        splitWords += "${language.code} $name line $line split a word in '$text' at $lineEnd"
                    }
                }
                if (name == "maintenance") {
                    val pleaseWait = requireNotNull(layouts["pleaseWait"]) {
                        "${language.code} pleaseWait layout not reported"
                    }
                    val pleaseWaitText = pleaseWait.layoutInput.text.text
                    for (line in 0 until pleaseWait.lineCount - 1) {
                        val lineEnd = pleaseWait.getLineEnd(line, visibleEnd = false)
                        if (!pleaseWaitText[lineEnd - 1].isWhitespace() && !pleaseWaitText[lineEnd].isWhitespace()) {
                            splitWords += "${language.code} pleaseWait line $line split a word in '$pleaseWaitText' at $lineEnd"
                        }
                    }
                }
            }
        }
        assertTrue(splitWords.joinToString("\n"), splitWords.isEmpty())
    }
}
