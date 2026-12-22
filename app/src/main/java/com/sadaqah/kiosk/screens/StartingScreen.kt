package com.sadaqah.kiosk.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.sadaqah.kiosk.R
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.rememberStrings
import com.sadaqah.kiosk.responsiveDp
import com.sadaqah.kiosk.ui.KioskLogo

/** Shown while the automatic start-up login waits for SumUp: background, pattern
 *  and logo only. No text, no buttons, no settings cog. */
@Composable
fun StartingScreen(settings: Settings) {
    val strings = rememberStrings()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(settings.backgroundColor)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.pattern),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            colorFilter = ColorFilter.tint(
                Color(settings.patternColor),
                blendMode = BlendMode.Modulate
            )
        )
        if (!settings.logoUri.isNullOrBlank()) {
            val logoUri = remember(settings.logoUri) { settings.logoUri.toUri() }
            KioskLogo(
                uri = logoUri,
                contentDescription = strings.logoImage,
                size = responsiveDp(400.dp),
                modifier = Modifier.clip(RoundedCornerShape(responsiveDp(12.dp)))
            )
        }
    }
}
