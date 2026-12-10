package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.CurrentAffair
import com.example.model.SupportedLanguageCatalog
import com.example.ui.components.AppFhdImage
import com.example.ui.components.InstantLanguageSwitcher
import com.example.ui.components.LightStatusBarIcons
import com.example.ui.theme.applyLanguageTypography
import com.example.util.ExternalArticleUtils
import com.example.util.MultilingualExamManager

/**
 * Clean native External Article Reader with 3-Language Switcher (English [default],
 * State Mother Tongue, and Urdu RTL) and strict Admin translation approval gate.
 * Unnecessary in-app WebView panel has been removed; external source links open cleanly
 * in the user's device browser.
 */
@Composable
fun ExternalArticleReaderScreen(
    article: CurrentAffair,
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    LightStatusBarIcons()
    val context = LocalContext.current
    val activeAppId by SampleData.currentActiveAppId
    val visibilityConfig by MultilingualExamManager.visibilityConfig.collectAsState()
    val targetUrl = remember(article.id, article.externalUrl, article.sourceUrl) {
        article.externalUrl.ifBlank { article.sourceUrl.orEmpty() }.trim()
    }
    val sourceLabel = remember(article.sourceWebsiteName, targetUrl) {
        article.sourceWebsiteName.trim().ifBlank {
            ExternalArticleUtils.extractDisplayHost(targetUrl).ifBlank { "External Source" }
        }
    }
    val displayHost = remember(targetUrl) {
        ExternalArticleUtils.extractDisplayHost(targetUrl)
    }

    val readerLanguages = remember(activeAppId, visibilityConfig) {
        MultilingualExamManager.getReaderLanguagesForExam(activeAppId, respectStudentVisibility = true)
    }
    var selectedLangCode by remember(article.id) { mutableStateOf("en") }
    LaunchedEffect(readerLanguages) {
        if (readerLanguages.none { it.code.equals(selectedLangCode, ignoreCase = true) }) {
            selectedLangCode = "en"
        }
    }

    val effectiveLangCode = remember(article, selectedLangCode, activeAppId, visibilityConfig) {
        article.resolveStudentLanguageCode(selectedLangCode, appIdOverride = activeAppId)
    }
    val isPendingApproval = remember(article, selectedLangCode, effectiveLangCode, activeAppId, visibilityConfig) {
        selectedLangCode != "en" &&
            MultilingualExamManager.isLanguageVisibleForStudent(activeAppId, selectedLangCode) &&
            !effectiveLangCode.equals(selectedLangCode, ignoreCase = true)
    }
    val displayTitle = remember(article, effectiveLangCode) {
        article.resolveLocalizedTitle(effectiveLangCode)
    }
    val displaySummary = remember(article, effectiveLangCode) {
        article.resolveLocalizedSummary(effectiveLangCode)
    }
    val requestedLangSpec = remember(selectedLangCode) {
        SupportedLanguageCatalog.findByCode(selectedLangCode)
    }
    val effectiveLangSpec = remember(effectiveLangCode) {
        SupportedLanguageCatalog.findByCode(effectiveLangCode)
    }

    fun openInExternalBrowser() {
        if (!ExternalArticleUtils.isValidHttpUrl(targetUrl)) {
            Toast.makeText(context, "External article URL is invalid.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(context, "No browser app found to open this link.", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler { onBack() }

    Scaffold(
        containerColor = CaPalette.IvoryBg,
        topBar = {
            CaFullScreenTopBar(
                title = displayTitle,
                eyebrow = "$sourceLabel • EXTERNAL ARTICLE",
                onBack = onBack,
                onHome = onHome,
                testTagPrefix = "ca_external_reader",
                trailingAction = {
                    IconButton(
                        onClick = { openInExternalBrowser() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("ca_external_reader_open_browser_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open original article in external browser",
                            tint = CaPalette.Emerald
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .testTag("ca_external_reader_container")
        ) {
            // Source Attribution & Compact 3-Language Switcher Bar (EN | Mother Tongue | اردو)
            Surface(
                color = Color(0xFFEEF2FF),
                border = BorderStroke(0.5.dp, Color(0xFFC7D2FE)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            tint = Color(0xFF3730A3),
                            modifier = Modifier.size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Source: $sourceLabel",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF1E1B4B),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = listOfNotNull(
                                    displayHost.takeIf { it.isNotBlank() },
                                    article.category.takeIf { it.isNotBlank() },
                                    "${article.month} ${article.year}".trim().takeIf { it.isNotBlank() }
                                ).joinToString(" • "),
                                fontSize = 10.5.sp,
                                color = Color(0xFF4338CA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Language",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF312E81)
                        )
                        InstantLanguageSwitcher(
                            supportedLanguages = readerLanguages,
                            selectedLanguageCode = selectedLangCode,
                            accentColor = Color(0xFF3730A3),
                            compact = true,
                            onLanguageSelected = { selectedLangCode = it },
                            modifier = Modifier.testTag("ca_external_language_switcher")
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 840.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                if (isPendingApproval) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFFFFBEB),
                        border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ca_external_translation_pending_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = Color(0xFFB45309),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${requestedLangSpec.nativeLabel} translation is pending Admin review & approval. Showing verified English article.",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF92400E),
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                if (!article.imageUrl.isNullOrBlank()) {
                    AppFhdImage(
                        imageUrl = article.imageUrl,
                        contentDescription = displayTitle,
                        contentScale = ContentScale.Fit,
                        preserveAspectRatio = true,
                        cacheBustKey = "ext_art_${article.id}_${article.imageUrl.hashCode()}",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFFF8FAFC))
                    )
                }

                val isRtl = effectiveLangSpec.isRtl
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = CaPalette.CardWhite),
                        border = BorderStroke(1.dp, CaPalette.SubtleGoldBorder),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ca_external_article_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (effectiveLangCode == "en") Color(0xFFE0E7FF) else Color(0xFFDCFCE7)
                                ) {
                                    Text(
                                        text = if (effectiveLangCode == "en") {
                                            "ENGLISH • PUBLISHED"
                                        } else {
                                            "${effectiveLangSpec.nativeLabel} • VERIFIED"
                                        },
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (effectiveLangCode == "en") Color(0xFF3730A3) else Color(0xFF166534),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                if (article.publishedDate.isNotBlank()) {
                                    Text(
                                        text = article.publishedDate,
                                        fontSize = 11.5.sp,
                                        color = CaPalette.InkMuted
                                    )
                                }
                            }

                            Text(
                                text = displayTitle,
                                style = applyLanguageTypography(
                                    base = LocalTextStyle.current.copy(
                                        fontSize = 19.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = CaPalette.InkPrimary,
                                        lineHeight = 26.sp,
                                        textAlign = TextAlign.Start
                                    ),
                                    languageCode = effectiveLangCode
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ca_external_article_title")
                            )

                            if (displaySummary.isNotBlank()) {
                                HorizontalDivider(color = Color(0xFFE2E8F0))
                                Text(
                                    text = displaySummary,
                                    style = applyLanguageTypography(
                                        base = LocalTextStyle.current.copy(
                                            fontSize = 14.5.sp,
                                            color = CaPalette.InkSecondary,
                                            lineHeight = 22.sp,
                                            textAlign = TextAlign.Start
                                        ),
                                        languageCode = effectiveLangCode
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("ca_external_article_summary")
                                )
                            }
                        }
                    }
                }

                if (ExternalArticleUtils.isValidHttpUrl(targetUrl)) {
                    Button(
                        onClick = { openInExternalBrowser() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CaPalette.Emerald),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("ca_external_open_browser_cta")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Read Full Source Article in Browser",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
