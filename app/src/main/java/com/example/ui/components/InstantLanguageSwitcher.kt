package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.SupportedLanguage
import com.example.util.MultilingualExamManager

/**
 * High-contrast, 1-tap instant segmented language switcher for MCQ Reading & Notifications.
 * Dynamically displays ONLY the 2 supported languages configured for the active examination
 * (e.g., [ తెలుగు ] [ English ] or [ हिंदी ] [ English ]).
 */
@Composable
fun InstantLanguageSwitcher(
    supportedLanguages: List<SupportedLanguage>,
    selectedLanguageCode: String,
    accentColor: Color = Color(0xFF2563EB),
    compact: Boolean = false,
    modifier: Modifier = Modifier,
    onLanguageSelected: (String) -> Unit
) {
    val visibleLanguages = remember(supportedLanguages) {
        supportedLanguages.distinctBy { it.code }.take(2)
    }
    if (visibleLanguages.isEmpty()) return

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFFF1F5F9),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.25f)),
        shadowElevation = if (compact) 1.dp else 2.dp,
        modifier = modifier.testTag("mcq_language_switcher")
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            visibleLanguages.forEach { lang ->
                val isSelected = lang.code.equals(selectedLanguageCode, ignoreCase = true)
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) accentColor else Color.Transparent,
                    animationSpec = tween(160),
                    label = "LangChipBg"
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) Color.White else Color(0xFF334155),
                    animationSpec = tween(160),
                    label = "LangChipFg"
                )

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = bgColor,
                    modifier = Modifier
                        .defaultMinSize(minWidth = if (compact) 64.dp else 92.dp, minHeight = if (compact) 34.dp else 40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .testTag("lang_switch_${lang.code}")
                        .clickable { onLanguageSelected(lang.code) }
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = if (compact) 10.dp else 14.dp,
                            vertical = if (compact) 6.dp else 8.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isSelected && !compact) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text(
                            text = lang.nativeLabel,
                            color = contentColor,
                            fontSize = if (compact) 12.sp else 13.5.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Settings card allowing users to switch their preferred reading language
 * or switch the active unified examination profile anytime.
 */
@Composable
fun MultilingualExamLanguageSettingsCard(
    onOpenWelcomeLanguagePicker: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val allExams by MultilingualExamManager.unifiedExams.collectAsState()
    val activeExamId by MultilingualExamManager.activeExamId.collectAsState()
    val selectedLangCode by MultilingualExamManager.selectedLanguageCode.collectAsState()

    val activeExam = remember(allExams, activeExamId) {
        allExams.firstOrNull { it.examId == activeExamId } ?: allExams.first()
    }
    val supportedLanguages = remember(activeExam) {
        MultilingualExamManager.getSupportedLanguagesForExam(activeExam.examId)
    }
    val accent = Color(activeExam.accentColorHex)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.28f)),
        shadowElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_multilingual_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = "Preferred Language",
                            tint = accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Preferred Exam Language",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            text = "${activeExam.name} • ${supportedLanguages.joinToString(" + ") { it.nativeLabel }}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF475569),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (onOpenWelcomeLanguagePicker != null) {
                    TextButton(
                        onClick = onOpenWelcomeLanguagePicker,
                        modifier = Modifier.testTag("settings_open_language_welcome_btn")
                    ) {
                        Text(
                            text = "Full Picker",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                }
            }

            // Two Supported Language Cards for the Active Unified Exam
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                supportedLanguages.forEach { lang ->
                    val isSelected = lang.code.equals(selectedLangCode, ignoreCase = true)
                    Surface(
                        onClick = {
                            MultilingualExamManager.setSelectedLanguage(context, lang.code, activeExam.examId)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) accent.copy(alpha = 0.10f) else Color(0xFFF8FAFC),
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) accent else Color(0xFFCBD5E1)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 56.dp)
                            .testTag("settings_lang_option_${lang.code}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = lang.nativeLabel,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (isSelected) accent else Color(0xFF0F172A)
                                )
                                Text(
                                    text = lang.englishName,
                                    fontSize = 11.sp,
                                    color = Color(0xFF64748B)
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Selected",
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
