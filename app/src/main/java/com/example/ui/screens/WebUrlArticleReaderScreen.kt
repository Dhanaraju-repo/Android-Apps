package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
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
import com.example.util.TenantAuthManager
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
    val activeUrlDoc = when {
        localFetchedDoc != null && liveFromStore != null ->
            if (localFetchedDoc!!.updatedAt >= liveFromStore!!.updatedAt) localFetchedDoc else liveFromStore
        localFetchedDoc != null -> localFetchedDoc
        liveFromStore != null -> liveFromStore
        else -> fallbackUrlDoc
    }
    val isEphemeralLinkedDoc = remember(urlDocId, liveFromStore) {
        urlDocId.startsWith("linked_article_") || liveFromStore == null
    }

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
    val effectiveAppId = TenantAuthManager.normalizeInternalAppId(
        activeAppId.ifBlank { activeUrlDoc.appId.ifBlank { "APPSC_GROUP_2" } }
    ).ifBlank { "APPSC_GROUP_2" }
    val examReaderLangs = remember(effectiveAppId, visibilityConfig) {
        MultilingualExamManager.getReaderLanguagesForExam(effectiveAppId, respectStudentVisibility = true)
    }
    // Ensure URL articles support 2-language translation just like regular articles
    val availableLangs = examReaderLangs

    var selectedLangCode by remember(activeUrlDoc.id) { mutableStateOf("en") }
    LaunchedEffect(availableLangs) {
        if (availableLangs.none { it.code.equals(selectedLangCode, ignoreCase = true) }) {
            selectedLangCode = "en"
        }
    }

    var isFetchingBody by remember(activeUrlDoc.id) { mutableStateOf(false) }
    var fetchNotice by remember(activeUrlDoc.id) { mutableStateOf<String?>(null) }
    var isTranslating by remember(activeUrlDoc.id, selectedLangCode) { mutableStateOf(false) }
    var translationError by remember(activeUrlDoc.id, selectedLangCode) { mutableStateOf<String?>(null) }
    var translationRetryNonce by remember(activeUrlDoc.id, selectedLangCode) { mutableIntStateOf(0) }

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
                if (snap.markdownContent.isNotBlank() || snap.summary.isNotBlank() || snap.imageUrls.isNotEmpty() || snap.title.isNotBlank()) {
                    val merged = activeUrlDoc.copy(
                        title = if (activeUrlDoc.title.isBlank() || activeUrlDoc.title == "Linked Article") snap.title.ifBlank { activeUrlDoc.title } else activeUrlDoc.title,
                        summary = activeUrlDoc.summary.ifBlank { snap.summary },
                        content = activeUrlDoc.content.ifBlank { snap.markdownContent },
                        articleImages = (activeUrlDoc.articleImages + snap.imageUrls).distinct(),
                        authorName = activeUrlDoc.authorName.ifBlank { snap.authorName },
                        publishedDate = activeUrlDoc.publishedDate.ifBlank { snap.publishedDate },
                        sourceWebsiteName = activeUrlDoc.sourceWebsiteName.ifBlank { snap.sourceWebsiteName },
                        sourceContentHash = snap.contentHash.ifBlank { activeUrlDoc.sourceContentHash },
                        fetchedAt = snap.fetchedAt,
                        updatedAt = System.currentTimeMillis()
                    )
                    localFetchedDoc = merged
                    if (!isEphemeralLinkedDoc) {
                        if (isUniversalCa) {
                            UniversalCurrentAffairsManager.upsertCurrentAffairsWebsiteUrl(context, merged, syncToCloud = false)
                        } else if (SampleData.webUrlContentsState.any { it.id == merged.id }) {
                            SampleData.updateWebUrlContentInPlace(merged)
                        }
                    }
                }
            }.onFailure { err ->
                fetchNotice = err.message
            }
        }
    }

    // Auto-translate URL article on-demand after any initial body fetch finishes
    LaunchedEffect(activeUrlDoc.id, selectedLangCode, activeUrlDoc.content, isFetchingBody, translationRetryNonce) {
        if (selectedLangCode == "en") {
            isTranslating = false
            translationError = null
            return@LaunchedEffect
        }
        if (isFetchingBody) return@LaunchedEffect

        val needsBodyTranslation = activeUrlDoc.content.isNotBlank() &&
            activeUrlDoc.localizedContents[selectedLangCode].isNullOrBlank()
        val needsTitleTranslation = activeUrlDoc.title.isNotBlank() &&
            activeUrlDoc.localizedTitles[selectedLangCode].isNullOrBlank()
        val needsAnyTranslation = !activeUrlDoc.hasLocalizedText(selectedLangCode)
        if (needsBodyTranslation || needsTitleTranslation || needsAnyTranslation) {
            isTranslating = true
            translationError = null
            val (updatedDoc, prepRes) = UrlArticleContentEngine.fetchAndPrepareTranslationsForWebUrl(
                context = context,
                urlModel = activeUrlDoc,
                targetLanguageCodes = listOf(selectedLangCode),
                isUniversalCa = isUniversalCa,
                forceRefresh = translationRetryNonce > 0,
                persistToStore = !isEphemeralLinkedDoc
            )
            isTranslating = false
            val bodyComplete = updatedDoc.content.isBlank() ||
                !updatedDoc.localizedContents[selectedLangCode].isNullOrBlank()
            if ((prepRes.preparedLanguages.contains(selectedLangCode) || updatedDoc.hasLocalizedText(selectedLangCode)) && bodyComplete) {
                val stamped = updatedDoc.copy(updatedAt = maxOf(updatedDoc.updatedAt, System.currentTimeMillis()))
                localFetchedDoc = stamped
                if (!isEphemeralLinkedDoc) {
                    if (isUniversalCa) {
                        UniversalCurrentAffairsManager.upsertCurrentAffairsWebsiteUrl(context, stamped, syncToCloud = false)
                    } else {
                        SampleData.updateWebUrlContentInPlace(stamped)
                    }
                }
            } else {
                translationError = prepRes.failedLanguages[selectedLangCode]
                    ?: prepRes.fetchError
                    ?: "Unable to translate article right now. Tap Retry."
            }
        }
    }

    val hasLocalizedForSelected = remember(activeUrlDoc, selectedLangCode) {
        selectedLangCode != "en" &&
            activeUrlDoc.hasLocalizedText(selectedLangCode) &&
            (activeUrlDoc.content.isBlank() || !activeUrlDoc.localizedContents[selectedLangCode].isNullOrBlank())
    }
    val displayLangCode = if (selectedLangCode != "en" && hasLocalizedForSelected) selectedLangCode else "en"
    val isApprovedTranslation = remember(activeUrlDoc, displayLangCode) {
        displayLangCode == "en" || activeUrlDoc.isTranslationApproved(displayLangCode)
    }
    val displayLangSpec = remember(displayLangCode) {
        SupportedLanguageCatalog.findByCode(displayLangCode)
    }
    val displayTitle = remember(activeUrlDoc, displayLangCode) {
        if (displayLangCode != "en" && activeUrlDoc.localizedTitles[displayLangCode]?.isNotBlank() == true) {
            activeUrlDoc.localizedTitles[displayLangCode]!!
        } else {
            activeUrlDoc.title
        }
    }
    val displaySummary = remember(activeUrlDoc, displayLangCode) {
        if (displayLangCode != "en" && activeUrlDoc.localizedSummaries[displayLangCode]?.isNotBlank() == true) {
            activeUrlDoc.localizedSummaries[displayLangCode]!!
        } else {
            activeUrlDoc.summary
        }
    }
    val displayContent = remember(activeUrlDoc, displayLangCode) {
        if (displayLangCode != "en" && activeUrlDoc.localizedContents[displayLangCode]?.isNotBlank() == true) {
            activeUrlDoc.localizedContents[displayLangCode]!!
        } else {
            activeUrlDoc.content
        }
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
                        onClick = {
                            val textToSpeak = buildString {
                                append(displayTitle)
                                if (displaySummary.isNotBlank()) append(". $displaySummary")
                                if (displayContent.isNotBlank()) append(". $displayContent")
                            }
                            com.example.voice.VoiceLearningManager.ensureInitialized(context)
                            com.example.voice.VoiceLearningManager.speakSingleEphemeral(
                                module = com.example.voice.model.VoiceModuleType.AUDIO_LESSONS,
                                title = displayTitle,
                                subtitle = sourceLabel,
                                text = textToSpeak,
                                languageCode = displayLangCode
                            )
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("web_url_reader_listen_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = "Listen to translated article",
                            tint = Color(0xFF7C3AED)
                        )
                    }
                    IconButton(
                        onClick = {
                            val shareText = buildString {
                                appendLine(displayTitle)
                                if (displaySummary.isNotBlank()) appendLine("\n$displaySummary")
                                if (displayContent.isNotBlank()) appendLine("\n$displayContent")
                                if (targetUrl.isNotBlank()) appendLine("\nSource: $targetUrl")
                            }
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, displayTitle)
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Article"))
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("web_url_reader_share_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share article",
                            tint = CaPalette.InkSecondary
                        )
                    }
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
                                selectedLanguageCode = selectedLangCode,
                                accentColor = Color(0xFF3730A3),
                                compact = true,
                                onLanguageSelected = { selectedLangCode = it },
                                modifier = Modifier.testTag("web_url_language_switcher")
                            )
                        }
                    }
                    if (isTranslating) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFF0FDF4),
                            border = BorderStroke(1.dp, Color(0xFF86EFAC)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color(0xFF16A34A))
                                Text(
                                    text = "Translating article into ${SupportedLanguageCatalog.findByCode(selectedLangCode).englishName}...",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF15803D)
                                )
                            }
                        }
                    } else if (!translationError.isNullOrBlank() && selectedLangCode != "en") {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFFEF2F2),
                            border = BorderStroke(1.dp, Color(0xFFFECACA)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = translationError.orEmpty(),
                                    fontSize = 11.5.sp,
                                    color = Color(0xFFB91C1C),
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { translationRetryNonce++ },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("Retry", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3730A3))
                                }
                            }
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
                        LocalLayoutDirection provides if (displayLangSpec.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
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
                                        color = if (displayLangCode == "en") Color(0xFFE0E7FF) else Color(0xFFDCFCE7)
                                    ) {
                                        Text(
                                            text = when {
                                                displayLangCode == "en" -> "ENGLISH"
                                                isApprovedTranslation -> "${displayLangSpec.nativeLabel} • VERIFIED"
                                                else -> "${displayLangSpec.nativeLabel} • TRANSLATED"
                                            },
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (displayLangCode == "en") Color(0xFF3730A3) else Color(0xFF166534),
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
                                        languageCode = displayLangCode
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
                                                languageCode = displayLangCode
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
                                                languageCode = displayLangCode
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



                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
