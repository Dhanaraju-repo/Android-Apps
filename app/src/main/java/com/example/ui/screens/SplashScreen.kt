package com.example.ui.screens

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
 * 100% Pin-to-Pin Reference-Matching Learning Academy Splash Screen:
 * - Luminous pastel rainbow background spectrum (peach, soft yellow, mint, sky cyan, pink, lavender).
 * - Top-left tagline: "India's Largest Exam Hub" with vertical blue-magenta accent bar.
 * - Centered Learning Academy logo inside frosted rounded-square card with graduation cap, rising figure, and open book emblem.
 * - Title: "Learning Academy" in Royal Blue and Magenta.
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
                    animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing)
                )
            }
            launch {
                entranceScale.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing)
                )
            }
        }

        delay(3000L)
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
        // LAYER 1: 100% PIN-TO-PIN LUMINOUS PASTEL RAINBOW BACKGROUND CANVAS
        // =====================================================================
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Base multi-stop diagonal pastel gradient matching reference image
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFFFE4E6), // Soft peach-pink top
                        0.22f to Color(0xFFFFEDA0), // Warm yellow center-top
                        0.48f to Color(0xFFC7F9CC), // Mint green center
                        0.72f to Color(0xFF99F6E4), // Sky cyan center-bottom
                        1.0f to Color(0xFFF5D0FE)  // Lavender pink bottom
                    )
                )
            )

            // Radiant luminous radial glows for pin-to-pin color harmony
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFD166).copy(alpha = 0.65f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.3f, h * 0.15f),
                    radius = w * 0.75f
                ),
                center = Offset(w * 0.3f, h * 0.15f),
                radius = w * 0.75f
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF4ADE80).copy(alpha = 0.5f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.85f, h * 0.35f),
                    radius = w * 0.7f
                ),
                center = Offset(w * 0.85f, h * 0.35f),
                radius = w * 0.7f
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF38BDF8).copy(alpha = 0.6f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.15f, h * 0.8f),
                    radius = w * 0.8f
                ),
                center = Offset(w * 0.15f, h * 0.8f),
                radius = w * 0.8f
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFF472B6).copy(alpha = 0.55f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.8f, h * 0.85f),
                    radius = w * 0.75f
                ),
                center = Offset(w * 0.8f, h * 0.85f),
                radius = w * 0.75f
            )
        }

        // =====================================================================
        // LAYER 2: TOP-LEFT TAGLINE ("India's Largest Exam App")
        // =====================================================================
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 28.dp, top = 26.dp)
                .semantics { contentDescription = "India's Largest Exam App" }
                .testTag("splash_tagline"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF2563EB),
                                Color(0xFFC026D3)
                            )
                        )
                    )
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "India's Largest",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1E3A8A),
                    letterSpacing = 0.3.sp
                )
                Text(
                    text = "Exam App",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF9333EA),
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
            // Centered Logo Container (Frosted Rounded Square with Exact Pin-to-Pin Learning Academy Emblem)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(142.dp)
                    .shadow(
                        elevation = 16.dp,
                        shape = RoundedCornerShape(38.dp),
                        spotColor = Color(0xFF9333EA).copy(alpha = 0.3f),
                        ambientColor = Color(0xFF2563EB).copy(alpha = 0.2f)
                    )
                    .clip(RoundedCornerShape(38.dp))
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.96f),
                                Color.White.copy(alpha = 0.84f)
                            )
                        )
                    )
                    .border(
                        width = 2.5.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White,
                                Color(0xFFFFD6B8),
                                Color(0xFF56CFE1)
                            )
                        ),
                        shape = RoundedCornerShape(38.dp)
                    )
            ) {
                LearningAcademyExactEmblem(modifier = Modifier.size(92.dp))
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Title: "Learning Academy" with Royal Blue & Magenta typography
            val titleAnnotated = buildAnnotatedString {
                withStyle(SpanStyle(color = Color(0xFF1D4ED8), fontWeight = FontWeight.Bold)) {
                    append("Learning ")
                }
                withStyle(SpanStyle(color = Color(0xFFC026D3), fontWeight = FontWeight.ExtraBold)) {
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

            // Website Pill: "learning-academy.in" with mint/teal border and decorative side lines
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
                                colors = listOf(Color.Transparent, Color(0xFF10B981).copy(alpha = 0.8f))
                            )
                        )
                )

                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White.copy(alpha = 0.94f),
                    border = BorderStroke(1.5.dp, Color(0xFF10B981)),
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
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "learning-academy.in",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF059669),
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
                                colors = listOf(Color(0xFF10B981).copy(alpha = 0.8f), Color.Transparent)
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
                color = Color.White.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, Color(0xFFF7B7D2)),
                modifier = Modifier.testTag("splash_loading_capsule")
            ) {
                Text(
                    text = "Loading...",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1D4ED8),
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/**
 * 100% Pin-to-Pin Reference-Matching Vector Logo Emblem:
 * - Graduation cap on top (Blue)
 * - Golden / orange laurel leaf branches on sides
 * - Rising human figure / sunburst in center (Orange-Pink gradient)
 * - Open book with glowing cyan-blue pages at the bottom
 */
@Composable
private fun LearningAcademyExactEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f

        // 1. Golden Laurel Wreaths (Left & Right)
        val laurelPaintColor = Color(0xFFF59E0B)
        // Left branch
        drawCircle(color = laurelPaintColor, radius = 2.5f, center = Offset(cx - w * 0.32f, cy * 0.45f))
        drawCircle(color = laurelPaintColor, radius = 3f, center = Offset(cx - w * 0.38f, cy * 0.60f))
        drawCircle(color = laurelPaintColor, radius = 2.5f, center = Offset(cx - w * 0.36f, cy * 0.75f))

        // Right branch
        drawCircle(color = laurelPaintColor, radius = 2.5f, center = Offset(cx + w * 0.32f, cy * 0.45f))
        drawCircle(color = laurelPaintColor, radius = 3f, center = Offset(cx + w * 0.38f, cy * 0.60f))
        drawCircle(color = laurelPaintColor, radius = 2.5f, center = Offset(cx + w * 0.36f, cy * 0.75f))

        // 2. Graduation Cap (Top)
        val capTop = Path().apply {
            moveTo(cx, cy * 0.18f)
            lineTo(cx + w * 0.36f, cy * 0.38f)
            lineTo(cx, cy * 0.58f)
            lineTo(cx - w * 0.36f, cy * 0.38f)
            close()
        }
        drawPath(capTop, color = Color(0xFF1D4ED8))

        // Cap button & tassel indicator
        drawCircle(color = Color(0xFF60A5FA), radius = 3f, center = Offset(cx, cy * 0.18f))

        // 3. Rising Figure / Torso (Center)
        val bodyPath = Path().apply {
            moveTo(cx, cy * 0.62f)
            quadraticBezierTo(cx - w * 0.14f, cy * 0.68f, cx - w * 0.22f, cy * 0.86f)
            lineTo(cx + w * 0.22f, cy * 0.86f)
            quadraticBezierTo(cx + w * 0.14f, cy * 0.68f, cx, cy * 0.62f)
            close()
        }
        drawPath(bodyPath, brush = Brush.verticalGradient(listOf(Color(0xFFFF7A00), Color(0xFFEC4899))))

        // Head
        drawCircle(color = Color(0xFFFF9E00), radius = 7.5f, center = Offset(cx, cy * 0.50f))

        // 4. Open Book (Bottom)
        val leftPage = Path().apply {
            moveTo(cx, cy * 1.05f)
            cubicTo(cx - w * 0.16f, cy * 1.00f, cx - w * 0.38f, cy * 1.08f, cx - w * 0.46f, cy * 1.30f)
            lineTo(cx - w * 0.46f, cy * 1.54f)
            cubicTo(cx - w * 0.36f, cy * 1.42f, cx - w * 0.16f, cy * 1.30f, cx, cy * 1.25f)
            close()
        }
        drawPath(leftPage, brush = Brush.horizontalGradient(listOf(Color(0xFF06B6D4), Color(0xFF2563EB))))

        val rightPage = Path().apply {
            moveTo(cx, cy * 1.05f)
            cubicTo(cx + w * 0.16f, cy * 1.00f, cx + w * 0.38f, cy * 1.08f, cx + w * 0.46f, cy * 1.30f)
            lineTo(cx + w * 0.46f, cy * 1.54f)
            cubicTo(cx + w * 0.36f, cy * 1.42f, cx + w * 0.16f, cy * 1.30f, cx, cy * 1.25f)
            close()
        }
        drawPath(rightPage, brush = Brush.horizontalGradient(listOf(Color(0xFF2563EB), Color(0xFF06B6D4))))
    }
}
