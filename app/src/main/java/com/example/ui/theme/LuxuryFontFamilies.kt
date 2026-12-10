package com.example.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.example.R

val PlayfairDisplayFontFamily = FontFamily(
    Font(R.font.playfair_display, FontWeight.Normal)
)

val MontserratFontFamily = FontFamily(
    Font(R.font.montserrat, FontWeight.Normal)
)

val RobotoFontFamily = FontFamily(
    Font(R.font.roboto, FontWeight.Normal)
)

val OpenSansFontFamily = FontFamily(
    Font(R.font.open_sans, FontWeight.Normal)
)

val QuicksandFontFamily = FontFamily(
    Font(R.font.quicksand, FontWeight.Normal)
)

val RobotoSlabFontFamily = FontFamily(
    Font(R.font.roboto_slab, FontWeight.Normal)
)

val PacificoFontFamily = FontFamily(
    Font(R.font.pacifico, FontWeight.Normal)
)

val CinzelFontFamily = FontFamily(
    Font(R.font.cinzel, FontWeight.Normal)
)

val UrduNastaliqFontFamily = FontFamily(
    Font(R.font.noto_nastaliq_urdu, FontWeight.Normal)
)

val UrduNaskhFontFamily = FontFamily(
    Font(R.font.noto_naskh_arabic, FontWeight.Normal)
)

val AvailableFontFamilies = mapOf(
    "Cinzel" to CinzelFontFamily,
    "Playfair Display" to PlayfairDisplayFontFamily,
    "Montserrat" to MontserratFontFamily,
    "Roboto" to RobotoFontFamily,
    "Open Sans" to OpenSansFontFamily,
    "Quicksand" to QuicksandFontFamily,
    "Roboto Slab" to RobotoSlabFontFamily,
    "Pacifico" to PacificoFontFamily,
    "Noto Nastaliq Urdu" to UrduNastaliqFontFamily,
    "Noto Naskh Arabic" to UrduNaskhFontFamily
)

fun resolveDisplayFontFamilyForLanguage(
    languageCode: String?,
    preferCompactUi: Boolean = false
): FontFamily? {
    val norm = languageCode?.trim()?.lowercase().orEmpty()
    return if (norm == "ur" || norm == "urdu" || norm.startsWith("ur-") || norm.startsWith("ur_")) {
        if (preferCompactUi) UrduNaskhFontFamily else UrduNastaliqFontFamily
    } else {
        null
    }
}

fun applyLanguageTypography(
    base: androidx.compose.ui.text.TextStyle,
    languageCode: String?,
    preferCompactUi: Boolean = false
): androidx.compose.ui.text.TextStyle {
    val norm = languageCode?.trim()?.lowercase().orEmpty()
    val isUrdu = norm == "ur" || norm == "urdu" || norm.startsWith("ur-") || norm.startsWith("ur_")
    if (!isUrdu) return base
    val fontSizeSp = if (base.fontSize.value.isNaN() || base.fontSize.value <= 0f) 15f else base.fontSize.value
    val targetLineHeight = androidx.compose.ui.unit.TextUnit(
        (fontSizeSp * if (preferCompactUi) 1.55f else 1.85f),
        androidx.compose.ui.unit.TextUnitType.Sp
    )
    val resolvedLineHeight = if (
        base.lineHeight.value.isNaN() || base.lineHeight.value < targetLineHeight.value
    ) {
        targetLineHeight
    } else {
        base.lineHeight
    }
    return base.copy(
        fontFamily = if (preferCompactUi) UrduNaskhFontFamily else UrduNastaliqFontFamily,
        lineHeight = resolvedLineHeight,
        textAlign = androidx.compose.ui.text.style.TextAlign.Right,
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = true)
    )
}

