package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.SampleData
import com.example.model.CurrentAffair
import com.example.model.SupportedLanguageCatalog
import com.example.model.TranslationWorkflowStatus
import com.example.ui.components.AppFhdImage
import com.example.ui.theme.UrduNastaliqFontFamily
import com.example.ui.theme.applyLanguageTypography
import com.example.util.CurrentAffairsDepartmentEngine
import com.example.util.EducationalTranslationEngine
import com.example.util.ExternalArticleUtils
import com.example.util.FirebaseSyncManager
import com.example.util.MultilingualExamManager
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Manual External Article URL Management CMS for Current Affairs Admin Panel.
 *
 * Strictly manual curation:
 * - Admin enters individual article URLs and metadata manually.
 * - Zero automated scraping or copying of third-party article content.
 * - Enforces app/tenant isolation and per-tenant duplicate URL prevention.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminCaExternalArticlesSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeAppId by SampleData.currentActiveAppId
    val config = SampleData.getCurrentAffairsDepartmentConfig(activeAppId)

    val externalArticles = SampleData.currentAffairsState.filter { art ->
        art.isExternalArticle &&
            (art.appId == activeAppId || art.mappedAppIds.contains(activeAppId))
    }

    val categoryOptions = remember(config.categories, externalArticles.size) {
        val merged = LinkedHashSet<String>()
        ExternalArticleUtils.DEFAULT_EXTERNAL_CATEGORIES.forEach { merged.add(it) }
        config.categories.map { it.trim() }.filter { it.isNotBlank() }.forEach { merged.add(it) }
        externalArticles.map { it.category.trim() }.filter { it.isNotBlank() }.forEach { merged.add(it) }
        merged.toList()
    }

    val months = CurrentAffairsDepartmentEngine.MONTHS_LIST
    val years = remember { listOf("2024", "2025", "2026", "2027", "2028") }

    // Form State
    var editingId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var externalUrl by remember { mutableStateOf("") }
    var sourceWebsiteName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(categoryOptions.firstOrNull() ?: "Ancient History") }
    var customCategory by remember { mutableStateOf("") }
    var thumbnailUrl by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("English") }
    var publicationMonth by remember { mutableStateOf("November") }
    var publicationYear by remember { mutableStateOf("2026") }
    var publishedDate by remember { mutableStateOf(CurrentAffairsDepartmentEngine.currentDateStr()) }
    var status by remember { mutableStateOf("PUBLISHED") }

    var isUploadingThumb by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableFloatStateOf(0f) }
    var isSaving by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }

    // Search & Filter State
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var urduTranslationFilter by remember { mutableStateOf("ALL") } // ALL, PENDING, APPROVED, REJECTED, FAILED
    var categoryFilter by remember { mutableStateOf("ALL") }
    var languageFilter by remember { mutableStateOf("ALL") }
    var monthFilter by remember { mutableStateOf("ALL") }
    var isBulkProcessingUrdu by remember { mutableStateOf(false) }
    var bulkUrduStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingDeleteTarget by remember { mutableStateOf<CurrentAffair?>(null) }
    var reviewingArticle by remember { mutableStateOf<CurrentAffair?>(null) }
    var fullReviewArticle by remember { mutableStateOf<CurrentAffair?>(null) }

    val readerLanguages = remember(activeAppId) {
        MultilingualExamManager.getReaderLanguagesForExam(activeAppId, respectStudentVisibility = false)
    }
    val motherLang = remember(readerLanguages) {
        readerLanguages.firstOrNull { it.code != "en" && it.code != "ur" }
            ?: SupportedLanguageCatalog.findByCode("te")
    }

    val duplicateReport = remember(externalUrl, activeAppId, externalArticles, editingId) {
        ExternalArticleUtils.findDuplicateExternalUrlInTenant(
            candidateUrl = externalUrl,
            appId = activeAppId,
            existingArticles = externalArticles,
            excludeArticleId = editingId
        )
    }

    val urlIsNonBlankInvalid = remember(externalUrl) {
        externalUrl.isNotBlank() && !ExternalArticleUtils.isValidHttpUrl(externalUrl)
    }

    // Zero-permission Android Photo Picker for optional thumbnail image
    val thumbnailPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            isUploadingThumb = true
            uploadProgress = 12f
            formError = null
            scope.launch {
                val res = FirebaseSyncManager.uploadCurrentAffairsImageAndAwait(
                    appId = activeAppId,
                    imageUri = uri,
                    folderSegment = "external_articles",
                    fileName = "ext_thumb.jpg",
                    onProgress = { uploadProgress = it }
                )
                isUploadingThumb = false
                if (res.isSuccess) {
                    thumbnailUrl = res.getOrThrow().downloadUrl
                    Toast.makeText(context, "Thumbnail image uploaded.", Toast.LENGTH_SHORT).show()
                } else {
                    formError = res.exceptionOrNull()?.message ?: "Thumbnail upload failed."
                }
            }
        }
    }

    fun clearForm() {
        editingId = null
        title = ""
        externalUrl = ""
        sourceWebsiteName = ""
        customCategory = ""
        thumbnailUrl = ""
        summary = ""
        language = "English"
        publicationMonth = "November"
        publicationYear = "2026"
        publishedDate = CurrentAffairsDepartmentEngine.currentDateStr()
        status = "PUBLISHED"
        formError = null
    }

    val availableFilterMonths = remember(externalArticles) {
        val pairs = externalArticles
            .map { "${it.month.trim()} ${it.year.trim()}".trim() }
            .filter { it.isNotBlank() }
            .distinct()
        listOf("ALL") + pairs
    }

    val availableFilterLanguages = remember(externalArticles) {
        val langs = externalArticles
            .map { it.language.trim().ifBlank { "English" } }
            .distinct()
        listOf("ALL") + langs
    }

    val availableFilterCategories = remember(externalArticles) {
        val cats = externalArticles
            .map { it.category.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        listOf("ALL") + cats
    }

    val filteredExternalArticles = remember(
        externalArticles,
        searchQuery,
        statusFilter,
        urduTranslationFilter,
        categoryFilter,
        languageFilter,
        monthFilter
    ) {
        val q = searchQuery.trim()
        externalArticles.filter { art ->
            val statusOk = when (statusFilter) {
                "PUBLISHED" -> !art.isArchived && art.status.equals("PUBLISHED", ignoreCase = true)
                "DRAFT" -> !art.isArchived && art.status.equals("DRAFT", ignoreCase = true)
                else -> true
            }
            val urduStatus = art.resolvedTranslationStatus("ur")
            val urduOk = when (urduTranslationFilter) {
                "APPROVED" -> urduStatus == TranslationWorkflowStatus.APPROVED && art.hasLocalizedText("ur")
                "PENDING" -> urduStatus == TranslationWorkflowStatus.PENDING
                "REJECTED" -> urduStatus == TranslationWorkflowStatus.REJECTED
                "FAILED" -> urduStatus == TranslationWorkflowStatus.FAILED
                else -> true
            }
            val catOk = categoryFilter == "ALL" || art.category.equals(categoryFilter, ignoreCase = true)
            val langOk = languageFilter == "ALL" || art.language.equals(languageFilter, ignoreCase = true)
            val monthOk = monthFilter == "ALL" || "${art.month.trim()} ${art.year.trim()}".equals(monthFilter, ignoreCase = true)
            val searchOk = q.isBlank() ||
                art.title.contains(q, ignoreCase = true) ||
                art.sourceWebsiteName.contains(q, ignoreCase = true) ||
                art.externalUrl.contains(q, ignoreCase = true) ||
                art.category.contains(q, ignoreCase = true) ||
                art.summary.contains(q, ignoreCase = true) ||
                art.language.contains(q, ignoreCase = true)
            statusOk && urduOk && catOk && langOk && monthOk && searchOk
        }.sortedWith(
            compareByDescending<CurrentAffair> { it.updatedAt }
                .thenByDescending { it.publishedDate }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_ca_external_articles_section"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Compliance & Tenant Scope Banner
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFFEEF2FF),
            border = BorderStroke(1.dp, Color(0xFFC7D2FE)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Public,
                    contentDescription = null,
                    tint = Color(0xFF3730A3),
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Manual External Article URL Curation",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = Color(0xFF1E1B4B)
                    )
                    Text(
                        text = "App Tenant: $activeAppId • Enter metadata and original links manually. No article content is scraped or copied.",
                        fontSize = 11.5.sp,
                        color = Color(0xFF4338CA),
                        lineHeight = 16.sp
                    )
                }
            }
        }

        // ADD / EDIT EXTERNAL ARTICLE FORM CARD
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (editingId != null) "Edit External Article" else "Add External Article URL",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A)
                    )
                    if (editingId != null) {
                        TextButton(onClick = { clearForm() }) {
                            Text("Cancel Edit", fontSize = 12.sp, color = Color(0xFFDC2626))
                        }
                    }
                }

                // 1. Article Title
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        formError = null
                    },
                    label = { Text("Article Title *") },
                    placeholder = { Text("e.g., Mauryan Empire Administration & Key Reforms", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ext_article_title_input")
                )

                // 2. External Article URL
                OutlinedTextField(
                    value = externalUrl,
                    onValueChange = {
                        externalUrl = it
                        formError = null
                    },
                    label = { Text("External Article URL *") },
                    placeholder = { Text("https://www.clearias.com/...", fontSize = 12.sp) },
                    isError = urlIsNonBlankInvalid || duplicateReport.hasDuplicates,
                    singleLine = true,
                    trailingIcon = {
                        if (externalUrl.isNotEmpty()) {
                            IconButton(onClick = { externalUrl = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear URL", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ext_article_url_input")
                )

                if (urlIsNonBlankInvalid) {
                    Text(
                        text = "URL must start with https:// or http:// and contain a valid domain.",
                        fontSize = 11.5.sp,
                        color = Color(0xFFDC2626)
                    )
                }

                if (duplicateReport.hasDuplicates) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFFEF2F2),
                        border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_ext_article_duplicate_warning")
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = Color(0xFFDC2626),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = duplicateReport.message,
                                fontSize = 12.sp,
                                color = Color(0xFF991B1B),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // 3. Source Website Name
                OutlinedTextField(
                    value = sourceWebsiteName,
                    onValueChange = {
                        sourceWebsiteName = it
                        formError = null
                    },
                    label = { Text("Source Website Name *") },
                    placeholder = { Text("e.g., ClearIAS, PIB, PRS India", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ext_article_source_input")
                )

                // 4. Category Selector
                Text(
                    text = "Category *",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF334155)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categoryOptions.forEach { cat ->
                        FilterChip(
                            selected = customCategory.isBlank() && category.equals(cat, ignoreCase = true),
                            onClick = {
                                category = cat
                                customCategory = ""
                            },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customCategory,
                    onValueChange = { customCategory = it },
                    label = { Text("Or Custom Category (optional)") },
                    placeholder = { Text("Leave blank to use selected chip above", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // 5. Language Selector
                Text(
                    text = "Language *",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF334155)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExternalArticleUtils.SUPPORTED_LANGUAGES.forEach { lang ->
                        FilterChip(
                            selected = language.equals(lang, ignoreCase = true),
                            onClick = { language = lang },
                            label = { Text(lang, fontSize = 11.sp) }
                        )
                    }
                }

                // 6. Publication Month & Year
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    var monthExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = monthExpanded,
                        onExpandedChange = { monthExpanded = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = publicationMonth,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Publication Month *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = monthExpanded) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = monthExpanded,
                            onDismissRequest = { monthExpanded = false },
                            containerColor = Color.White
                        ) {
                            months.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m) },
                                    onClick = {
                                        publicationMonth = m
                                        monthExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    var yearExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = yearExpanded,
                        onExpandedChange = { yearExpanded = it },
                        modifier = Modifier.width(116.dp)
                    ) {
                        OutlinedTextField(
                            value = publicationYear,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Year *") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = yearExpanded) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = yearExpanded,
                            onDismissRequest = { yearExpanded = false },
                            containerColor = Color.White
                        ) {
                            years.forEach { y ->
                                DropdownMenuItem(
                                    text = { Text(y) },
                                    onClick = {
                                        publicationYear = y
                                        yearExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = publishedDate,
                    onValueChange = { publishedDate = it },
                    label = { Text("Publication Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // 7. Description / Short Summary (Optional)
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("Description / Short Summary (optional)") },
                    placeholder = { Text("Brief manually written note about why this article is useful...", fontSize = 12.sp) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ext_article_summary_input")
                )

                // 8. Thumbnail Image (Optional: URL or Photo Picker)
                Text(
                    text = "Thumbnail Image (optional)",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF334155)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = thumbnailUrl,
                        onValueChange = { thumbnailUrl = it },
                        label = { Text("Thumbnail Image URL") },
                        placeholder = { Text("https://...", fontSize = 12.sp) },
                        singleLine = true,
                        trailingIcon = {
                            if (thumbnailUrl.isNotEmpty()) {
                                IconButton(onClick = { thumbnailUrl = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear thumbnail", modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        enabled = !isUploadingThumb,
                        onClick = {
                            thumbnailPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.heightIn(min = 52.dp)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Gallery", fontSize = 12.sp)
                    }
                }
                if (isUploadingThumb) {
                    LinearProgressIndicator(
                        progress = { (uploadProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (thumbnailUrl.isNotBlank() && ExternalArticleUtils.isValidHttpUrl(thumbnailUrl)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppFhdImage(
                            imageUrl = thumbnailUrl,
                            contentDescription = "Thumbnail preview",
                            contentScale = ContentScale.Fit,
                            preserveAspectRatio = true,
                            cacheBustKey = "admin_ext_form_${thumbnailUrl.hashCode()}",
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFF8FAFC))
                        )
                        Text(
                            text = "Thumbnail preview linked",
                            fontSize = 11.5.sp,
                            color = Color(0xFF059669),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // 9. Publish / Draft Status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Status:",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF334155)
                    )
                    FilterChip(
                        selected = status == "PUBLISHED",
                        onClick = { status = "PUBLISHED" },
                        label = { Text("Publish", fontSize = 12.sp) },
                        leadingIcon = if (status == "PUBLISHED") {
                            { Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        modifier = Modifier.testTag("admin_ext_status_publish_chip")
                    )
                    FilterChip(
                        selected = status == "DRAFT",
                        onClick = { status = "DRAFT" },
                        label = { Text("Draft", fontSize = 12.sp) },
                        leadingIcon = if (status == "DRAFT") {
                            { Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        modifier = Modifier.testTag("admin_ext_status_draft_chip")
                    )
                }

                if (formError != null) {
                    Text(
                        text = formError!!,
                        fontSize = 12.sp,
                        color = Color(0xFFDC2626),
                        fontWeight = FontWeight.Medium
                    )
                }

                // Submit Actions
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !isSaving && !isUploadingThumb && !duplicateReport.hasDuplicates,
                        onClick = {
                            val resolvedCategory = customCategory.trim().ifBlank { category.trim() }
                            val existingArticle = editingId?.let { id -> externalArticles.find { it.id == id } }
                            val candidate = ExternalArticleUtils.buildExternalArticleRecord(
                                id = editingId ?: "ext-${UUID.randomUUID().toString().take(10)}",
                                appId = activeAppId,
                                title = title,
                                externalUrl = externalUrl,
                                sourceWebsiteName = sourceWebsiteName,
                                category = resolvedCategory,
                                language = language,
                                month = publicationMonth,
                                year = publicationYear,
                                publishedDate = publishedDate,
                                status = status,
                                summary = summary,
                                content = existingArticle?.content.orEmpty(),
                                thumbnailUrl = thumbnailUrl,
                                localizedTitles = existingArticle?.localizedTitles.orEmpty(),
                                localizedSummaries = existingArticle?.localizedSummaries.orEmpty(),
                                localizedContents = existingArticle?.localizedContents.orEmpty(),
                                approvedLanguages = existingArticle?.approvedLanguages?.takeIf { it.isNotEmpty() }
                                    ?: mapOf("en" to true),
                                translationStatuses = existingArticle?.translationStatuses.orEmpty(),
                                translationErrors = existingArticle?.translationErrors.orEmpty(),
                                translationRejectionNotes = existingArticle?.translationRejectionNotes.orEmpty(),
                                articleImages = existingArticle?.articleImages.orEmpty(),
                                translationHidden = existingArticle?.translationHidden ?: false,
                                hiddenAppIdsForTranslation = existingArticle?.hiddenAppIdsForTranslation.orEmpty(),
                                sourceContentHash = existingArticle?.sourceContentHash.orEmpty(),
                                fetchedAt = existingArticle?.fetchedAt ?: 0L,
                                publishedTranslationsAt = existingArticle?.publishedTranslationsAt.orEmpty()
                            )
                            val check = ExternalArticleUtils.validateExternalArticle(candidate)
                            if (!check.isValid) {
                                formError = check.errors.joinToString("\n")
                                return@Button
                            }
                            isSaving = true
                            formError = null
                            scope.launch {
                                val res = CurrentAffairsDepartmentEngine.saveExternalArticleConfirmed(
                                    article = candidate,
                                    auditAction = if (editingId != null) "UPDATE_EXTERNAL_ARTICLE" else "CREATE_EXTERNAL_ARTICLE"
                                )
                                isSaving = false
                                if (res.isSuccess) {
                                    val wasEdit = editingId != null
                                    clearForm()
                                    Toast.makeText(
                                        context,
                                        if (wasEdit) "External article updated in Firestore." else "External article saved to Firestore.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    formError = res.exceptionOrNull()?.message ?: "Cloud save failed. Please retry."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("admin_ext_article_save_button")
                    ) {
                        if (isSaving) {
                            com.example.ui.components.PremiumRainbowLoader(
                                size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                customDiameter = 20.dp,
                                showHaloBackdrop = false,
                                contentDesc = "Saving external article"
                            )
                        } else {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (editingId != null) "Update External Article" else "Save External Article",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (editingId != null) {
                        OutlinedButton(
                            onClick = { clearForm() },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }

        // SEARCH, FILTER & MANAGE EXTERNAL ARTICLES CARD
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Manage External Articles (${filteredExternalArticles.size})",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0F172A)
                    )
                    if (searchQuery.isNotBlank() || statusFilter != "ALL" || urduTranslationFilter != "ALL" || categoryFilter != "ALL" || languageFilter != "ALL" || monthFilter != "ALL") {
                        TextButton(onClick = {
                            searchQuery = ""
                            statusFilter = "ALL"
                            urduTranslationFilter = "ALL"
                            categoryFilter = "ALL"
                            languageFilter = "ALL"
                            monthFilter = "ALL"
                        }) {
                            Text("Reset Filters", fontSize = 11.5.sp)
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search title, source website, URL, category...", fontSize = 12.5.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ext_article_search_input")
                )

                // Status Filter Row
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL", "PUBLISHED", "DRAFT").forEach { st ->
                        FilterChip(
                            selected = statusFilter == st,
                            onClick = { statusFilter = st },
                            label = { Text(st, fontSize = 11.sp) }
                        )
                    }
                }

                // Urdu Translation Workflow Status Filter + Bulk Actions
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Urdu:", fontSize = 11.sp, color = Color(0xFF6B21A8), fontWeight = FontWeight.Bold)
                    listOf("ALL" to "All", "PENDING" to "Pending", "APPROVED" to "Approved", "REJECTED" to "Rejected", "FAILED" to "Failed").forEach { (key, label) ->
                        FilterChip(
                            selected = urduTranslationFilter == key,
                            onClick = { urduTranslationFilter = key },
                            label = { Text(label, fontSize = 11.sp) },
                            modifier = Modifier.testTag("admin_ext_urdu_filter_$key")
                        )
                    }
                }

                if (filteredExternalArticles.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            enabled = !isBulkProcessingUrdu,
                            onClick = {
                                isBulkProcessingUrdu = true
                                bulkUrduStatusMessage = null
                                scope.launch {
                                    var ok = 0
                                    var failed = 0
                                    val targets = filteredExternalArticles.filter { art ->
                                        val st = art.resolvedTranslationStatus("ur")
                                        st != TranslationWorkflowStatus.APPROVED || !art.hasLocalizedText("ur")
                                    }
                                    targets.forEach { art ->
                                        val out = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
                                            title = art.title,
                                            summary = art.summary,
                                            content = "",
                                            targetLanguageCode = "ur"
                                        )
                                        val nextTitles = (art.localizedTitles ?: emptyMap()).toMutableMap()
                                        val nextSummaries = (art.localizedSummaries ?: emptyMap()).toMutableMap()
                                        val nextStatuses = (art.translationStatuses ?: emptyMap()).toMutableMap()
                                        val nextErrors = (art.translationErrors ?: emptyMap()).toMutableMap()
                                        val nextNotes = (art.translationRejectionNotes ?: emptyMap()).toMutableMap()
                                        val nextApprovals = (art.approvedLanguages ?: mapOf("en" to true)).toMutableMap()
                                        nextTitles["en"] = art.title
                                        if (out.isSuccess) {
                                            nextTitles["ur"] = out.title
                                            if (out.summary.isNotBlank()) nextSummaries["ur"] = out.summary
                                            nextStatuses["ur"] = TranslationWorkflowStatus.PENDING.code
                                            nextErrors.remove("ur")
                                            nextNotes.remove("ur")
                                            nextApprovals["ur"] = false
                                            ok++
                                        } else {
                                            nextStatuses["ur"] = TranslationWorkflowStatus.FAILED.code
                                            nextErrors["ur"] = out.errorMessage.ifBlank { "Urdu translation failed." }
                                            nextApprovals["ur"] = false
                                            failed++
                                        }
                                        val updated = art.copy(
                                            localizedTitles = nextTitles,
                                            localizedSummaries = nextSummaries,
                                            approvedLanguages = nextApprovals,
                                            translationStatuses = nextStatuses,
                                            translationErrors = nextErrors,
                                            translationRejectionNotes = nextNotes,
                                            updatedAt = System.currentTimeMillis()
                                        )
                                        CurrentAffairsDepartmentEngine.saveExternalArticleConfirmed(
                                            article = updated,
                                            auditAction = "BULK_TRANSLATE_EXTERNAL_URDU"
                                        )
                                    }
                                    isBulkProcessingUrdu = false
                                    bulkUrduStatusMessage = "Translated $ok URL article(s) to Urdu" + if (failed > 0) " ($failed failed — check individual items)" else ""
                                }
                            },
                            modifier = Modifier.height(34.dp).testTag("admin_ext_bulk_translate_urdu_btn")
                        ) {
                            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isBulkProcessingUrdu) "Translating..." else "Auto-Translate Urdu", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            enabled = !isBulkProcessingUrdu,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                            onClick = {
                                isBulkProcessingUrdu = true
                                bulkUrduStatusMessage = null
                                scope.launch {
                                    var approved = 0
                                    var blocked = 0
                                    filteredExternalArticles.forEach { art ->
                                        val urTitle = art.localizedTitles?.get("ur").orEmpty().trim()
                                        val urSummary = art.localizedSummaries?.get("ur").orEmpty().trim()
                                        if (urTitle.isNotBlank()) {
                                            val titleCheck = EducationalTranslationEngine.validateTranslationOutput("ur", urTitle, art.title)
                                            val sumCheck = if (urSummary.isNotBlank()) {
                                                EducationalTranslationEngine.validateTranslationOutput("ur", urSummary, art.summary)
                                            } else null
                                            val nextStatuses = (art.translationStatuses ?: emptyMap()).toMutableMap()
                                            val nextErrors = (art.translationErrors ?: emptyMap()).toMutableMap()
                                            val nextNotes = (art.translationRejectionNotes ?: emptyMap()).toMutableMap()
                                            val nextApprovals = (art.approvedLanguages ?: mapOf("en" to true)).toMutableMap()
                                            if (titleCheck.isValid && (sumCheck == null || sumCheck.isValid)) {
                                                nextApprovals["ur"] = true
                                                nextStatuses["ur"] = TranslationWorkflowStatus.APPROVED.code
                                                nextErrors.remove("ur")
                                                nextNotes.remove("ur")
                                                approved++
                                            } else {
                                                nextApprovals["ur"] = false
                                                nextStatuses["ur"] = TranslationWorkflowStatus.FAILED.code
                                                nextErrors["ur"] = titleCheck.takeIf { !it.isValid }?.errorMessage
                                                    ?: sumCheck?.errorMessage
                                                    ?: "Invalid Urdu translation."
                                                blocked++
                                            }
                                            CurrentAffairsDepartmentEngine.saveExternalArticleConfirmed(
                                                article = art.copy(
                                                    approvedLanguages = nextApprovals,
                                                    translationStatuses = nextStatuses,
                                                    translationErrors = nextErrors,
                                                    translationRejectionNotes = nextNotes,
                                                    updatedAt = System.currentTimeMillis()
                                                ),
                                                auditAction = "BULK_APPROVE_EXTERNAL_URDU"
                                            )
                                        }
                                    }
                                    isBulkProcessingUrdu = false
                                    bulkUrduStatusMessage = "Approved $approved valid Urdu translation(s)" + if (blocked > 0) ", blocked $blocked invalid" else ""
                                }
                            },
                            modifier = Modifier.height(34.dp).testTag("admin_ext_bulk_approve_urdu_btn")
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Bulk Approve Valid Urdu", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    bulkUrduStatusMessage?.let { msg ->
                        Text(msg, fontSize = 11.5.sp, color = Color(0xFF1E40AF), fontWeight = FontWeight.SemiBold)
                    }
                }

                // Category Filter Row (shown when external articles exist)
                if (availableFilterCategories.size > 1) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Category:", fontSize = 11.sp, color = Color(0xFF64748B), fontWeight = FontWeight.SemiBold)
                        availableFilterCategories.forEach { cat ->
                            FilterChip(
                                selected = categoryFilter == cat,
                                onClick = { categoryFilter = cat },
                                label = { Text(if (cat == "ALL") "All" else cat, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                // Language & Month Filter Rows
                if (availableFilterLanguages.size > 1) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Language:", fontSize = 11.sp, color = Color(0xFF64748B), fontWeight = FontWeight.SemiBold)
                        availableFilterLanguages.forEach { lang ->
                            FilterChip(
                                selected = languageFilter == lang,
                                onClick = { languageFilter = lang },
                                label = { Text(if (lang == "ALL") "All" else lang, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                if (availableFilterMonths.size > 1) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Month:", fontSize = 11.sp, color = Color(0xFF64748B), fontWeight = FontWeight.SemiBold)
                        availableFilterMonths.forEach { m ->
                            FilterChip(
                                selected = monthFilter == m,
                                onClick = { monthFilter = m },
                                label = { Text(if (m == "ALL") "All" else m, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                if (filteredExternalArticles.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = if (externalArticles.isEmpty()) "No external articles added yet" else "No external articles match your filters",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF475569)
                            )
                        }
                    }
                } else {
                    filteredExternalArticles.forEach { art ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFF8FAFC),
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (!art.imageUrl.isNullOrBlank()) {
                                        AppFhdImage(
                                            imageUrl = art.imageUrl,
                                            contentDescription = art.title,
                                            contentScale = ContentScale.Fit,
                                            preserveAspectRatio = true,
                                            cacheBustKey = "admin_ext_list_${art.id}_${art.imageUrl.hashCode()}",
                                            modifier = Modifier
                                                .size(50.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xFFF8FAFC))
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(Color(0xFFEEF2FF)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Link,
                                                contentDescription = null,
                                                tint = Color(0xFF4338CA),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = Color(0xFFEEF2FF)
                                            ) {
                                                Text(
                                                    text = art.sourceWebsiteName.ifBlank { "External" },
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF3730A3),
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                text = "${art.category} • ${art.language}",
                                                fontSize = 10.5.sp,
                                                color = Color(0xFF64748B),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = art.title,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF0F172A),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = art.externalUrl,
                                            fontSize = 11.sp,
                                            color = Color(0xFF2563EB),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${art.month} ${art.year} • ${art.publishedDate}",
                                            fontSize = 10.5.sp,
                                            color = Color(0xFF64748B)
                                        )
                                    }

                                    AdminCaStatusPill(
                                        text = if (art.status.equals("PUBLISHED", ignoreCase = true)) "PUBLISHED" else "DRAFT",
                                        color = if (art.status.equals("PUBLISHED", ignoreCase = true)) Color(0xFF059669) else Color(0xFFD97706)
                                    )
                                }

                                if (art.summary.isNotBlank()) {
                                    Text(
                                        text = art.summary,
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF475569),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                val motherStatus = art.resolvedTranslationStatus(motherLang.code)
                                val urduStatus = art.resolvedTranslationStatus("ur")
                                val urduErrorMsg = art.resolvedTranslationError("ur")
                                val urduRejectionMsg = art.resolvedRejectionNote("ur")
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    AdminCaStatusPill(text = "EN: Published", color = Color(0xFF059669))
                                    AdminCaStatusPill(
                                        text = "${motherLang.code.uppercase()}: ${motherStatus.label}",
                                        color = when (motherStatus) {
                                            TranslationWorkflowStatus.APPROVED -> Color(0xFF0284C7)
                                            TranslationWorkflowStatus.REJECTED -> Color(0xFFDC2626)
                                            TranslationWorkflowStatus.FAILED -> Color(0xFFB91C1C)
                                            TranslationWorkflowStatus.PENDING -> Color(0xFFD97706)
                                        }
                                    )
                                    AdminCaStatusPill(
                                        text = "UR: ${urduStatus.label}",
                                        color = when (urduStatus) {
                                            TranslationWorkflowStatus.APPROVED -> Color(0xFF7C3AED)
                                            TranslationWorkflowStatus.REJECTED -> Color(0xFFDC2626)
                                            TranslationWorkflowStatus.FAILED -> Color(0xFFB91C1C)
                                            TranslationWorkflowStatus.PENDING -> Color(0xFFD97706)
                                        }
                                    )
                                }
                                if (urduStatus == TranslationWorkflowStatus.FAILED && urduErrorMsg.isNotBlank()) {
                                    Text(
                                        text = "Urdu Error: $urduErrorMsg",
                                        fontSize = 11.sp,
                                        color = Color(0xFFB91C1C),
                                        fontWeight = FontWeight.Medium
                                    )
                                } else if (urduStatus == TranslationWorkflowStatus.REJECTED && urduRejectionMsg.isNotBlank()) {
                                    Text(
                                        text = "Urdu Rejected: $urduRejectionMsg",
                                        fontSize = 11.sp,
                                        color = Color(0xFFDC2626),
                                        fontWeight = FontWeight.Medium
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (!art.translationHidden) "Translations Shown to Students" else "Translations Hidden (English Only)",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (!art.translationHidden) Color(0xFF059669) else Color(0xFFDC2626)
                                    )
                                    Switch(
                                        checked = !art.translationHidden,
                                        onCheckedChange = { show ->
                                            scope.launch {
                                                com.example.util.UrlArticleContentEngine.setCurrentAffairTranslationVisibility(
                                                    article = art,
                                                    translationHidden = !show
                                                )
                                            }
                                        },
                                        modifier = Modifier.testTag("admin_ext_vis_switch_${art.id}")
                                    )
                                }

                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { reviewingArticle = art },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("admin_ext_review_${art.id}")
                                    ) {
                                        Icon(Icons.Default.RateReview, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Review", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }

                                    OutlinedButton(
                                        onClick = { fullReviewArticle = art },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier
                                            .height(34.dp)
                                            .testTag("admin_ext_full_review_${art.id}")
                                    ) {
                                        Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("3-Lang Full", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }

                                    TextButton(onClick = {
                                        editingId = art.id
                                        title = art.title
                                        externalUrl = art.externalUrl
                                        sourceWebsiteName = art.sourceWebsiteName
                                        if (categoryOptions.any { it.equals(art.category, ignoreCase = true) }) {
                                            category = categoryOptions.first { it.equals(art.category, ignoreCase = true) }
                                            customCategory = ""
                                        } else {
                                            customCategory = art.category
                                        }
                                        thumbnailUrl = art.imageUrl.orEmpty()
                                        summary = art.summary
                                        language = art.language.ifBlank { "English" }
                                        publicationMonth = art.month.ifBlank { "November" }
                                        publicationYear = art.year.ifBlank { "2026" }
                                        publishedDate = art.publishedDate
                                        status = if (art.status.equals("DRAFT", ignoreCase = true)) "DRAFT" else "PUBLISHED"
                                        formError = null
                                    }, modifier = Modifier.testTag("admin_ext_edit_${art.id}")) { Text("Edit", fontSize = 11.5.sp) }

                                    val isPublished = art.status.equals("PUBLISHED", ignoreCase = true)
                                    TextButton(onClick = {
                                        val nextStatus = if (isPublished) "DRAFT" else "PUBLISHED"
                                        scope.launch {
                                            val res = CurrentAffairsDepartmentEngine.saveExternalArticleConfirmed(
                                                article = art.copy(status = nextStatus, isArchived = false),
                                                auditAction = if (nextStatus == "PUBLISHED") "PUBLISH_EXTERNAL_ARTICLE" else "UNPUBLISH_EXTERNAL_ARTICLE"
                                            )
                                            Toast.makeText(
                                                context,
                                                if (res.isSuccess) {
                                                    if (nextStatus == "PUBLISHED") "External article published." else "Moved to Draft."
                                                } else {
                                                    res.exceptionOrNull()?.message ?: "Status update failed."
                                                },
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }) {
                                        Text(
                                            text = if (isPublished) "Unpublish" else "Publish",
                                            fontSize = 11.5.sp,
                                            color = if (isPublished) Color(0xFFD97706) else Color(0xFF059669)
                                        )
                                    }

                                    TextButton(onClick = {
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(art.externalUrl)))
                                        } catch (_: Exception) {
                                            Toast.makeText(context, "Unable to open browser for this URL.", Toast.LENGTH_SHORT).show()
                                        }
                                    }) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Open Link", fontSize = 11.5.sp)
                                    }

                                    TextButton(onClick = { pendingDeleteTarget = art }) {
                                        Text("Delete", fontSize = 11.5.sp, color = Color(0xFFDC2626))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Delete Confirmation Dialog
    if (pendingDeleteTarget != null) {
        val target = pendingDeleteTarget!!
        AlertDialog(
            onDismissRequest = { pendingDeleteTarget = null },
            title = { Text("Delete External Article", fontWeight = FontWeight.Bold) },
            text = {
                Text("Permanently remove \"${target.title}\" (${target.sourceWebsiteName}) from this app?")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    onClick = {
                        pendingDeleteTarget = null
                        scope.launch {
                            val res = CurrentAffairsDepartmentEngine.deleteExternalArticleConfirmed(target)
                            Toast.makeText(
                                context,
                                if (res.isSuccess) "External article deleted." else (res.exceptionOrNull()?.message ?: "Delete failed."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Review & Approve Translations Modal (Mother Tongue + Urdu RTL)
    reviewingArticle?.let { targetArticle ->
        ExternalArticleTranslationReviewDialog(
            article = targetArticle,
            motherLang = motherLang,
            onDismiss = { reviewingArticle = null },
            onSaved = {
                reviewingArticle = null
            }
        )
    }

    fullReviewArticle?.let { targetArticle ->
        AdminUrlArticleTranslationDialog(
            initialTarget = UrlReviewTarget.ExternalCa(targetArticle),
            onDismiss = { fullReviewArticle = null },
            onUpdated = { fullReviewArticle = null }
        )
    }
}

@Composable
private fun ExternalArticleTranslationReviewDialog(
    article: CurrentAffair,
    motherLang: com.example.model.SupportedLanguage,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var motherTitle by remember(article.id) {
        mutableStateOf(article.localizedTitles?.get(motherLang.code).orEmpty())
    }
    var motherSummary by remember(article.id) {
        mutableStateOf(article.localizedSummaries?.get(motherLang.code).orEmpty())
    }
    var motherStatus by remember(article.id) {
        mutableStateOf(article.resolvedTranslationStatus(motherLang.code))
    }
    var motherError by remember(article.id) {
        mutableStateOf(article.resolvedTranslationError(motherLang.code))
    }

    var urduTitle by remember(article.id) {
        mutableStateOf(article.localizedTitles?.get("ur").orEmpty())
    }
    var urduSummary by remember(article.id) {
        mutableStateOf(article.localizedSummaries?.get("ur").orEmpty())
    }
    var urduStatus by remember(article.id) {
        mutableStateOf(article.resolvedTranslationStatus("ur"))
    }
    var urduError by remember(article.id) {
        mutableStateOf(article.resolvedTranslationError("ur"))
    }
    var urduRejectionNote by remember(article.id) {
        mutableStateOf(article.resolvedRejectionNote("ur"))
    }

    var isTranslating by remember { mutableStateOf(false) }
    var isSavingReview by remember { mutableStateOf(false) }
    var reviewError by remember { mutableStateOf<String?>(null) }

    fun persistExternalTranslationUpdate(auditAction: String) {
        val nextTitles = (article.localizedTitles ?: emptyMap()).toMutableMap().apply {
            put("en", article.title)
            if (motherTitle.isNotBlank()) put(motherLang.code, motherTitle.trim()) else remove(motherLang.code)
            if (urduTitle.isNotBlank()) put("ur", urduTitle.trim()) else remove("ur")
        }
        val nextSummaries = (article.localizedSummaries ?: emptyMap()).toMutableMap().apply {
            if (article.summary.isNotBlank()) put("en", article.summary)
            if (motherSummary.isNotBlank()) put(motherLang.code, motherSummary.trim()) else remove(motherLang.code)
            if (urduSummary.isNotBlank()) put("ur", urduSummary.trim()) else remove("ur")
        }
        val nextApprovals = (article.approvedLanguages ?: mapOf("en" to true)).toMutableMap().apply {
            put("en", true)
            put(motherLang.code, motherStatus == TranslationWorkflowStatus.APPROVED && motherTitle.isNotBlank())
            put("ur", urduStatus == TranslationWorkflowStatus.APPROVED && urduTitle.isNotBlank())
        }
        val nextStatuses = (article.translationStatuses ?: emptyMap()).toMutableMap().apply {
            put(motherLang.code, motherStatus.code)
            put("ur", urduStatus.code)
        }
        val nextErrors = (article.translationErrors ?: emptyMap()).toMutableMap().apply {
            if (motherError.isNotBlank()) put(motherLang.code, motherError) else remove(motherLang.code)
            if (urduError.isNotBlank()) put("ur", urduError) else remove("ur")
        }
        val nextRejections = (article.translationRejectionNotes ?: emptyMap()).toMutableMap().apply {
            if (urduRejectionNote.isNotBlank() && urduStatus == TranslationWorkflowStatus.REJECTED) {
                put("ur", urduRejectionNote.trim())
            } else {
                remove("ur")
            }
        }
        val updated = article.copy(
            content = article.content,
            navigationTarget = "EXTERNAL_READER",
            localizedTitles = nextTitles,
            localizedSummaries = nextSummaries,
            approvedLanguages = nextApprovals,
            translationStatuses = nextStatuses,
            translationErrors = nextErrors,
            translationRejectionNotes = nextRejections,
            updatedAt = System.currentTimeMillis()
        )
        isSavingReview = true
        reviewError = null
        scope.launch {
            val res = CurrentAffairsDepartmentEngine.saveExternalArticleConfirmed(
                article = updated,
                auditAction = auditAction
            )
            isSavingReview = false
            if (res.isSuccess) {
                Toast.makeText(context, "Translations & verification status saved.", Toast.LENGTH_SHORT).show()
                onSaved()
            } else {
                reviewError = res.exceptionOrNull()?.message ?: "Save failed."
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSavingReview) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 680.dp)
                .fillMaxHeight(0.92f)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F172A))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Review & Verify Translations",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                        Text(
                            text = "Preview RTL Urdu typography, verify native Urdu script, reject with notes, or retry failed jobs.",
                            fontSize = 11.sp,
                            color = Color(0xFF94A3B8)
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !isSavingReview) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // English Published Reference
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFEEF2FF),
                        border = BorderStroke(1.dp, Color(0xFFC7D2FE)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "ENGLISH (DEFAULT • PUBLISHED)",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF3730A3)
                            )
                            Text(article.title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                            if (article.summary.isNotBlank()) {
                                Text(article.summary, fontSize = 12.sp, color = Color(0xFF334155))
                            }
                        }
                    }

                    // Translate / Retry Action Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = !isTranslating && !isSavingReview,
                            onClick = {
                                isTranslating = true
                                reviewError = null
                                scope.launch {
                                    val urOut = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
                                        title = article.title,
                                        summary = article.summary,
                                        content = "",
                                        targetLanguageCode = "ur"
                                    )
                                    if (urOut.isSuccess) {
                                        urduTitle = urOut.title
                                        urduSummary = urOut.summary
                                        urduStatus = TranslationWorkflowStatus.PENDING
                                        urduError = ""
                                    } else {
                                        urduStatus = TranslationWorkflowStatus.FAILED
                                        urduError = urOut.errorMessage
                                        reviewError = urOut.errorMessage
                                    }
                                    isTranslating = false
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("admin_ext_auto_translate_urdu_btn")
                        ) {
                            if (isTranslating) {
                                com.example.ui.components.PremiumRainbowLoader(
                                    size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                    customDiameter = 16.dp,
                                    showHaloBackdrop = false,
                                    contentDesc = "Translating article"
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Translating...", fontSize = 11.5.sp)
                            } else {
                                Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Translate / Retry Urdu", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedButton(
                            enabled = !isTranslating && !isSavingReview,
                            onClick = {
                                isTranslating = true
                                reviewError = null
                                scope.launch {
                                    val motherOut = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
                                        title = article.title,
                                        summary = article.summary,
                                        content = "",
                                        targetLanguageCode = motherLang.code
                                    )
                                    if (motherOut.isSuccess) {
                                        motherTitle = motherOut.title
                                        motherSummary = motherOut.summary
                                        motherStatus = TranslationWorkflowStatus.PENDING
                                        motherError = ""
                                    } else {
                                        motherStatus = TranslationWorkflowStatus.FAILED
                                        motherError = motherOut.errorMessage
                                    }
                                    isTranslating = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Translate ${motherLang.englishName}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Mother Tongue Section
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFF0FDF4),
                        border = BorderStroke(1.dp, Color(0xFFBBF7D0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${motherLang.englishName} (${motherLang.nativeLabel})",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFF166534)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = motherStatus.label,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (motherStatus == TranslationWorkflowStatus.APPROVED) Color(0xFF059669) else Color(0xFFD97706)
                                    )
                                    Switch(
                                        checked = motherStatus == TranslationWorkflowStatus.APPROVED,
                                        onCheckedChange = { checked ->
                                            if (checked && motherTitle.isBlank()) {
                                                Toast.makeText(context, "Enter ${motherLang.englishName} title before approving.", Toast.LENGTH_SHORT).show()
                                            } else {
                                                motherStatus = if (checked) TranslationWorkflowStatus.APPROVED else TranslationWorkflowStatus.PENDING
                                                if (checked) motherError = ""
                                            }
                                        },
                                        modifier = Modifier.testTag("admin_ext_approve_mother_switch")
                                    )
                                }
                            }
                            if (motherError.isNotBlank()) {
                                Text(motherError, fontSize = 11.sp, color = Color(0xFFB91C1C))
                            }
                            OutlinedTextField(
                                value = motherTitle,
                                onValueChange = { motherTitle = it },
                                label = { Text("${motherLang.englishName} Title") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = motherSummary,
                                onValueChange = { motherSummary = it },
                                label = { Text("${motherLang.englishName} Summary") },
                                minLines = 2,
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // Urdu Section (RTL + Nastaliq Preview + Approve / Reject)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFFAF5FF),
                        border = BorderStroke(1.dp, Color(0xFFE9D5FF)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Urdu (اردو • RTL)",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF6B21A8)
                                    )
                                    Text(
                                        text = "Status: ${urduStatus.label}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when (urduStatus) {
                                            TranslationWorkflowStatus.APPROVED -> Color(0xFF059669)
                                            TranslationWorkflowStatus.REJECTED, TranslationWorkflowStatus.FAILED -> Color(0xFFDC2626)
                                            TranslationWorkflowStatus.PENDING -> Color(0xFFD97706)
                                        }
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Approve", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF6B21A8))
                                    Switch(
                                        checked = urduStatus == TranslationWorkflowStatus.APPROVED,
                                        onCheckedChange = { checked ->
                                            if (checked) {
                                                val titleCheck = EducationalTranslationEngine.validateTranslationOutput("ur", urduTitle, article.title)
                                                val sumCheck = if (urduSummary.isNotBlank()) {
                                                    EducationalTranslationEngine.validateTranslationOutput("ur", urduSummary, article.summary)
                                                } else null
                                                if (!titleCheck.isValid) {
                                                    urduStatus = TranslationWorkflowStatus.FAILED
                                                    urduError = titleCheck.errorMessage
                                                    reviewError = titleCheck.errorMessage
                                                } else if (sumCheck != null && !sumCheck.isValid) {
                                                    urduStatus = TranslationWorkflowStatus.FAILED
                                                    urduError = sumCheck.errorMessage
                                                    reviewError = sumCheck.errorMessage
                                                } else {
                                                    urduStatus = TranslationWorkflowStatus.APPROVED
                                                    urduError = ""
                                                    urduRejectionNote = ""
                                                    reviewError = null
                                                }
                                            } else {
                                                urduStatus = TranslationWorkflowStatus.PENDING
                                            }
                                        },
                                        modifier = Modifier.testTag("admin_ext_approve_urdu_switch")
                                    )
                                }
                            }

                            if (urduError.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFFFEF2F2),
                                    border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                                    modifier = Modifier.fillMaxWidth().testTag("admin_ext_urdu_error_banner")
                                ) {
                                    Text(
                                        text = urduError,
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF991B1B),
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }

                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = urduTitle,
                                        onValueChange = {
                                            urduTitle = it
                                            if (urduStatus == TranslationWorkflowStatus.FAILED) urduStatus = TranslationWorkflowStatus.PENDING
                                            reviewError = null
                                        },
                                        label = { Text("Urdu Title (اردو عنوان)") },
                                        textStyle = applyLanguageTypography(MaterialTheme.typography.bodyLarge, "ur", preferCompactUi = false),
                                        modifier = Modifier.fillMaxWidth().testTag("admin_ext_urdu_title_input")
                                    )
                                    OutlinedTextField(
                                        value = urduSummary,
                                        onValueChange = {
                                            urduSummary = it
                                            if (urduStatus == TranslationWorkflowStatus.FAILED) urduStatus = TranslationWorkflowStatus.PENDING
                                            reviewError = null
                                        },
                                        label = { Text("Urdu Summary (اردو خلاصہ)") },
                                        textStyle = applyLanguageTypography(MaterialTheme.typography.bodyMedium, "ur", preferCompactUi = false),
                                        minLines = 2,
                                        maxLines = 4,
                                        modifier = Modifier.fillMaxWidth().testTag("admin_ext_urdu_summary_input")
                                    )
                                }
                            }

                            // Live RTL Nastaliq Preview Card
                            if (urduTitle.isNotBlank() || urduSummary.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color(0xFFD8B4FE)),
                                    modifier = Modifier.fillMaxWidth().testTag("admin_ext_urdu_rtl_preview")
                                ) {
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "لائیو اردو پیش نظارہ",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = UrduNastaliqFontFamily,
                                                color = Color(0xFF7C3AED)
                                            )
                                            if (urduTitle.isNotBlank()) {
                                                Text(
                                                    text = urduTitle,
                                                    style = applyLanguageTypography(MaterialTheme.typography.titleMedium, "ur")
                                                )
                                            }
                                            if (urduSummary.isNotBlank()) {
                                                Text(
                                                    text = urduSummary,
                                                    style = applyLanguageTypography(MaterialTheme.typography.bodyMedium, "ur"),
                                                    color = Color(0xFF334155)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Reject / Rejection Reason Controls
                            OutlinedTextField(
                                value = urduRejectionNote,
                                onValueChange = { urduRejectionNote = it },
                                label = { Text("Rejection / Review Note (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("admin_ext_urdu_reject_note_input")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    enabled = !isSavingReview,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                    onClick = {
                                        urduStatus = TranslationWorkflowStatus.REJECTED
                                        urduError = ""
                                        if (urduRejectionNote.isBlank()) {
                                            urduRejectionNote = "Needs Urdu script or terminology correction"
                                        }
                                        persistExternalTranslationUpdate("REJECT_EXTERNAL_ARTICLE_URDU")
                                    },
                                    modifier = Modifier.weight(1f).testTag("admin_ext_reject_urdu_btn")
                                ) {
                                    Icon(Icons.Default.ThumbDown, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Reject Urdu", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }

                                Button(
                                    enabled = !isSavingReview,
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED)),
                                    onClick = {
                                        val titleCheck = EducationalTranslationEngine.validateTranslationOutput("ur", urduTitle, article.title)
                                        val sumCheck = if (urduSummary.isNotBlank()) {
                                            EducationalTranslationEngine.validateTranslationOutput("ur", urduSummary, article.summary)
                                        } else null
                                        if (!titleCheck.isValid) {
                                            urduStatus = TranslationWorkflowStatus.FAILED
                                            urduError = titleCheck.errorMessage
                                            reviewError = titleCheck.errorMessage
                                        } else if (sumCheck != null && !sumCheck.isValid) {
                                            urduStatus = TranslationWorkflowStatus.FAILED
                                            urduError = sumCheck.errorMessage
                                            reviewError = sumCheck.errorMessage
                                        } else {
                                            urduStatus = TranslationWorkflowStatus.APPROVED
                                            urduError = ""
                                            urduRejectionNote = ""
                                            reviewError = null
                                            persistExternalTranslationUpdate("APPROVE_EXTERNAL_ARTICLE_URDU")
                                        }
                                    },
                                    modifier = Modifier.weight(1f).testTag("admin_ext_approve_urdu_btn")
                                ) {
                                    Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Approve Urdu", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    if (reviewError != null) {
                        Text(reviewError!!, fontSize = 12.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFFF8FAFC))
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSavingReview,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        enabled = !isSavingReview,
                        onClick = {
                            if (urduStatus == TranslationWorkflowStatus.APPROVED) {
                                val titleCheck = EducationalTranslationEngine.validateTranslationOutput("ur", urduTitle, article.title)
                                if (!titleCheck.isValid) {
                                    urduStatus = TranslationWorkflowStatus.FAILED
                                    urduError = titleCheck.errorMessage
                                    reviewError = titleCheck.errorMessage
                                    return@Button
                                }
                            }
                            persistExternalTranslationUpdate("REVIEW_EXTERNAL_ARTICLE_TRANSLATIONS")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("admin_ext_save_review_button")
                    ) {
                        if (isSavingReview) {
                            com.example.ui.components.PremiumRainbowLoader(
                                size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                customDiameter = 18.dp,
                                showHaloBackdrop = false,
                                contentDesc = "Saving review"
                            )
                        } else {
                            Text("Save Review", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
