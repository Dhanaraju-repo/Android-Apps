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
import com.example.util.TenantAuthManager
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
    val liveArticle = when {
        localFetchedOverride != null && storeArticle != null ->
            if (localFetchedOverride!!.updatedAt >= storeArticle!!.updatedAt) localFetchedOverride!! else storeArticle!!
        localFetchedOverride != null -> localFetchedOverride!!
        storeArticle != null -> storeArticle!!
        else -> article
    }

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
                        title = liveArticle.title.ifBlank { snap.title },
                        summary = liveArticle.summary.ifBlank { snap.summary },
                        content = liveArticle.content.ifBlank { snap.markdownContent },
                        imageUrl = liveArticle.imageUrl ?: snap.imageUrls.firstOrNull(),
                        articleImages = (liveArticle.articleImages + snap.imageUrls).distinct(),
                        sourceWebsiteName = liveArticle.sourceWebsiteName.ifBlank { snap.sourceWebsiteName },
                        sourceContentHash = snap.contentHash.ifBlank { liveArticle.sourceContentHash },
                        fetchedAt = snap.fetchedAt,
                        updatedAt = System.currentTimeMillis()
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

    val effectiveAppId = TenantAuthManager.normalizeInternalAppId(
        activeAppId.ifBlank { liveArticle.appId.ifBlank { "APPSC_GROUP_2" } }
    ).ifBlank { "APPSC_GROUP_2" }
    val readerLanguages = remember(effectiveAppId, visibilityConfig) {
        MultilingualExamManager.getReaderLanguagesForExam(effectiveAppId, respectStudentVisibility = true)
    }
    // Ensure external URL articles support 2-language translation just like regular articles
    val availableLanguages = readerLanguages
    var selectedLangCode by remember(liveArticle.id) { mutableStateOf("en") }
    var isTranslatingArticle by remember(liveArticle.id, selectedLangCode) { mutableStateOf(false) }
    var translationError by remember(liveArticle.id, selectedLangCode) { mutableStateOf<String?>(null) }
    var translationRetryNonce by remember(liveArticle.id, selectedLangCode) { mutableIntStateOf(0) }

    // Auto-translate external article on-demand after any initial body fetch finishes
    LaunchedEffect(liveArticle.id, selectedLangCode, liveArticle.content, isFetchingBody, translationRetryNonce) {
        if (selectedLangCode == "en") {
            isTranslatingArticle = false
            translationError = null
            return@LaunchedEffect
        }
        if (isFetchingBody) return@LaunchedEffect

        val needsBodyTranslation = liveArticle.content.isNotBlank() &&
            liveArticle.localizedContents[selectedLangCode].isNullOrBlank()
        val needsTitleTranslation = liveArticle.title.isNotBlank() &&
            liveArticle.localizedTitles[selectedLangCode].isNullOrBlank()
        val needsAnyTranslation = !liveArticle.hasLocalizedText(selectedLangCode)
        if (needsBodyTranslation || needsTitleTranslation || needsAnyTranslation) {
            isTranslatingArticle = true
            translationError = null
            val existsInStore = SampleData.currentAffairsState.any { it.id == liveArticle.id }
            val (updated, res) = UrlArticleContentEngine.fetchAndPrepareTranslationsForCurrentAffair(
                context = context,
                article = liveArticle,
                targetLanguageCodes = listOf(selectedLangCode),
                forceRefresh = translationRetryNonce > 0,
                persistToStore = existsInStore
            )
            isTranslatingArticle = false
            val bodyComplete = updated.content.isBlank() ||
                !updated.localizedContents[selectedLangCode].isNullOrBlank()
            if ((res.preparedLanguages.contains(selectedLangCode) || updated.hasLocalizedText(selectedLangCode)) && bodyComplete) {
                val stamped = updated.copy(updatedAt = maxOf(updated.updatedAt, System.currentTimeMillis()))
                localFetchedOverride = stamped
                if (existsInStore) {
                    SampleData.upsertCurrentAffairLocalOnly(stamped)
                }
            } else {
                translationError = res.failedLanguages[selectedLangCode]
                    ?: res.fetchError
                    ?: "Unable to translate article right now. Tap Retry."
            }
        }
    }
    LaunchedEffect(availableLanguages) {
        if (availableLanguages.none { it.code.equals(selectedLangCode, ignoreCase = true) }) {
            selectedLangCode = "en"
        }
    }

    val hasLocalizedForSelected = remember(liveArticle, selectedLangCode) {
        selectedLangCode != "en" &&
            liveArticle.hasLocalizedText(selectedLangCode) &&
            (liveArticle.content.isBlank() || !liveArticle.localizedContents[selectedLangCode].isNullOrBlank())
    }
    val displayLangCode = if (selectedLangCode != "en" && hasLocalizedForSelected) selectedLangCode else "en"
    val isApprovedTranslation = remember(liveArticle, displayLangCode) {
        displayLangCode == "en" || liveArticle.isTranslationApproved(displayLangCode)
    }
    val displayTitle = remember(liveArticle, displayLangCode) {
        if (displayLangCode != "en" && liveArticle.localizedTitles[displayLangCode]?.isNotBlank() == true) {
            liveArticle.localizedTitles[displayLangCode]!!
        } else {
            liveArticle.title
        }
    }
    val displaySummary = remember(liveArticle, displayLangCode) {
        if (displayLangCode != "en" && liveArticle.localizedSummaries[displayLangCode]?.isNotBlank() == true) {
            liveArticle.localizedSummaries[displayLangCode]!!
        } else {
            liveArticle.summary
        }
    }
    val displayContent = remember(liveArticle, displayLangCode) {
        if (displayLangCode != "en" && liveArticle.localizedContents[displayLangCode]?.isNotBlank() == true) {
            liveArticle.localizedContents[displayLangCode]!!
        } else {
            liveArticle.content
        }
    }
    val displayLangSpec = remember(displayLangCode) {
        SupportedLanguageCatalog.findByCode(displayLangCode)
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
                            .testTag("ca_external_reader_listen_btn")
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.Headphones,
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
                            .testTag("ca_external_reader_share_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share article",
                            tint = CaPalette.InkSecondary
                        )
                    }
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
                                    text = "Article Language",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF312E81)
                                )
                            }
                            InstantLanguageSwitcher(
                                supportedLanguages = availableLanguages,
                                selectedLanguageCode = selectedLangCode,
                                accentColor = Color(0xFF3730A3),
                                compact = true,
                                onLanguageSelected = { selectedLangCode = it },
                                modifier = Modifier.testTag("ca_external_language_switcher")
                            )
                        }
                    }

                    if (isTranslatingArticle) {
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
                        LocalLayoutDirection provides if (displayLangSpec.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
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
                                        color = if (displayLangCode == "en") Color(0xFFE0E7FF) else Color(0xFFDCFCE7)
                                    ) {
                                        Text(
                                            text = when {
                                                displayLangCode == "en" -> "ENGLISH • PUBLISHED"
                                                isApprovedTranslation -> "${displayLangSpec.nativeLabel} • VERIFIED"
                                                else -> "${displayLangSpec.nativeLabel} • TRANSLATED"
                                            },
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (displayLangCode == "en") Color(0xFF3730A3) else Color(0xFF166534),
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
                                        languageCode = displayLangCode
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
                                                languageCode = displayLangCode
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
                                            languageCode = displayLangCode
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



                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

