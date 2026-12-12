package com.example.ui.screens

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.PremiumRainbowLoader
import com.example.ui.components.RainbowLoaderSize
import com.example.util.AnimationConfigManager
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Exact Pixel-Accurate Learning Academy Splash Screen matching reference design:
 * - Top-left tagline: "India's Largest Exam Hub" with vertical blue-magenta accent bar.
 * - Centered Learning Academy logo inside frosted rounded-square card.
 * - Title: "Learning Academy" (blue & magenta typography).
 * - Website pill: "learning-academy.in" in green/teal outlined rounded pill with globe icon and decorative side lines.
 * - Animated 12-dot rainbow circular loader.
 * - "Loading..." capsule below the loader.
 */
object LearningAcademySplashPalette {
    val WarmIvory = Color(0xFFFFF8F0)
    val PastelPeach = Color(0xFFFFD6B8)
    val SoftCoral = Color(0xFFFF8FA3)
    val PastelPink = Color(0xFFF7B7D2)
    val Lavender = Color(0xFFDCC6F5)
    val LightMint = Color(0xFFC8F0DC)
    val SkyCyan = Color(0xFF56CFE1)
    val PrimaryBlue = Color(0xFF1D4ED8)
    val AccentMagenta = Color(0xFFC026D3)
    val TealGreen = Color(0xFF10B981)
}

@Composable
fun AppSplashScreen(
    onLoadingFinished: () -> Unit,
    appName: String = "Learning Academy",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val isReducedMotion = remember(context) {
        val systemScale = try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        } catch (_: Exception) {
            1f
        }
        val masterConfig = AnimationConfigManager.getActiveEngineConfig().masterConfig
        !masterConfig.masterEnabled ||
            masterConfig.reducedMotionMode ||
            (masterConfig.respectSystemAnimatorScale && systemScale == 0f)
    }

    // Entrance animation states
    val entranceAlpha = remember { Animatable(if (isReducedMotion) 1f else 0f) }
    val entranceScale = remember { Animatable(if (isReducedMotion) 1f else 0.88f) }

    LaunchedEffect(isReducedMotion) {
        if (isReducedMotion) {
            delay(1000L)
            onLoadingFinished()
            return@LaunchedEffect
        }

        coroutineScope {
            launch {
                entranceAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing)
                )
            }
            launch {
                entranceScale.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                )
            }
        }

        // Display splash for 2200ms total before proceeding
        delay(2200L)
        onLoadingFinished()
    }

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LearningAcademySplashPalette.WarmIvory)
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                onLoadingFinished()
            }
            .testTag("learning_academy_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        // =====================================================================
        // LAYER 1: BRIGHT PREMIUM PASTEL GRADIENT CANVAS & AMBIENT WASH
        // =====================================================================
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Soft pastel rainbow wash background
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to LearningAcademySplashPalette.WarmIvory,
                        0.25f to LearningAcademySplashPalette.PastelPeach.copy(alpha = 0.45f),
                        0.50f to LearningAcademySplashPalette.PastelPink.copy(alpha = 0.40f),
                        0.75f to LearningAcademySplashPalette.SkyCyan.copy(alpha = 0.38f),
                        1.0f to LearningAcademySplashPalette.LightMint.copy(alpha = 0.45f)
                    )
                )
            )

            // Radiant corner glowing washes
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LearningAcademySplashPalette.PastelPink.copy(alpha = 0.55f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.2f, h * 0.2f),
                    radius = w * 0.7f
                ),
                center = Offset(w * 0.2f, h * 0.2f),
                radius = w * 0.7f
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LearningAcademySplashPalette.SkyCyan.copy(alpha = 0.5f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.85f, h * 0.75f),
                    radius = w * 0.75f
                ),
                center = Offset(w * 0.85f, h * 0.75f),
                radius = w * 0.75f
            )
        }

        // =====================================================================
        // LAYER 2: TOP-LEFT TAGLINE ("India's Largest Exam Hub")
        // =====================================================================
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 28.dp, top = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                LearningAcademySplashPalette.PrimaryBlue,
                                LearningAcademySplashPalette.AccentMagenta
                            )
                        )
                    )
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "India's Largest",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = LearningAcademySplashPalette.PrimaryBlue,
                    letterSpacing = 0.3.sp
                )
                Text(
                    text = "Exam Hub",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    color = LearningAcademySplashPalette.AccentMagenta,
                    letterSpacing = 0.4.sp
                )
            }
        }

        // =====================================================================
        // LAYER 3: CENTERED LOGO, TITLE, WEBSITE PILL, LOADER & LOADING CAPSULE
        // =====================================================================
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 32.dp)
                .graphicsLayer {
                    alpha = entranceAlpha.value
                    scaleX = entranceScale.value
                    scaleY = entranceScale.value
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Centered Logo Container (Frosted Rounded Square with Graduation Cap & Laurels)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(132.dp)
                    .clip(RoundedCornerShape(36.dp))
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.92f),
                                Color.White.copy(alpha = 0.78f)
                            )
                        )
                    )
                    .border(
                        width = 2.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White,
                                LearningAcademySplashPalette.PastelPeach,
                                LearningAcademySplashPalette.SkyCyan
                            )
                        ),
                        shape = RoundedCornerShape(36.dp)
                    )
            ) {
                // Inner emblem
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.School,
                        contentDescription = "Learning Academy Logo",
                        tint = LearningAcademySplashPalette.PrimaryBlue,
                        modifier = Modifier.size(64.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            // Title: "Learning Academy" with Blue-to-Magenta gradient text
            val titleAnnotated = buildAnnotatedString {
                withStyle(SpanStyle(color = LearningAcademySplashPalette.PrimaryBlue, fontWeight = FontWeight.Bold)) {
                    append("Learning ")
                }
                withStyle(SpanStyle(color = LearningAcademySplashPalette.AccentMagenta, fontWeight = FontWeight.ExtraBold)) {
                    append("Academy")
                }
            }
            Text(
                text = titleAnnotated,
                fontSize = 32.sp,
                textAlign = TextAlign.Center,
                letterSpacing = 0.5.sp,
                modifier = Modifier.testTag("splash_app_title")
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Website Pill: "learning-academy.in" with green/teal border and decorative side lines
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Left decorative line
                Box(
                    modifier = Modifier
                        .height(1.5.dp)
                        .weight(1f)
                        .background(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, LearningAcademySplashPalette.TealGreen.copy(alpha = 0.8f))
                            )
                        )
                )

                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.90f),
                    border = BorderStroke(1.5.dp, LearningAcademySplashPalette.TealGreen),
                    modifier = Modifier
                        .padding(horizontal = 14.dp)
                        .testTag("splash_website_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = null,
                            tint = LearningAcademySplashPalette.TealGreen,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "learning-academy.in",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = LearningAcademySplashPalette.TealGreen,
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                // Right decorative line
                Box(
                    modifier = Modifier
                        .height(1.5.dp)
                        .weight(1f)
                        .background(
                            brush = Brush.horizontalGradient(
                                colors = listOf(LearningAcademySplashPalette.TealGreen.copy(alpha = 0.8f), Color.Transparent)
                            )
                        )
                )
            }

            Spacer(modifier = Modifier.height(44.dp))

            // Animated 12-dot rainbow circular loader
            PremiumRainbowLoader(
                size = RainbowLoaderSize.LARGE,
                contentDesc = "Loading...",
                showHaloBackdrop = true,
                testTag = "splash_rainbow_loader"
            )

            Spacer(modifier = Modifier.height(18.dp))

            // "Loading..." capsule below the loader
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, LearningAcademySplashPalette.PastelPink),
                modifier = Modifier.testTag("splash_loading_capsule")
            ) {
                Text(
                    text = "Loading...",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LearningAcademySplashPalette.PrimaryBlue,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp)
                )
            }
        }
    }
}
