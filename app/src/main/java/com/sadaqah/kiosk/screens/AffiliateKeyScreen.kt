package com.sadaqah.kiosk.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sadaqah.kiosk.AffiliateKeyRules
import com.sadaqah.kiosk.R
import com.sadaqah.kiosk.model.Settings
import com.sadaqah.kiosk.rememberStrings
import com.sadaqah.kiosk.responsiveDp
import com.sadaqah.kiosk.responsiveSp

/**
 * @notice Settings screen to view or change the saved SumUp affiliate key.
 * @dev While logged in the key is only shown masked, with a hint to log out first
 *  (AffiliateKeyRules.canEdit); logged out it is an editable field with Save. It
 *  never logs in itself: that stays on the login screen.
 */
@Composable
fun AffiliateKeyScreen(
    settings: Settings,
    savedKey: String,
    isLoggedIn: Boolean,
    onSave: (String) -> Unit,
    onBack: () -> Unit
) {
    val strings = rememberStrings()
    val border = Color(settings.buttonBorderColor)
    val button = Color(settings.buttonColor)
    var input by remember(savedKey) { mutableStateOf(savedKey) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(settings.backgroundColor))
    ) {
        Image(
            painter = painterResource(id = R.drawable.pattern),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            colorFilter = ColorFilter.tint(Color(settings.patternColor), blendMode = BlendMode.Modulate)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(responsiveDp(24.dp))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.affiliateKeySettings,
                    color = border,
                    fontSize = responsiveSp(40.0),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.buttonColors(containerColor = button),
                    shape = RoundedCornerShape(responsiveDp(10.dp)),
                    border = BorderStroke(responsiveDp(2.dp), border)
                ) {
                    Text(strings.back, color = border, fontSize = responsiveSp(14.0))
                }
            }

            Spacer(modifier = Modifier.height(responsiveDp(32.dp)))

            if (!AffiliateKeyRules.canEdit(isLoggedIn)) {
                Text(
                    text = AffiliateKeyRules.mask(savedKey),
                    color = border,
                    fontSize = responsiveSp(24.0),
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(responsiveDp(16.dp)))
                Text(
                    text = strings.affiliateKeyLogOutToEdit,
                    color = border.copy(alpha = 0.8f),
                    fontSize = responsiveSp(18.0)
                )
            } else {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(strings.affiliateKeySettings) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = border,
                        unfocusedTextColor = border,
                        focusedLabelColor = border,
                        unfocusedLabelColor = border.copy(alpha = 0.7f),
                        focusedBorderColor = border,
                        unfocusedBorderColor = border.copy(alpha = 0.5f),
                        cursorColor = border,
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(responsiveDp(16.dp)))
                Button(
                    onClick = { onSave(input) },
                    colors = ButtonDefaults.buttonColors(containerColor = button),
                    shape = RoundedCornerShape(responsiveDp(10.dp)),
                    border = BorderStroke(responsiveDp(2.dp), border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.save, color = border, fontSize = responsiveSp(20.0), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
