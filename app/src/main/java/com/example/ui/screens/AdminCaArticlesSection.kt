package com.example.ui.screens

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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.example.model.ArticleAttachment
import com.example.model.CurrentAffair
import com.example.model.SupportedLanguageCatalog
import com.example.model.TranslationWorkflowStatus
import com.example.ui.theme.UrduNastaliqFontFamily
import com.example.ui.theme.applyLanguageTypography
import com.example.util.CurrentAffairsDepartmentEngine
import com.example.util.EducationalTranslationEngine
import com.example.util.FirebaseSyncManager
import com.example.util.MultilingualExamManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Advanced Articles Management CMS:
 * - Rich-text formatting toolbar (H2, Bold, Bullet, Quote)
 * - Zero-permission Photo Picker cover image upload & PDF attachments with progress/retry
 * - Autosave draft recovery, validation, duplicate title detection
 * - Draft / Scheduled / Published / Archived lifecycle
 * - Version history with 1-click restore, in-app user preview
 * - Search, filter, sort, multi-select bulk actions, delete confirmation
 */
@Composable
fun AdminCaArticlesSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeAppId by SampleData.currentActiveAppId
    val config = SampleData.getCurrentAffairsDepartmentConfig(activeAppId)

    val allArticles = SampleData.currentAffairsState.filter {
        !it.isExternalArticle &&
            (it.appId == activeAppId || it.mappedAppIds.contains(activeAppId) || it.mappedAppIds.contains("ALL"))
    }

    // Editor form state
    var editingId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var summary by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(config.categories.firstOrNull() ?: "AP Current Affairs") }
    var month by remember { mutableStateOf("November") }
    var year by remember { mutableStateOf("2026") }
    var publishedDate by remember { mutableStateOf(CurrentAffairsDepartmentEngine.currentDateStr()) }
    var tagsCsv by remember { mutableStateOf("") }
    var keyPointsRaw by remember { mutableStateOf("") }
    var sourceUrl by remember { mutableStateOf("") }
    var authorName by remember { mutableStateOf("") }
    var imageUrl by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf<List<ArticleAttachment>>(emptyList()) }
    var status by remember { mutableStateOf("PUBLISHED") }
    var scheduledDate by remember { mutableStateOf("") }
    var scheduledTime by remember { mutableStateOf("09:00") }
    var isFeatured by remember { mutableStateOf(false) }

    var isUploadingMedia by remember { mutableStateOf(false) }
    var mediaProgress by remember { mutableFloatStateOf(0f) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    // Autosave draft recovery
    var autosaveAvailable by remember(activeAppId) {
        mutableStateOf(CurrentAffairsDepartmentEngine.loadArticleAutosaveDraft(context, activeAppId))
    }

    LaunchedEffect(title, summary, content, category, tagsCsv, keyPointsRaw) {
        if (editingId == null && (title.isNotBlank() || content.isNotBlank())) {
            CurrentAffairsDepartmentEngine.saveArticleAutosaveDraft(
                context = context,
                appId = activeAppId,
                title = title,
                summary = summary,
                content = content,
                category = category,
                tagsCsv = tagsCsv,
                keyPointsRaw = keyPointsRaw
            )
        }
    }

    // List filters, search, sort & multi-select
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var sortMode by remember { mutableStateOf("Newest") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Dialogs
    var previewArticle by remember { mutableStateOf<CurrentAffair?>(null) }
    var historyArticle by remember { mutableStateOf<CurrentAffair?>(null) }
    var reviewingTranslationsArticle by remember { mutableStateOf<CurrentAffair?>(null) }
    var pendingDeleteTargets by remember { mutableStateOf<List<CurrentAffair>>(emptyList()) }
    val motherLangCode = remember(activeAppId) {
        MultilingualExamManager.getSecondaryLanguageForExam(activeAppId)
    }

    val duplicateReport = remember(title, allArticles, editingId) {
        CurrentAffairsDepartmentEngine.findDuplicateArticles(
            candidate = CurrentAffair(
                id = editingId ?: "__new__",
                month = month,
                year = year,
                title = title,
                content = content,
                publishedDate = CurrentAffairsDepartmentEngine.currentDateStr()
            ),
            existing = allArticles
        )
    }

    // Zero-permission Photo Picker for cover image
    val coverImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            isUploadingMedia = true
            mediaProgress = 10f
            editorError = null
            scope.launch {
                val res = FirebaseSyncManager.uploadCurrentAffairsImageAndAwait(
                    appId = activeAppId,
                    imageUri = uri,
                    folderSegment = "articles",
                    fileName = "article_cover.jpg",
                    onProgress = { mediaProgress = it }
                )
                isUploadingMedia = false
                if (res.isSuccess) {
                    imageUrl = res.getOrThrow().downloadUrl
                    Toast.makeText(context, "Cover image uploaded.", Toast.LENGTH_SHORT).show()
                } else {
                    editorError = res.exceptionOrNull()?.message ?: "Cover image upload failed."
                }
            }
        }
    }

    // Zero-permission SAF picker for PDF attachments
    val attachmentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            isUploadingMedia = true
            mediaProgress = 10f
            editorError = null
            scope.launch {
                val res = FirebaseSyncManager.uploadCurrentAffairsModulePdfAndAwait(
                    context = context,
                    appId = activeAppId,
                    month = month,
                    year = year,
                    pdfUri = uri,
                    folderSegment = "attachments",
                    onProgress = { mediaProgress = it }
                )
                isUploadingMedia = false
                if (res.isSuccess) {
                    val uploaded = res.getOrThrow()
                    attachments = attachments + ArticleAttachment(
                        name = "${title.ifBlank { "Article" }.take(28)}.pdf",
                        url = uploaded.downloadUrl,
                        storagePath = uploaded.storagePath,
                        sizeBytes = uploaded.verifiedSizeBytes
                    )
                    Toast.makeText(context, "Attachment uploaded.", Toast.LENGTH_SHORT).show()
                } else {
                    editorError = res.exceptionOrNull()?.message ?: "Attachment upload failed."
                }
            }
        }
    }

    fun clearEditor() {
        editingId = null
        title = ""
        summary = ""
        content = ""
        publishedDate = CurrentAffairsDepartmentEngine.currentDateStr()
        tagsCsv = ""
        keyPointsRaw = ""
        sourceUrl = ""
        authorName = ""
        imageUrl = ""
        attachments = emptyList()
        status = "PUBLISHED"
        scheduledDate = ""
        isFeatured = false
        editorError = null
    }

    fun buildCandidateArticle(): CurrentAffair {
        val existing = editingId?.let { id -> allArticles.find { it.id == id } }
        val words = content.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        val readMinutes = (words / 180).coerceAtLeast(1)
        val resolvedPublishedDate = publishedDate.trim().ifBlank {
            existing?.publishedDate ?: CurrentAffairsDepartmentEngine.currentDateStr()
        }
        return CurrentAffair(
            id = editingId ?: "art-${UUID.randomUUID().toString().take(10)}",
            appId = activeAppId,
            mappedAppIds = listOf(activeAppId),
            month = month.trim(),
            year = year.trim(),
            category = category.trim().ifBlank { "AP Current Affairs" },
            title = title.trim(),
            summary = summary.trim(),
            content = content.trim(),
            keyPoints = keyPointsRaw.lines().map { it.trim() }.filter { it.isNotBlank() },
            tags = tagsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
            attachments = attachments,
            sourceUrl = sourceUrl.trim().takeIf { it.isNotBlank() },
            imageUrl = imageUrl.trim().takeIf { it.isNotBlank() },
            publishedDate = resolvedPublishedDate,
            readTimeMinutes = readMinutes,
            status = status,
            isFeatured = isFeatured,
            isArchived = status.equals("ARCHIVED", ignoreCase = true),
            scheduledDate = scheduledDate.trim(),
            scheduledTime = scheduledTime.trim().ifBlank { "09:00" },
            authorName = authorName.trim(),
            localizedTitles = existing?.localizedTitles.orEmpty().toMutableMap().apply {
                put("en", title.trim())
            },
            localizedSummaries = existing?.localizedSummaries.orEmpty().toMutableMap().apply {
                put("en", summary.trim())
            },
            localizedContents = existing?.localizedContents.orEmpty().toMutableMap().apply {
                put("en", content.trim())
            },
            localizedKeyPoints = existing?.localizedKeyPoints.orEmpty().toMutableMap().apply {
                put("en", keyPointsRaw.lines().map { it.trim() }.filter { it.isNotBlank() })
            },
            approvedLanguages = existing?.approvedLanguages.orEmpty().toMutableMap().apply {
                put("en", true)
            },
            versionHistory = existing?.versionHistory ?: emptyList(),
            updatedAt = System.currentTimeMillis(),
            isSampleContent = existing?.isSampleContent ?: false
        )
    }

    val filteredArticles = remember(allArticles, searchQuery, statusFilter, sortMode) {
        val q = searchQuery.trim()
        allArticles.filter { art ->
            val stOk = when (statusFilter) {
                "PUBLISHED" -> !art.isArchived && art.status.equals("PUBLISHED", true)
                "DRAFT" -> !art.isArchived && art.status.equals("DRAFT", true)
                "SCHEDULED" -> !art.isArchived && art.status.equals("SCHEDULED", true)
                "ARCHIVED" -> art.isArchived || art.status.equals("ARCHIVED", true)
                else -> true
            }
            val searchOk = q.isBlank() ||
                art.title.contains(q, true) ||
                art.category.contains(q, true) ||
                art.tags.any { it.contains(q, true) }
            stOk && searchOk
        }.let { list ->
            when (sortMode) {
                "Title A-Z" -> list.sortedBy { it.title.lowercase() }
                "Featured" -> list.sortedWith(compareByDescending<CurrentAffair> { it.isFeatured }.thenByDescending { it.publishedDate })
                else -> list.sortedWith(compareByDescending<CurrentAffair> { it.updatedAt }.thenByDescending { it.publishedDate })
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_ca_articles_section"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Autosave Recovery Banner
        if (autosaveAvailable != null && editingId == null && title.isBlank() && content.isBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFFFFBEB),
                border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Autosaved Draft Available", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF92400E))
                        Text(autosaveAvailable!!.title.ifBlank { "Untitled draft" }, fontSize = 11.5.sp, color = Color(0xFF78350F), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = {
                        val d = autosaveAvailable!!
                        title = d.title
                        summary = d.summary
                        content = d.content
                        category = d.category
                        tagsCsv = d.tagsCsv
                        keyPointsRaw = d.keyPointsRaw
                        autosaveAvailable = null
                    }) { Text("Restore", fontWeight = FontWeight.Bold) }
                    TextButton(onClick = {
                        CurrentAffairsDepartmentEngine.clearArticleAutosaveDraft(context, activeAppId)
                        autosaveAvailable = null
                    }) { Text("Discard", color = Color(0xFFDC2626)) }
                }
            }
        }

        // ARTICLE EDITOR CARD
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0))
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
                        text = if (editingId != null) "Edit Article" else "Compose New Article",
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A)
                    )
                    TextButton(
                        onClick = { previewArticle = buildCandidateArticle() },
                        enabled = title.isNotBlank() || content.isNotBlank()
                    ) {
                        Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Preview", fontSize = 12.sp)
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Article Title *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ca_article_title_input")
                )

                if (duplicateReport.hasDuplicates) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFFFF7ED),
                        border = BorderStroke(1.dp, Color(0xFFFDBA74)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "⚠ ${duplicateReport.message}",
                            fontSize = 12.sp,
                            color = Color(0xFFC2410C),
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("SEO Summary / Brief Digest (1–2 lines)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                // Rich-Text Formatting Toolbar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(onClick = { content = "$content\n## Section Heading\n" }, label = { Text("H2 Heading", fontSize = 11.sp) })
                    AssistChip(onClick = { content = "$content **Bold Text** " }, label = { Text("Bold", fontSize = 11.sp) })
                    AssistChip(onClick = { content = "$content\n• Key point" }, label = { Text("• Bullet", fontSize = 11.sp) })
                    AssistChip(onClick = { content = "$content\n> Important quote" }, label = { Text("Quote", fontSize = 11.sp) })
                }

                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Article Body (Rich Text) *") },
                    minLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ca_article_body_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = month,
                        onValueChange = { month = it },
                        label = { Text("Month") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = year,
                        onValueChange = { year = it.filter { c -> c.isDigit() }.take(4) },
                        label = { Text("Year") },
                        singleLine = true,
                        modifier = Modifier.width(100.dp)
                    )
                }

                OutlinedTextField(
                    value = publishedDate,
                    onValueChange = { publishedDate = it },
                    label = { Text("Publication Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_ca_article_published_date_input")
                )

                // Category Chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    config.categories.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = keyPointsRaw,
                    onValueChange = { keyPointsRaw = it },
                    label = { Text("Key Exam Takeaways (one per line)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = tagsCsv,
                        onValueChange = { tagsCsv = it },
                        label = { Text("Tags (comma separated)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = authorName,
                        onValueChange = { authorName = it },
                        label = { Text("Author") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = sourceUrl,
                    onValueChange = { sourceUrl = it },
                    label = { Text("Official Source URL (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Cover Image & Attachments
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !isUploadingMedia,
                        onClick = {
                            coverImagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (imageUrl.isBlank()) "Cover Image" else "Change Image", fontSize = 11.5.sp)
                    }
                    OutlinedButton(
                        enabled = !isUploadingMedia,
                        onClick = { attachmentPicker.launch(arrayOf("application/pdf", "application/octet-stream")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Attach PDF (${attachments.size})", fontSize = 11.5.sp)
                    }
                }
                if (isUploadingMedia) {
                    LinearProgressIndicator(
                        progress = { (mediaProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Publication Status & Featured Toggle
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf("PUBLISHED", "DRAFT", "SCHEDULED", "ARCHIVED").forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st, fontSize = 11.sp) }
                        )
                    }
                }
                if (status == "SCHEDULED") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = scheduledDate,
                            onValueChange = { scheduledDate = it },
                            label = { Text("Date (YYYY-MM-DD)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = scheduledTime,
                            onValueChange = { scheduledTime = it },
                            label = { Text("Time (HH:mm)") },
                            singleLine = true,
                            modifier = Modifier.width(120.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isFeatured, onCheckedChange = { isFeatured = it })
                    Text("Pin as Featured in Latest Articles (Top 20)", fontSize = 12.5.sp)
                }

                if (editorError != null) {
                    Text(editorError!!, fontSize = 12.sp, color = Color(0xFFDC2626))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !isSaving && !isUploadingMedia,
                        onClick = {
                            val candidate = buildCandidateArticle()
                            val check = CurrentAffairsDepartmentEngine.validateArticle(candidate)
                            if (!check.isValid) {
                                editorError = check.errors.joinToString("\n")
                                return@Button
                            }
                            isSaving = true
                            editorError = null
                            scope.launch {
                                val res = CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                                    article = candidate,
                                    auditAction = if (editingId != null) "UPDATE_ARTICLE" else "CREATE_ARTICLE"
                                )
                                isSaving = false
                                if (res.isSuccess) {
                                    CurrentAffairsDepartmentEngine.clearArticleAutosaveDraft(context, activeAppId)
                                    clearEditor()
                                    Toast.makeText(context, "Article synced to cloud.", Toast.LENGTH_SHORT).show()
                                } else {
                                    editorError = res.exceptionOrNull()?.message ?: "Cloud save failed. Please retry."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("admin_ca_save_article_button")
                    ) {
                        if (isSaving) {
                            com.example.ui.components.PremiumRainbowLoader(
                                size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                customDiameter = 18.dp,
                                showHaloBackdrop = false,
                                contentDesc = "Syncing article"
                            )
                        } else {
                            Text(if (editingId != null) "Update & Sync Article" else "Save & Sync Article", fontWeight = FontWeight.Bold)
                        }
                    }
                    if (editingId != null) {
                        OutlinedButton(onClick = { clearEditor() }) { Text("Cancel") }
                    }
                }
            }
        }

        // SEARCH, FILTER & MULTI-SELECT BULK MANAGEMENT
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Manage Articles (${filteredArticles.size})", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search by title, category, or tag...", fontSize = 12.5.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL", "PUBLISHED", "DRAFT", "SCHEDULED", "ARCHIVED").forEach { f ->
                        FilterChip(
                            selected = statusFilter == f,
                            onClick = { statusFilter = f },
                            label = { Text(f, fontSize = 11.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Sort:", fontSize = 11.5.sp, color = Color(0xFF64748B))
                    listOf("Newest", "Title A-Z", "Featured").forEach { s ->
                        AssistChip(onClick = { sortMode = s }, label = { Text(s, fontSize = 11.sp) })
                    }
                }

                // Multi-Select Bulk Action Bar
                if (selectedIds.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFEEF2FF),
                        border = BorderStroke(1.dp, Color(0xFFC7D2FE)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${selectedIds.size} selected", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3730A3))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                fun applyBulkStatus(targetStatus: String, archived: Boolean) {
                                    val targets = allArticles.filter { selectedIds.contains(it.id) }
                                    scope.launch {
                                        var okCount = 0
                                        targets.forEach { art ->
                                            val res = CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                                                article = art.copy(status = targetStatus, isArchived = archived),
                                                auditAction = "BULK_$targetStatus"
                                            )
                                            if (res.isSuccess) okCount++
                                        }
                                        selectedIds = emptySet()
                                        Toast.makeText(context, "$okCount/${targets.size} articles updated in cloud.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                Button(onClick = { applyBulkStatus("PUBLISHED", false) }) { Text("Publish", fontSize = 11.sp) }
                                OutlinedButton(onClick = { applyBulkStatus("DRAFT", false) }) { Text("Unpublish", fontSize = 11.sp) }
                                OutlinedButton(onClick = { applyBulkStatus("ARCHIVED", true) }) { Text("Archive", fontSize = 11.sp) }
                                Button(
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED)),
                                    onClick = {
                                        val targets = allArticles.filter { selectedIds.contains(it.id) }
                                        scope.launch {
                                            var approved = 0
                                            var blocked = 0
                                            targets.forEach { art ->
                                                val urTitle = art.localizedTitles?.get("ur").orEmpty().trim()
                                                val urBody = art.localizedContents?.get("ur").orEmpty().trim()
                                                val check = if (urBody.isNotBlank()) {
                                                    EducationalTranslationEngine.validateTranslationOutput("ur", "$urTitle\n$urBody", "${art.title}\n${art.content}")
                                                } else {
                                                    EducationalTranslationEngine.validateTranslationOutput("ur", urTitle, art.title)
                                                }
                                                val nextStatuses = (art.translationStatuses ?: emptyMap()).toMutableMap()
                                                val nextErrors = (art.translationErrors ?: emptyMap()).toMutableMap()
                                                val nextNotes = (art.translationRejectionNotes ?: emptyMap()).toMutableMap()
                                                val nextApprovals = (art.approvedLanguages ?: mapOf("en" to true)).toMutableMap()
                                                if (urTitle.isNotBlank() && check.isValid) {
                                                    nextApprovals["ur"] = true
                                                    nextStatuses["ur"] = TranslationWorkflowStatus.APPROVED.code
                                                    nextErrors.remove("ur")
                                                    nextNotes.remove("ur")
                                                    approved++
                                                } else {
                                                    nextApprovals["ur"] = false
                                                    nextStatuses["ur"] = TranslationWorkflowStatus.FAILED.code
                                                    nextErrors["ur"] = if (urTitle.isBlank()) "Missing Urdu translation." else check.errorMessage
                                                    blocked++
                                                }
                                                CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                                                    article = art.copy(
                                                        approvedLanguages = nextApprovals,
                                                        translationStatuses = nextStatuses,
                                                        translationErrors = nextErrors,
                                                        translationRejectionNotes = nextNotes,
                                                        updatedAt = System.currentTimeMillis()
                                                    ),
                                                    auditAction = "BULK_APPROVE_URDU_ARTICLES"
                                                )
                                            }
                                            selectedIds = emptySet()
                                            Toast.makeText(
                                                context,
                                                "Approved $approved Urdu article(s)" + if (blocked > 0) ", $blocked blocked/failed" else "",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    },
                                    modifier = Modifier.testTag("admin_ca_bulk_approve_urdu_btn")
                                ) { Text("Approve Valid Urdu", fontSize = 11.sp) }
                                OutlinedButton(onClick = {
                                    pendingDeleteTargets = allArticles.filter { selectedIds.contains(it.id) }
                                }) { Text("Delete", fontSize = 11.sp, color = Color(0xFFDC2626)) }
                            }
                        }
                    }
                }

                filteredArticles.forEach { art ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Checkbox(
                                    checked = selectedIds.contains(art.id),
                                    onCheckedChange = { checked ->
                                        selectedIds = if (checked) selectedIds + art.id else selectedIds - art.id
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(art.title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${art.category} • ${art.month} ${art.year} • ${art.publishedDate}", fontSize = 11.sp, color = Color(0xFF64748B))
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (art.isSampleContent) {
                                        AdminCaStatusPill(text = "SAMPLE", color = Color(0xFFC2410C))
                                    }
                                    AdminCaStatusPill(
                                        text = if (art.isArchived) "ARCHIVED" else art.status,
                                        color = when {
                                            art.isArchived -> Color(0xFF64748B)
                                            art.status == "PUBLISHED" -> Color(0xFF059669)
                                            art.status == "SCHEDULED" -> Color(0xFF7C3AED)
                                            else -> Color(0xFFD97706)
                                        }
                                    )
                                }
                            }
                            val urduStatus = art.resolvedTranslationStatus("ur")
                            val urduErr = art.resolvedTranslationError("ur")
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AdminCaStatusPill(
                                    text = "UR: ${urduStatus.label}",
                                    color = when (urduStatus) {
                                        TranslationWorkflowStatus.APPROVED -> Color(0xFF7C3AED)
                                        TranslationWorkflowStatus.REJECTED, TranslationWorkflowStatus.FAILED -> Color(0xFFDC2626)
                                        TranslationWorkflowStatus.PENDING -> Color(0xFFD97706)
                                    }
                                )
                            }
                            if (urduStatus == TranslationWorkflowStatus.FAILED && urduErr.isNotBlank()) {
                                Text("Urdu Error: $urduErr", fontSize = 11.sp, color = Color(0xFFB91C1C))
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                TextButton(onClick = {
                                    editingId = art.id
                                    title = art.title
                                    summary = art.summary
                                    content = art.content
                                    category = art.category
                                    month = art.month
                                    year = art.year
                                    publishedDate = art.publishedDate
                                    tagsCsv = art.tags.joinToString(", ")
                                    keyPointsRaw = art.keyPoints.joinToString("\n")
                                    sourceUrl = art.sourceUrl.orEmpty()
                                    authorName = art.authorName
                                    imageUrl = art.imageUrl.orEmpty()
                                    attachments = art.attachments
                                    status = art.status
                                    scheduledDate = art.scheduledDate
                                    scheduledTime = art.scheduledTime
                                    isFeatured = art.isFeatured
                                }) { Text("Edit", fontSize = 11.5.sp) }
                                TextButton(onClick = { reviewingTranslationsArticle = art }) {
                                    Text("Review Translations", fontSize = 11.5.sp, color = Color(0xFF2563EB))
                                }
                                TextButton(onClick = { previewArticle = art }) { Text("Preview", fontSize = 11.5.sp) }
                                if (art.isArchived || !art.status.equals("PUBLISHED", true)) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            val res = CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                                                article = art.copy(status = "PUBLISHED", isArchived = false),
                                                auditAction = "PUBLISH_ARTICLE"
                                            )
                                            Toast.makeText(
                                                context,
                                                if (res.isSuccess) "Article published live." else "Publish failed.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }) { Text("Publish", fontSize = 11.5.sp, color = Color(0xFF059669)) }
                                } else {
                                    TextButton(onClick = {
                                        scope.launch {
                                            val res = CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                                                article = art.copy(status = "DRAFT", isArchived = false),
                                                auditAction = "UNPUBLISH_ARTICLE"
                                            )
                                            Toast.makeText(
                                                context,
                                                if (res.isSuccess) "Article moved to Draft." else "Update failed.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }) { Text("Unpublish", fontSize = 11.5.sp, color = Color(0xFFD97706)) }
                                }
                                if (!art.isArchived) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            val res = CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                                                article = art.copy(status = "ARCHIVED", isArchived = true),
                                                auditAction = "ARCHIVE_ARTICLE"
                                            )
                                            Toast.makeText(
                                                context,
                                                if (res.isSuccess) "Article archived." else "Archive failed.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }) { Text("Archive", fontSize = 11.5.sp, color = Color(0xFF475569)) }
                                }
                                TextButton(onClick = { historyArticle = art }) {
                                    Text("Versions (${art.versionHistory.size})", fontSize = 11.5.sp)
                                }
                                TextButton(onClick = { pendingDeleteTargets = listOf(art) }) {
                                    Text("Delete", fontSize = 11.5.sp, color = Color(0xFFDC2626))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Version History Modal
    if (historyArticle != null) {
        val target = historyArticle!!
        val fmt = remember { SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US) }
        AlertDialog(
            onDismissRequest = { historyArticle = null },
            title = { Text("Version History", fontWeight = FontWeight.Bold) },
            text = {
                if (target.versionHistory.isEmpty()) {
                    Text("No prior revisions recorded yet. Future edits automatically create restore points.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        target.versionHistory.forEach { snap ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFF8FAFC),
                                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("v${snap.versionNumber} • ${snap.title}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${snap.savedBy} • ${if (snap.savedAt > 0L) fmt.format(Date(snap.savedAt)) else ""}", fontSize = 11.sp, color = Color(0xFF64748B))
                                    }
                                    TextButton(onClick = {
                                        val restored = CurrentAffairsDepartmentEngine.restoreArticleVersion(target, snap)
                                        historyArticle = null
                                        scope.launch {
                                            val res = CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                                                article = restored,
                                                auditAction = "RESTORE_ARTICLE_VERSION",
                                                details = "Restored version v${snap.versionNumber}"
                                            )
                                            Toast.makeText(
                                                context,
                                                if (res.isSuccess) "Restored v${snap.versionNumber} & synced." else "Restore failed.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }) { Text("Restore", fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { historyArticle = null }) { Text("Close") } }
        )
    }

    // Delete Confirmation Dialog
    if (pendingDeleteTargets.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pendingDeleteTargets = emptyList() },
            title = { Text("Confirm Article Deletion", fontWeight = FontWeight.Bold) },
            text = {
                Text("Permanently delete ${pendingDeleteTargets.size} article(s) from Firestore? This cannot be undone.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                    onClick = {
                        val toDelete = pendingDeleteTargets
                        pendingDeleteTargets = emptyList()
                        scope.launch {
                            var ok = 0
                            toDelete.forEach { art ->
                                val res = CurrentAffairsDepartmentEngine.deleteArticleConfirmed(art)
                                if (res.isSuccess) ok++
                            }
                            selectedIds = emptySet()
                            Toast.makeText(context, "Deleted $ok/${toDelete.size} article(s) from cloud.", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTargets = emptyList() }) { Text("Cancel") }
            }
        )
    }

    // Live User Article Reader Preview
    if (previewArticle != null) {
        Dialog(
            onDismissRequest = { previewArticle = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            CurrentAffairsArticleDetailScreen(
                article = previewArticle!!,
                onBack = { previewArticle = null },
                onHome = { previewArticle = null },
                onOpenAttachmentPdf = { _, _ -> }
            )
        }
    }

    // Internal Article Translation Review & Approval Dialog (Mother Tongue + Urdu RTL)
    reviewingTranslationsArticle?.let { target ->
        InternalArticleTranslationReviewDialog(
            article = target,
            motherLangCode = motherLangCode,
            onDismiss = { reviewingTranslationsArticle = null },
            onSave = { updated ->
                scope.launch {
                    val res = CurrentAffairsDepartmentEngine.saveArticleConfirmed(
                        article = updated,
                        auditAction = "APPROVE_ARTICLE_TRANSLATIONS",
                        details = "Updated translations & approvals for ${updated.id}"
                    )
                    Toast.makeText(
                        context,
                        if (res.isSuccess) "Translations & approvals synced!" else "Sync failed.",
                        Toast.LENGTH_SHORT
                    ).show()
                    reviewingTranslationsArticle = null
                }
            }
        )
    }
}

@Composable
private fun InternalArticleTranslationReviewDialog(
    article: CurrentAffair,
    motherLangCode: String,
    onDismiss: () -> Unit,
    onSave: (CurrentAffair) -> Unit
) {
    val motherLang = remember(motherLangCode) { SupportedLanguageCatalog.findByCode(motherLangCode) }
    var activeLang by remember { mutableStateOf(motherLangCode) }
    var isDrafting by remember { mutableStateOf(false) }
    var reviewError by remember { mutableStateOf<String?>(null) }

    var motherTitle by remember(article.id) { mutableStateOf(article.localizedTitles?.get(motherLangCode).orEmpty()) }
    var motherSummary by remember(article.id) { mutableStateOf(article.localizedSummaries?.get(motherLangCode).orEmpty()) }
    var motherContent by remember(article.id) { mutableStateOf(article.localizedContents?.get(motherLangCode).orEmpty()) }
    var motherStatus by remember(article.id) { mutableStateOf(article.resolvedTranslationStatus(motherLangCode)) }
    var motherError by remember(article.id) { mutableStateOf(article.resolvedTranslationError(motherLangCode)) }

    var urduTitle by remember(article.id) { mutableStateOf(article.localizedTitles?.get("ur").orEmpty()) }
    var urduSummary by remember(article.id) { mutableStateOf(article.localizedSummaries?.get("ur").orEmpty()) }
    var urduContent by remember(article.id) { mutableStateOf(article.localizedContents?.get("ur").orEmpty()) }
    var urduStatus by remember(article.id) { mutableStateOf(article.resolvedTranslationStatus("ur")) }
    var urduError by remember(article.id) { mutableStateOf(article.resolvedTranslationError("ur")) }
    var urduRejectionNote by remember(article.id) { mutableStateOf(article.resolvedRejectionNote("ur")) }

    val scope = rememberCoroutineScope()

    fun buildUpdatedArticle(): CurrentAffair {
        val updatedTitles = (article.localizedTitles ?: emptyMap()).toMutableMap().apply {
            put("en", article.title)
            if (motherTitle.isNotBlank()) put(motherLangCode, motherTitle.trim()) else remove(motherLangCode)
            if (urduTitle.isNotBlank()) put("ur", urduTitle.trim()) else remove("ur")
        }
        val updatedSummaries = (article.localizedSummaries ?: emptyMap()).toMutableMap().apply {
            put("en", article.summary)
            if (motherSummary.isNotBlank()) put(motherLangCode, motherSummary.trim()) else remove(motherLangCode)
            if (urduSummary.isNotBlank()) put("ur", urduSummary.trim()) else remove("ur")
        }
        val updatedContents = (article.localizedContents ?: emptyMap()).toMutableMap().apply {
            put("en", article.content)
            if (motherContent.isNotBlank()) put(motherLangCode, motherContent.trim()) else remove(motherLangCode)
            if (urduContent.isNotBlank()) put("ur", urduContent.trim()) else remove("ur")
        }
        val updatedApprovals = (article.approvedLanguages ?: mapOf("en" to true)).toMutableMap().apply {
            put("en", true)
            put(motherLangCode, motherStatus == TranslationWorkflowStatus.APPROVED && motherTitle.isNotBlank())
            put("ur", urduStatus == TranslationWorkflowStatus.APPROVED && urduTitle.isNotBlank() && urduContent.isNotBlank())
        }
        val updatedStatuses = (article.translationStatuses ?: emptyMap()).toMutableMap().apply {
            put(motherLangCode, motherStatus.code)
            put("ur", urduStatus.code)
        }
        val updatedErrors = (article.translationErrors ?: emptyMap()).toMutableMap().apply {
            if (motherError.isNotBlank()) put(motherLangCode, motherError) else remove(motherLangCode)
            if (urduError.isNotBlank()) put("ur", urduError) else remove("ur")
        }
        val updatedNotes = (article.translationRejectionNotes ?: emptyMap()).toMutableMap().apply {
            if (urduStatus == TranslationWorkflowStatus.REJECTED && urduRejectionNote.isNotBlank()) {
                put("ur", urduRejectionNote.trim())
            } else {
                remove("ur")
            }
        }
        return article.copy(
            localizedTitles = updatedTitles,
            localizedSummaries = updatedSummaries,
            localizedContents = updatedContents,
            approvedLanguages = updatedApprovals,
            translationStatuses = updatedStatuses,
            translationErrors = updatedErrors,
            translationRejectionNotes = updatedNotes,
            updatedAt = System.currentTimeMillis()
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Surface(color = Color(0xFFF8FAFC), border = BorderStroke(1.dp, Color(0xFFE2E8F0))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Close")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Review & Verify Translations", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold)
                            Text(article.title, fontSize = 11.sp, color = Color(0xFF64748B), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(motherLangCode to motherLang.nativeLabel, "ur" to "اردو (Urdu)").distinctBy { it.first }.forEach { (code, lbl) ->
                        val selected = activeLang == code
                        Surface(
                            onClick = { activeLang = code },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) Color(0xFF2563EB) else Color(0xFFF1F5F9),
                            modifier = Modifier.weight(1f).testTag("admin_ca_lang_tab_$code")
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White else Color(0xFF334155),
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp)
                            )
                        }
                    }
                }

                val isUrduTab = activeLang == "ur"
                val activeStatus = if (isUrduTab) urduStatus else motherStatus
                val activeError = if (isUrduTab) urduError else motherError

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("English (Published by Default):", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF059669))
                            Text(article.title, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            if (article.summary.isNotBlank()) {
                                Text(article.summary, fontSize = 11.sp, color = Color(0xFF475569))
                            }
                            Text(article.content, fontSize = 11.sp, color = Color(0xFF334155))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Status: ${activeStatus.label}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = when (activeStatus) {
                                TranslationWorkflowStatus.APPROVED -> Color(0xFF059669)
                                TranslationWorkflowStatus.REJECTED, TranslationWorkflowStatus.FAILED -> Color(0xFFDC2626)
                                TranslationWorkflowStatus.PENDING -> Color(0xFFD97706)
                            }
                        )
                        OutlinedButton(
                            onClick = {
                                if (!isDrafting) {
                                    isDrafting = true
                                    reviewError = null
                                    scope.launch {
                                        val outcome = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
                                            title = article.title,
                                            summary = article.summary,
                                            content = article.content,
                                            targetLanguageCode = activeLang
                                        )
                                        if (isUrduTab) {
                                            if (outcome.isSuccess) {
                                                urduTitle = outcome.title
                                                urduSummary = outcome.summary
                                                urduContent = outcome.content
                                                urduStatus = TranslationWorkflowStatus.PENDING
                                                urduError = ""
                                            } else {
                                                urduStatus = TranslationWorkflowStatus.FAILED
                                                urduError = outcome.errorMessage
                                                reviewError = outcome.errorMessage
                                            }
                                        } else {
                                            if (outcome.isSuccess) {
                                                motherTitle = outcome.title
                                                motherSummary = outcome.summary
                                                motherContent = outcome.content
                                                motherStatus = TranslationWorkflowStatus.PENDING
                                                motherError = ""
                                            } else {
                                                motherStatus = TranslationWorkflowStatus.FAILED
                                                motherError = outcome.errorMessage
                                                reviewError = outcome.errorMessage
                                            }
                                        }
                                        isDrafting = false
                                    }
                                }
                            },
                            enabled = !isDrafting,
                            modifier = Modifier.testTag("admin_ca_translate_retry_btn")
                        ) {
                            if (isDrafting) com.example.ui.components.PremiumRainbowLoader(
                                size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                customDiameter = 16.dp,
                                showHaloBackdrop = false,
                                contentDesc = "Translating article"
                            ) else Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Translate / Retry ${if (isUrduTab) "Urdu" else motherLang.englishName}", fontSize = 11.5.sp)
                        }
                    }

                    if (activeError.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFFEF2F2),
                            border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(activeError, fontSize = 11.5.sp, color = Color(0xFF991B1B), modifier = Modifier.padding(8.dp))
                        }
                    }

                    CompositionLocalProvider(
                        LocalLayoutDirection provides if (isUrduTab) LayoutDirection.Rtl else LayoutDirection.Ltr
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = if (isUrduTab) urduTitle else motherTitle,
                                onValueChange = { if (isUrduTab) urduTitle = it else motherTitle = it },
                                label = { Text("Translated Title (${if (isUrduTab) "اردو" else motherLang.nativeLabel})") },
                                textStyle = if (isUrduTab) applyLanguageTypography(MaterialTheme.typography.bodyLarge, "ur") else LocalTextStyle.current,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = if (isUrduTab) urduSummary else motherSummary,
                                onValueChange = { if (isUrduTab) urduSummary = it else motherSummary = it },
                                label = { Text("Translated Summary") },
                                textStyle = if (isUrduTab) applyLanguageTypography(MaterialTheme.typography.bodyMedium, "ur") else LocalTextStyle.current,
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = if (isUrduTab) urduContent else motherContent,
                                onValueChange = { if (isUrduTab) urduContent = it else motherContent = it },
                                label = { Text("Translated Body") },
                                textStyle = if (isUrduTab) applyLanguageTypography(MaterialTheme.typography.bodyMedium, "ur") else LocalTextStyle.current,
                                minLines = 5,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (isUrduTab && (urduTitle.isNotBlank() || urduContent.isNotBlank())) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFFAF5FF),
                            border = BorderStroke(1.dp, Color(0xFFD8B4FE)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "لائیو اردو پیش نظارہ",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = UrduNastaliqFontFamily,
                                        color = Color(0xFF7C3AED)
                                    )
                                    if (urduTitle.isNotBlank()) {
                                        Text(urduTitle, style = applyLanguageTypography(MaterialTheme.typography.titleMedium, "ur"))
                                    }
                                    if (urduContent.isNotBlank()) {
                                        Text(urduContent, style = applyLanguageTypography(MaterialTheme.typography.bodyMedium, "ur"))
                                    }
                                }
                            }
                        }
                    }

                    if (isUrduTab) {
                        OutlinedTextField(
                            value = urduRejectionNote,
                            onValueChange = { urduRejectionNote = it },
                            label = { Text("Rejection Note (if rejecting)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isUrduTab) "Approve & Publish Urdu (اردو)" else "Approve & Publish ${motherLang.englishName}",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Switch(
                            checked = activeStatus == TranslationWorkflowStatus.APPROVED,
                            onCheckedChange = { checked ->
                                if (isUrduTab) {
                                    if (checked) {
                                        val check = EducationalTranslationEngine.validateTranslationOutput(
                                            "ur",
                                            listOf(urduTitle, urduSummary, urduContent).filter { it.isNotBlank() }.joinToString("\n"),
                                            listOf(article.title, article.summary, article.content).filter { it.isNotBlank() }.joinToString("\n")
                                        )
                                        if (urduTitle.isBlank() || urduContent.isBlank()) {
                                            urduStatus = TranslationWorkflowStatus.FAILED
                                            urduError = "Urdu title and body are required before approving."
                                            reviewError = urduError
                                        } else if (!check.isValid) {
                                            urduStatus = TranslationWorkflowStatus.FAILED
                                            urduError = check.errorMessage
                                            reviewError = check.errorMessage
                                        } else {
                                            urduStatus = TranslationWorkflowStatus.APPROVED
                                            urduError = ""
                                            urduRejectionNote = ""
                                            reviewError = null
                                        }
                                    } else {
                                        urduStatus = TranslationWorkflowStatus.PENDING
                                    }
                                } else {
                                    if (checked && (motherTitle.isBlank() || motherContent.isBlank())) {
                                        reviewError = "${motherLang.englishName} title and body are required."
                                    } else {
                                        motherStatus = if (checked) TranslationWorkflowStatus.APPROVED else TranslationWorkflowStatus.PENDING
                                        reviewError = null
                                    }
                                }
                            },
                            modifier = Modifier.testTag("admin_ca_approve_toggle")
                        )
                    }

                    if (reviewError != null) {
                        Text(reviewError!!, fontSize = 12.sp, color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                    }
                }

                Surface(color = Color(0xFFF8FAFC), border = BorderStroke(1.dp, Color(0xFFE2E8F0))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(0.9f)) { Text("Cancel") }
                        if (isUrduTab) {
                            OutlinedButton(
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                onClick = {
                                    urduStatus = TranslationWorkflowStatus.REJECTED
                                    urduError = ""
                                    if (urduRejectionNote.isBlank()) urduRejectionNote = "Needs Urdu correction"
                                    onSave(buildUpdatedArticle())
                                },
                                modifier = Modifier.weight(1f).testTag("admin_ca_reject_urdu_btn")
                            ) { Text("Reject Urdu") }
                        }
                        Button(
                            onClick = {
                                if (urduStatus == TranslationWorkflowStatus.APPROVED) {
                                    val check = EducationalTranslationEngine.validateTranslationOutput(
                                        "ur",
                                        "$urduTitle\n$urduContent",
                                        "${article.title}\n${article.content}"
                                    )
                                    if (!check.isValid) {
                                        urduStatus = TranslationWorkflowStatus.FAILED
                                        urduError = check.errorMessage
                                        reviewError = check.errorMessage
                                        return@Button
                                    }
                                }
                                onSave(buildUpdatedArticle())
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                            modifier = Modifier.weight(1.1f).testTag("admin_ca_save_translations_btn")
                        ) {
                            Text("Save & Sync", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
