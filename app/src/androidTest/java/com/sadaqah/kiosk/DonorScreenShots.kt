package com.sadaqah.kiosk

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.rememberStrings
import com.sadaqah.kiosk.screens.CustomAmountNumpadScreen
import com.sadaqah.kiosk.screens.DonationGridScreen
import com.sadaqah.kiosk.screens.MaintenanceScreen
import com.sadaqah.kiosk.screens.NoInternetScreen
import com.sadaqah.kiosk.screens.ThankYouScreen
import com.sadaqah.kiosk.screens.DisclosureScreen
import com.sadaqah.kiosk.telemetry.DisclosureView
import com.sadaqah.kiosk.ui.theme.SadaqahKioskTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Renders every donor-facing screen in every language and saves a PNG per
 * screen, so translation length can be checked by eye on a real device.
 * Not an assertion test: run it, then pull the files.
 *
 *   gradlew :app:installDebug :app:installDebugAndroidTest
 *   adb shell am instrument -w -e class com.sadaqah.kiosk.DonorScreenShots com.sadaqah.kiosk.test/androidx.test.runner.AndroidJUnitRunner
 *   adb pull /sdcard/Android/data/com.sadaqah.kiosk/files/donor-shots
 * Screens are rendered in SadaqahKioskTheme so bundled Inter/Noto Naskh fonts and label styles match the kiosk.
 * Do not run this on a field kiosk: it installs a debug build over the kiosk app. Don't use connectedDebugAndroidTest either: it uninstalls the app afterwards, and that deletes the shots.
 */
@RunWith(AndroidJUnit4::class)
class DonorScreenShots {

    @get:Rule
    val rule = createComposeRule()

    private val settings = Settings(useArabicThankYou = false)

    @After
    fun resetLanguage() {
        TranslationManager.setLanguage(Language.DUTCH)
    }

    private val screens: List<Pair<String, @Composable () -> Unit>> = listOf(
        "grid" to { DonationGridScreen({}, {}, settings, {}, {}) },
        "custom" to { CustomAmountNumpadScreen("25", {}, {}, {}, settings) },
        "thanks" to { ThankYouScreen(settings) },
        "maintenance" to { MaintenanceScreen(settings) },
        "nointernet" to { NoInternetScreen(settings, onOpenSettings = {}) },
        "disclosure" to {
            DisclosureScreen(
                view = DisclosureView(
                    destinationUrl = "https://example.org/collect",
                    privacyUrl = "https://example.org/privacy",
                    termsUrl = "https://example.org/terms"
                ),
                settings = settings,
                strings = rememberStrings(),
                onDismiss = {}
            )
        },
    )

    @Test
    fun captureAllLanguages() {
        val outDir = File(
            InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),
            "donor-shots"
        ).apply { mkdirs() }

        var current by mutableStateOf(screens.first().second)
        rule.setContent {
            SadaqahKioskTheme { current() }
        }

        Language.entries.forEach { language ->
            screens.forEach { (name, content) ->
                rule.runOnIdle {
                    TranslationManager.setLanguage(language)
                    current = content
                }
                rule.waitForIdle()
                val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
                File(outDir, "${language.code}-$name.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                if (name == "disclosure") {
                    repeat(8) { rule.onRoot().performTouchInput { swipeUp() } }
                    rule.waitForIdle()
                    val endBitmap = rule.onRoot().captureToImage().asAndroidBitmap()
                    File(outDir, "${language.code}-disclosure-end.png").outputStream().use {
                        endBitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
            }
        }
    }
}
