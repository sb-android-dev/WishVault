package com.sbdev.example.mywishlist.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sbdev.example.mywishlist.R

/** The app's only typeface (bundled, SIL OFL 1.1 — see assets/licenses). */
val PlusJakartaSans = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = PlusJakartaSans,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking.em,
)

/** Type scale from DESIGN.md, mapped onto Material 3 roles. */
val AppTypography = Typography(
    displayLarge = style(44, 52, FontWeight.Bold, -0.02),       // display-lg
    displayMedium = style(36, 44, FontWeight.Bold, -0.015),     // display-md
    displaySmall = style(32, 40, FontWeight.SemiBold),                    // headline-lg
    headlineLarge = style(32, 40, FontWeight.SemiBold),                   // headline-lg
    headlineMedium = style(26, 32, FontWeight.SemiBold),                  // headline-lg-mobile
    headlineSmall = style(22, 28, FontWeight.SemiBold),                   // headline-md
    titleLarge = style(22, 28, FontWeight.SemiBold),                      // headline-md
    titleMedium = style(16, 24, FontWeight.SemiBold),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),                         // body-lg
    bodyMedium = style(14, 20, FontWeight.Normal),                        // body-md
    bodySmall = style(12, 16, FontWeight.Normal),                         // body-sm
    labelLarge = style(14, 20, FontWeight.SemiBold, 0.01),      // label-lg
    labelMedium = style(12, 16, FontWeight.SemiBold, 0.02),     // label-md
    labelSmall = style(11, 14, FontWeight.Medium, 0.03),        // label-sm
)

/** "financial-total" from DESIGN.md: wishlist totals and other headline money values. */
val FinancialTotal = style(28, 34, FontWeight.Bold, -0.01)
