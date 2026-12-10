package com.sadaqah.kiosk

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.screens.AffiliateLoginScreen
import com.sadaqah.kiosk.ui.theme.SadaqahKioskTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LoginWelcomeFitTest {
    @get:Rule
    val composeRule = createComposeRule()

    // 711dp: Lenovo TB305FU field tablet (800px at 180dpi). 800dp: the layout's reference width.
    private val widthsDp = listOf(711, 800)
    private val widthDp = mutableStateOf(800)
    // Keyed by "<width>|<text>" so a late callback from the previous step cannot be mistaken for this one.
    private val layouts = mutableStateMapOf<String, TextLayoutResult>()

    @After
    fun resetLanguage() {
        TranslationManager.setLanguage(Language.DUTCH)
    }

    @Test
    fun `the welcome heading stays on one line in every language`() {
        val problems = mutableListOf<String>()
        composeRule.setContent {
            val base = LocalConfiguration.current
            val config = Configuration(base).apply {
                screenWidthDp = widthDp.value
                screenHeightDp = 1200
            }
            CompositionLocalProvider(LocalConfiguration provides config) {
                SadaqahKioskTheme {
                    Box(Modifier.requiredSize(widthDp.value.dp, 1200.dp)) {
                        AffiliateLoginScreen(
                            affiliateKey = "",
                            showKeyField = true,
                            onKeyChange = {},
                            onLogin = {},
                            authenticate = {},
                            connectCardReader = {},
                            onSettingsClick = {},
                            settings = Settings(),
                            onWelcomeTextLayout = { layouts["${widthDp.value}|${it.layoutInput.text.text}"] = it }
                        )
                    }
                }
            }
        }

        widthsDp.forEach { width ->
            Language.entries.forEach { language ->
                val text = TranslationManager.stringsFor(language).welcome
                val key = "$width|$text"
                layouts.remove(key)
                widthDp.value = width
                TranslationManager.setLanguage(language)
                // The language reaches the screen through a StateFlow, so wait for this exact layout.
                runCatching { composeRule.waitUntil(timeoutMillis = 5_000) { layouts.containsKey(key) } }
                composeRule.waitForIdle()
                val result = layouts[key]
                if (result == null) {
                    problems += "${language.code} at ${width}dp: welcome layout not reported"
                } else if (result.lineCount != 1 || result.didOverflowWidth) {
                    problems += "${language.code} at ${width}dp: '$text' took ${result.lineCount} lines" +
                        if (result.didOverflowWidth) " and overflowed" else ""
                }
            }
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
