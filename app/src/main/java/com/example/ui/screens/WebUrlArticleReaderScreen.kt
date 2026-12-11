package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Translate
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
import com.example.model.SupportedLanguageCatalog
import com.example.model.WebUrlContentModel
import com.example.ui.components.AppFhdImage
import com.example.ui.components.InstantLanguageSwitcher
import com.example.ui.components.LightStatusBarIcons
import com.example.ui.theme.applyLanguageTypography
import com.example.util.ContentStatisticsEngine
import com.example.util.MultilingualExamManager
import com.example.util.UniversalCurrentAffairsManager
import com.example.util.UrlArticleContentEngine
import kotlinx.coroutines.launch

/**
 * Clean in-app URL Article Reader for Syllabus (Subject/Unit/Topic) and Centralized Current Affairs URLs.
 *
 * Displays original article formatting (headings, paragraphs, quotes, lists, links, images) directly
 * inside the app and enforces Admin 2-language approval + per-article/per-app visibility controls.
 */
@Composable
fun WebUrlArticleReaderScreen(
    urlDocId: String,
    isUniversalCa: Boolean = false,
    fallbackUrlDoc: WebUrlContentModel? = null,
    levelLabel: String = "ARTICLE",
    onBack: () -> Unit,
    onHome: () -> Unit
) {
    LightStatusBarIcons()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeAppId by SampleData.currentActiveAppId
    val visibilityConfig by MultilingualExamManager.visibilityConfig.collectAsState()

    val storeList = if (isUniversalCa) {
        UniversalCurrentAffairsManager.currentAffairsWebUrlsState
    } else {
        SampleData.webUrlContentsState
    }
    val liveFromStore by remember(urlDocId, isUniversalCa) {
        derivedStateOf {
            storeList.find { it.id == urlDocId }
                ?: if (isUniversalCa) null else UniversalCurrentAffairsManager.currentAffairsWebUrlsState.find { it.id == urlDocId }
        }
    }
    var localFetchedDoc by remember(urlDocId) { mutableStateOf<WebUrlContentModel?>(null) }
    val activeUrlDoc = liveFromStore ?: localFetchedDoc ?: fallbackUrlDoc

    if (activeUrlDoc == null) {
        BackHandler { onBack() }
        Scaffold(
            containerColor = CaPalette.IvoryBg,
            topBar = {
                CaFullScreenTopBar(
                    title = "Article Unavailable",
                    eyebrow = levelLabel,
                    onBack = onBack,
                    onHome = onHome,
                    testTagPrefix = "web_url_reader"
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                CaEmptyStateCard(
                    icon = Icons.Default.Public,
                    title = "Article Not Found",
                    message = "This linked article is currently unavailable or unpublished.",
                    testTag = "web_url_reader_missing"
                )
            }
        }
        return
    }

    val targetUrl = remember(activeUrlDoc.id, activeUrlDoc.normalizedUrl, activeUrlDoc.url) {
        activeUrlDoc.normalizedUrl.ifBlank { activeUrlDoc.url }.trim()
    }
    val effectiveAppId = activeAppId.ifBlank { activeUrlDoc.appId.ifBlank { "APPSC_GROUP_2" } }
    val examReaderLangs = remember(effectiveAppId, visibilityConfig) {
        MultilingualExamManager.getReaderLanguagesForExam(effectiveAppId, respectStudentVisibility = true)
    }
    val availableLangCodes = remember(activeUrlDoc, examReaderLangs, effectiveAppId, visibilityConfig) {
        activeUrlDoc.resolveApprovedVisibleLanguages(examReaderLangs.map { it.code }, effectiveAppId)
    }
    val availableLangs = remember(examReaderLangs, availableLangCodes) {
        examReaderLangs.filter { lang -> availableLangCodes.any { it.equals(lang.code, ignoreCase = true) } }
    }

    var selectedLangCode by remember(activeUrlDoc.id) { mutableStateOf("en") }
    LaunchedEffect(availableLangs) {
        if (availableLangs.none { it.code.equals(selectedLangCode, ignoreCase = true) }) {
            selectedLangCode = "en"
        }
    }

    var isFetchingBody by remember(activeUrlDoc.id) { mutableStateOf(false) }
    var fetchNotice by remember(activeUrlDoc.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(activeUrlDoc.id, targetUrl) {
        if (activeUrlDoc.content.isBlank() && targetUrl.isNotBlank()) {
            isFetchingBody = true
            fetchNotice = null
            val res = UrlArticleContentEngine.fetchOriginalArticleIfNeeded(
                context = context,
                rawUrl = targetUrl,
                existingContent = activeUrlDoc.content,
                existingTitle = activeUrlDoc.title,
                existingSummary = activeUrlDoc.summary,
                existingImages = activeUrlDoc.articleImages,
                existingHash = activeUrlDoc.sourceContentHash
            )
            isFetchingBody = false
            res.onSuccess { snap ->
                if (snap.markdownContent.isNotBlank() || snap.summary.isNotBlank() || snap.imageUrls.isNotEmpty()) {
                    val merged = activeUrlDoc.copy(
                        summary = activeUrlDoc.summary.ifBlank { snap.summary },
                        content = activeUrlDoc.content.ifBlank { snap.markdownContent },
                        articleImages = (activeUrlDoc.articleImages + snap.imageUrls).distinct(),
                        authorName = activeUrlDoc.authorName.ifBlank { snap.authorName },
                        publishedDate = activeUrlDoc.publishedDate.ifBlank { snap.publishedDate },
                        sourceWebsiteName = activeUrlDoc.sourceWebsiteName.ifBlank { snap.sourceWebsiteName },
                        sourceContentHash = snap.contentHash.ifBlank { activeUrlDoc.sourceContentHash },
                        fetchedAt = snap.fetchedAt
                    )
                    localFetchedDoc = merged
                    if (isUniversalCa) {
                        UniversalCurrentAffairsManager.upsertCurrentAffairsWebsiteUrl(context, merged, syncToCloud = false)
                    } else if (SampleData.webUrlContentsState.any { it.id == merged.id }) {
                        SampleData.updateWebUrlContentInPlace(merged)
                    }
                }
            }.onFailure { err ->
                fetchNotice = err.message
            }
        }
    }

    val effectiveLangCode = remember(activeUrlDoc, selectedLangCode, effectiveAppId, visibilityConfig) {
        activeUrlDoc.resolveStudentLanguageCode(selectedLangCode, appIdOverride = effectiveAppId)
    }
    val effectiveLangSpec = remember(effectiveLangCode) {
        SupportedLanguageCatalog.findByCode(effectiveLangCode)
    }
    val displayTitle = remember(activeUrlDoc, effectiveLangCode) {
        activeUrlDoc.resolveLocalizedTitle(effectiveLangCode)
    }
    val displaySummary = remember(activeUrlDoc, effectiveLangCode) {
        activeUrlDoc.resolveLocalizedSummary(effectiveLangCode)
    }
    val displayContent = remember(activeUrlDoc, effectiveLangCode) {
        activeUrlDoc.resolveLocalizedContent(effectiveLangCode)
    }
    val sourceLabel = remember(activeUrlDoc.sourceWebsiteName, activeUrlDoc.sourceHost) {
        activeUrlDoc.sourceWebsiteName.ifBlank { activeUrlDoc.sourceHost.ifBlank { "Web Article" } }
    }

    BackHandler { onBack() }

    Scaffold(
        containerColor = CaPalette.IvoryBg,
        topBar = {
            CaFullScreenTopBar(
                title = displayTitle,
                eyebrow = "$sourceLabel • $levelLabel",
                onBack = onBack,
                onHome = onHome,
                testTagPrefix = "web_url_reader",
                trailingAction = {
                    IconButton(
                        onClick = { ContentStatisticsEngine.openExternalUrlSafely(context, targetUrl) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("web_url_reader_source_icon_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open original website in browser",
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
                .testTag("web_url_reader_container")
        ) {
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
                            if (targetUrl.isNotBlank()) {
                                Text(
                                    text = targetUrl,
                                    fontSize = 10.5.sp,
                                    color = Color(0xFF4338CA),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (availableLangs.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Translate,
                                    contentDescription = null,
                                    tint = Color(0xFF3730A3),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Read in",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1E1B4B)
                                )
                            }
                            InstantLanguageSwitcher(
                                supportedLanguages = availableLangs,
                                selectedLanguageCode = effectiveLangCode,
                                accentColor = Color(0xFF3730A3),
                                compact = true,
                                onLanguageSelected = { selectedLangCode = it },
                                modifier = Modifier.testTag("web_url_language_switcher")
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
                        .widthIn(max = 820.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val heroImage = activeUrlDoc.articleImages.firstOrNull { it.isNotBlank() }
                    if (!heroImage.isNullOrBlank()) {
                        AppFhdImage(
                            imageUrl = heroImage,
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            preserveAspectRatio = true,
                            cacheBustKey = "web_url_hero_${activeUrlDoc.id}_${heroImage.hashCode()}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp, max = 240.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFFF8FAFC))
                        )
                    }

                    CompositionLocalProvider(
                        LocalLayoutDirection provides LayoutDirection.Ltr
                    ) {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = CaPalette.CardWhite),
                            border = BorderStroke(1.dp, CaPalette.SubtleGoldBorder),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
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
                                            text = if (effectiveLangCode == "en") "ENGLISH" else "${effectiveLangSpec.nativeLabel} • VERIFIED",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (effectiveLangCode == "en") Color(0xFF3730A3) else Color(0xFF166534),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Text(
                                        text = listOfNotNull(
                                            sourceLabel.takeIf { it.isNotBlank() },
                                            activeUrlDoc.authorName.takeIf { it.isNotBlank() },
                                            activeUrlDoc.publishedDate.takeIf { it.isNotBlank() }
                                        ).joinToString(" • "),
                                        fontSize = 11.5.sp,
                                        color = CaPalette.InkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Text(
                                    text = displayTitle,
                                    style = applyLanguageTypography(
                                        base = LocalTextStyle.current.copy(
                                            fontSize = 20.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = CaPalette.InkPrimary,
                                            lineHeight = 28.sp,
                                            textAlign = TextAlign.Start
                                        ),
                                        languageCode = effectiveLangCode
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("web_url_reader_title")
                                )

                                if (displaySummary.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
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
                                                    lineHeight = 22.sp
                                                ),
                                                languageCode = effectiveLangCode
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp)
                                                .testTag("web_url_reader_summary")
                                        )
                                    }
                                }

                                HorizontalDivider(color = Color(0xFFE2E8F0))

                                when {
                                    isFetchingBody && displayContent.isBlank() -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 18.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            com.example.ui.components.PremiumRainbowLoader(
                                                size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                                customDiameter = 22.dp,
                                                showHaloBackdrop = false,
                                                contentDesc = "Preparing formatted article",
                                                testTag = "web_article_loading_spinner"
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text("Preparing formatted article inside app...", fontSize = 13.sp, color = CaPalette.InkMuted)
                                        }
                                    }
                                    displayContent.isNotBlank() -> {
                                        Box(modifier = Modifier.fillMaxWidth().testTag("web_url_reader_body")) {
                                            RichFormattedText(
                                                rawText = displayContent,
                                                baseColor = CaPalette.InkPrimary,
                                                languageCode = effectiveLangCode
                                            )
                                        }
                                    }
                                    else -> {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                text = fetchNotice?.takeIf { it.isNotBlank() }
                                                    ?: "Full formatted article body will appear here as soon as the source page loads.",
                                                fontSize = 13.sp,
                                                color = CaPalette.InkMuted,
                                                lineHeight = 19.sp
                                            )
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        isFetchingBody = true
                                                        val res = UrlArticleContentEngine.fetchOriginalArticleIfNeeded(
                                                            context = context,
                                                            rawUrl = targetUrl,
                                                            forceRefresh = true
                                                        )
                                                        isFetchingBody = false
                                                        res.onSuccess { snap ->
                                                            if (snap.markdownContent.isNotBlank()) {
                                                                localFetchedDoc = activeUrlDoc.copy(
                                                                    content = snap.markdownContent,
                                                                    summary = activeUrlDoc.summary.ifBlank { snap.summary },
                                                                    articleImages = (activeUrlDoc.articleImages + snap.imageUrls).distinct(),
                                                                    sourceContentHash = snap.contentHash,
                                                                    fetchedAt = snap.fetchedAt
                                                                )
                                                            }
                                                        }.onFailure { err -> fetchNotice = err.message }
                                                    }
                                                }
                                            ) {
                                                Text("Retry Loading Article Body", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (targetUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = { ContentStatisticsEngine.openExternalUrlSafely(context, targetUrl) },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, CaPalette.SubtleGoldBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("web_url_open_source_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "View Original Source ($sourceLabel)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CaPalette.InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
