package com.coblax.examlock.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.coblax.examlock.R

/**
 * Roboto shipped inside the app (taken from the Android 9 system image, Apache 2.0), so phone
 * theme fonts (Samsung, Xiaomi, Vivo, Oppo themes) do not restyle CBX Lock. SemiBold resolves
 * to Bold, as it already did with the system Roboto on Android 7-11.
 */
internal val BundledAppFontFamily = FontFamily(
    Font(R.font.roboto_regular, FontWeight.Normal),
    Font(R.font.roboto_medium, FontWeight.Medium),
    Font(R.font.roboto_bold, FontWeight.Bold)
)

/**
 * Largest text scale the app follows. Bigger phone settings (up to 2x on Android 14+) pushed
 * controls off the screen; the exam page in the WebView is not affected.
 */
internal const val AppMaxFontScale = 1.3f
