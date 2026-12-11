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
import com.example.util.UrlArticleContentEngine
import kotlinx.coroutines.launch

/**
 * Clean native External Article Reader with Unified 2-Language Switcher (English [default]
 * and the Exam App's official secondary language) and strict Admin translation approval + visibility gates.
 * Renders extracted formatted article content directly inside the app with headings, lists, links, images,
 * and source attribution.
 */
@Composable
fun ExternalArticleReaderScreen(
    article: CurrentAffair,
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    LightStatusBarIcons()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeAppId by SampleData.currentActiveAppId
    val visibilityConfig by MultilingualExamManager.visibilityConfig.collectAsState()

    val storeArticle by remember(article.id) {
        derivedStateOf {
            SampleData.currentAffairsState.find { it.id == article.id }
        }
    }
    var localFetchedOverride by remember(article.id) { mutableStateOf<CurrentAffair?>(null) }
    val liveArticle = storeArticle ?: localFetchedOverride ?: article

    val targetUrl = remember(liveArticle.id, liveArticle.externalUrl, liveArticle.sourceUrl) {
        liveArticle.externalUrl.ifBlank { liveArticle.sourceUrl.orEmpty() }.trim()
    }
    val sourceLabel = remember(liveArticle.sourceWebsiteName, targetUrl) {
        liveArticle.sourceWebsiteName.trim().ifBlank {
            ExternalArticleUtils.extractDisplayHost(targetUrl).ifBlank { "External Source" }
        }
    }
    val displayHost = remember(targetUrl) {
        ExternalArticleUtils.extractDisplayHost(targetUrl)
    }

    var isFetchingBody by remember(liveArticle.id) { mutableStateOf(false) }
    var fetchBodyError by remember(liveArticle.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(liveArticle.id, targetUrl) {
        if (liveArticle.content.isBlank() && ExternalArticleUtils.isValidHttpUrl(targetUrl)) {
            isFetchingBody = true
            fetchBodyError = null
            val res = UrlArticleContentEngine.fetchOriginalArticleIfNeeded(
                context = context,
                rawUrl = targetUrl,
                existingContent = liveArticle.content,
                existingTitle = liveArticle.title,
                existingSummary = liveArticle.summary,
                existingImages = liveArticle.articleImages,
                existingHash = liveArticle.sourceContentHash
            )
            isFetchingBody = false
            res.onSuccess { snap ->
                if (snap.markdownContent.isNotBlank() || snap.summary.isNotBlank() || snap.imageUrls.isNotEmpty()) {
                    val updated = liveArticle.copy(
                        summary = liveArticle.summary.ifBlank { snap.summary },
                        content = liveArticle.content.ifBlank { snap.markdownContent },
                        imageUrl = liveArticle.imageUrl ?: snap.imageUrls.firstOrNull(),
                        articleImages = (liveArticle.articleImages + snap.imageUrls).distinct(),
                        sourceWebsiteName = liveArticle.sourceWebsiteName.ifBlank { snap.sourceWebsiteName },
                        sourceContentHash = snap.contentHash.ifBlank { liveArticle.sourceContentHash },
                        fetchedAt = snap.fetchedAt
                    )
                    localFetchedOverride = updated
                    if (SampleData.currentAffairsState.any { it.id == updated.id }) {
                        SampleData.upsertCurrentAffairLocalOnly(updated)
                    }
                }
            }.onFailure { err ->
                fetchBodyError = err.message
            }
        }
    }

    val effectiveAppId = activeAppId.ifBlank { liveArticle.appId.ifBlank { "APPSC_GROUP_2" } }
    val readerLanguages = remember(effectiveAppId, visibilityConfig) {
        MultilingualExamManager.getReaderLanguagesForExam(effectiveAppId, respectStudentVisibility = true)
    }
    val availableLangCodes = remember(liveArticle, readerLanguages, effectiveAppId, visibilityConfig) {
        liveArticle.resolveApprovedVisibleLanguages(readerLanguages.map { it.code }, effectiveAppId)
    }
    val availableLanguages = remember(readerLanguages, availableLangCodes) {
        readerLanguages.filter { lang -> availableLangCodes.any { it.equals(lang.code, ignoreCase = true) } }
    }
    var selectedLangCode by remember(liveArticle.id) { mutableStateOf("en") }
    LaunchedEffect(availableLanguages) {
        if (availableLanguages.none { it.code.equals(selectedLangCode, ignoreCase = true) }) {
            selectedLangCode = "en"
        }
    }

    val effectiveLangCode = remember(liveArticle, selectedLangCode, effectiveAppId, visibilityConfig) {
        liveArticle.resolveStudentLanguageCode(selectedLangCode, appIdOverride = effectiveAppId)
    }
    val displayTitle = remember(liveArticle, effectiveLangCode) {
        liveArticle.resolveLocalizedTitle(effectiveLangCode)
    }
    val displaySummary = remember(liveArticle, effectiveLangCode) {
        liveArticle.resolveLocalizedSummary(effectiveLangCode)
    }
    val displayContent = remember(liveArticle, effectiveLangCode) {
        liveArticle.resolveLocalizedContent(effectiveLangCode)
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
                eyebrow = "$sourceLabel • ARTICLE",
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
            // Source Attribution & Approved-Only Language Switcher Bar (hidden when translations are hidden or unavailable)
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
                                    liveArticle.authorName.takeIf { it.isNotBlank() },
                                    liveArticle.category.takeIf { it.isNotBlank() },
                                    "${liveArticle.month} ${liveArticle.year}".trim().takeIf { it.isNotBlank() }
                                ).joinToString(" • "),
                                fontSize = 10.5.sp,
                                color = Color(0xFF4338CA),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (targetUrl.isNotBlank()) {
                                Text(
                                    text = targetUrl,
                                    fontSize = 10.sp,
                                    color = Color(0xFF4F46E5),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (availableLanguages.size > 1) {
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
                                supportedLanguages = availableLanguages,
                                selectedLanguageCode = effectiveLangCode,
                                accentColor = Color(0xFF3730A3),
                                compact = true,
                                onLanguageSelected = { selectedLangCode = it },
                                modifier = Modifier.testTag("ca_external_language_switcher")
                            )
                        }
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
                    val heroImage = liveArticle.imageUrl?.takeIf { it.isNotBlank() }
                        ?: liveArticle.articleImages.firstOrNull { it.isNotBlank() }
                    if (!heroImage.isNullOrBlank()) {
                        AppFhdImage(
                            imageUrl = heroImage,
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            preserveAspectRatio = true,
                            cacheBustKey = "ext_art_${liveArticle.id}_${heroImage.hashCode()}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp, max = 240.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFFF8FAFC))
                        )
                    }

                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Ltr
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
                                    if (liveArticle.publishedDate.isNotBlank()) {
                                        Text(
                                            text = liveArticle.publishedDate,
                                            fontSize = 11.5.sp,
                                            color = CaPalette.InkMuted
                                        )
                                    }
                                }

                                Text(
                                    text = displayTitle,
                                    style = applyLanguageTypography(
                                        base = LocalTextStyle.current.copy(
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = CaPalette.InkPrimary,
                                            lineHeight = 27.sp,
                                            textAlign = TextAlign.Start
                                        ),
                                        languageCode = effectiveLangCode
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("ca_external_article_title")
                                )

                                if (displaySummary.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = CaPalette.WarmSurface,
                                        border = BorderStroke(0.8.dp, CaPalette.SubtleGoldBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = displaySummary,
                                            style = applyLanguageTypography(
                                                base = LocalTextStyle.current.copy(
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = CaPalette.InkSecondary,
                                                    lineHeight = 22.sp,
                                                    textAlign = TextAlign.Start
                                                ),
                                                languageCode = effectiveLangCode
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp)
                                                .testTag("ca_external_article_summary")
                                        )
                                    }
                                }

                                if (isFetchingBody && displayContent.isBlank()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        com.example.ui.components.PremiumRainbowLoader(
                                            size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                            customDiameter = 20.dp,
                                            showHaloBackdrop = false,
                                            contentDesc = "Loading full article",
                                            testTag = "external_article_loading_spinner"
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Loading full article inside app...", fontSize = 12.5.sp, color = CaPalette.InkMuted)
                                    }
                                } else if (displayContent.isNotBlank()) {
                                    HorizontalDivider(color = Color(0xFFE2E8F0))
                                    Box(modifier = Modifier.fillMaxWidth().testTag("ca_external_article_body")) {
                                        RichFormattedText(
                                            rawText = displayContent,
                                            baseColor = CaPalette.InkPrimary,
                                            languageCode = effectiveLangCode
                                        )
                                    }
                                } else if (!fetchBodyError.isNullOrBlank()) {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                isFetchingBody = true
                                                fetchBodyError = null
                                                val res = UrlArticleContentEngine.fetchOriginalArticleIfNeeded(
                                                    context = context,
                                                    rawUrl = targetUrl,
                                                    forceRefresh = true
                                                )
                                                isFetchingBody = false
                                                res.onSuccess { snap ->
                                                    if (snap.markdownContent.isNotBlank()) {
                                                        localFetchedOverride = liveArticle.copy(
                                                            content = snap.markdownContent,
                                                            summary = liveArticle.summary.ifBlank { snap.summary },
                                                            articleImages = (liveArticle.articleImages + snap.imageUrls).distinct(),
                                                            sourceContentHash = snap.contentHash,
                                                            fetchedAt = snap.fetchedAt
                                                        )
                                                    }
                                                }.onFailure { err -> fetchBodyError = err.message }
                                            }
                                        }
                                    ) {
                                        Text("Retry Loading Full Article", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    if (ExternalArticleUtils.isValidHttpUrl(targetUrl)) {
                        OutlinedButton(
                            onClick = { openInExternalBrowser() },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CaPalette.SubtleGoldBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("ca_external_open_browser_cta")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "View Original Source ($sourceLabel)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CaPalette.InkSecondary
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

