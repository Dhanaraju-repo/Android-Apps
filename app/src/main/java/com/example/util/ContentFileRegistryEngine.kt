package com.example.util

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import com.example.data.SampleData
import com.example.model.ContentFileRecord
import com.example.model.CurrentAffair
import com.example.model.FileHierarchyCategory
import com.example.model.FileTranslationStats
import com.example.model.ManagedContentAssetType
import com.example.model.PdfDocumentModel
import com.example.model.Question
import com.example.model.SupportedLanguageCatalog
import com.example.model.SynchronizedDeletionPlan
import com.example.model.SynchronizedDeletionResult
import com.example.model.TranslatedDerivativeRecord
import com.example.model.TranslationWorkflowStatus
import com.example.model.WebUrlContentModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Centralized Category-Wise Content & Translation File Registry and Synchronized Deletion Engine.
 *
 * - Automatically groups all JSON MCQ packages, PDFs, Syllabus URLs, Current Affairs articles, and
 *   CA Web URLs into the canonical hierarchy:
 *     - Exam App / Subject / Unit / Topic
 *     - Exam App / Current Affairs / Year / Month
 * - Computes strictly deduplicated ONCE-PER-FILE translation statistics.
 * - Executes surgical synchronized deletion of an original file/URL + only its directly linked
 *   translations, cached segments, and batch MCQs while leaving all unrelated content intact.
 */
object ContentFileRegistryEngine {

    private const val TOMBSTONE_PREFS = "content_file_tombstones_v1"
    private const val KEY_TOMBSTONE_IDS = "tombstoned_resource_ids"

    val registryRevision = mutableIntStateOf(0)
    private val memoryTombstones = mutableStateListOf<String>()

    fun clearTombstonesForTesting(context: Context? = null) {
        memoryTombstones.clear()
        context?.getSharedPreferences(TOMBSTONE_PREFS, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
        registryRevision.intValue += 1
    }

    fun isTombstoned(resourceId: String?, context: Context? = null): Boolean {
        val clean = resourceId?.trim().orEmpty()
        if (clean.isBlank()) return false
        if (clean in memoryTombstones) return true
        val persisted = context?.getSharedPreferences(TOMBSTONE_PREFS, Context.MODE_PRIVATE)
            ?.getStringSet(KEY_TOMBSTONE_IDS, emptySet())
            .orEmpty()
        return clean in persisted
    }

    private fun addTombstones(ids: Collection<String>, context: Context?) {
        val cleanIds = ids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return
        cleanIds.forEach { id ->
            if (id !in memoryTombstones) memoryTombstones.add(id)
        }
        val prefs = context?.getSharedPreferences(TOMBSTONE_PREFS, Context.MODE_PRIVATE) ?: return
        val existing = prefs.getStringSet(KEY_TOMBSTONE_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        existing.addAll(cleanIds)
        prefs.edit().putStringSet(KEY_TOMBSTONE_IDS, existing).apply()
    }

    /**
     * Builds the deduplicated category-wise file inventory across the requested [appIdFilter]
     * (`"ALL"` or empty includes all apps cleanly grouped under their own Exam App folder).
     */
    fun buildCategoryFileIndex(appIdFilter: String = "ALL"): List<ContentFileRecord> {
        val normFilter = appIdFilter.trim().let {
            if (it.isBlank() || it.equals("ALL", ignoreCase = true)) "ALL"
            else TenantAuthManager.normalizeInternalAppId(it)
        }
        val appsById = SampleData.appsListState.associateBy {
            TenantAuthManager.normalizeInternalAppId(it.id).ifBlank { it.id }
        }
        val subjectsList = SampleData.subjectsState.toList()
        val subjectLookup = subjectsList.associateBy { it.id }
        val unitLookup = mutableMapOf<String, String>()
        val topicLookup = mutableMapOf<String, String>()
        subjectsList.forEach { subj ->
            subj.units.forEach { unit ->
                unitLookup[unit.id] = unit.name
                unit.topics.forEach { topic ->
                    topicLookup[topic.id] = topic.name
                }
            }
        }

        val recordsById = LinkedHashMap<String, ContentFileRecord>()

        // 1. JSON / MCQ Batches grouped strictly by unique source package/batch & destination
        val activeQuestions = SampleData.questionsState.toList()
            .filter { q ->
                q.id.isNotBlank() &&
                    !isTombstoned(q.id) &&
                    !isTombstoned(q.importBatchId) &&
                    matchesAppFilter(q.appId, normFilter)
            }

        val jsonGroups = activeQuestions.groupBy { q ->
            val appNorm = TenantAuthManager.normalizeInternalAppId(q.appId).ifBlank { q.appId }
            val batchOrFileKey = q.importBatchId?.takeIf { it.isNotBlank() }
                ?: q.source?.takeIf { it.isNotBlank() }
                ?: "scope_${q.subjectId}_${q.unitId}_${q.topicId}"
            "$appNorm|$batchOrFileKey|${q.subjectId}|${q.unitId}|${q.topicId}"
        }

        jsonGroups.forEach { (groupKey, rawQuestions) ->
            val uniqueQuestions = rawQuestions.distinctBy { it.id }
            val first = uniqueQuestions.firstOrNull() ?: return@forEach
            val normApp = TenantAuthManager.normalizeInternalAppId(first.appId).ifBlank { first.appId }
            val secondaryCode = LanguagePolicyEngine.resolveSecondaryLanguageCode(normApp)
            val secondaryLang = SupportedLanguageCatalog.findByCode(secondaryCode)

            val fileId = buildDeterministicJsonFileId(normApp, groupKey)
            if (isTombstoned(fileId)) return@forEach

            var translatedCount = 0
            var failedCount = 0
            var rejectedCount = 0
            var pendingCount = 0
            var approvedMcqsCount = 0

            uniqueQuestions.forEach { q ->
                val secContent = q.languages[secondaryCode]
                val status = secContent?.resolvedStatus()
                val hasContent = secContent != null &&
                    secContent.question.isNotBlank() &&
                    secContent.options.values.any { it.isNotBlank() }

                when (status) {
                    TranslationWorkflowStatus.APPROVED -> {
                        approvedMcqsCount++
                        translatedCount++
                    }
                    TranslationWorkflowStatus.FAILED -> failedCount++
                    TranslationWorkflowStatus.REJECTED -> rejectedCount++
                    TranslationWorkflowStatus.PENDING, null -> {
                        if (hasContent) {
                            translatedCount++
                            pendingCount++
                        } else {
                            pendingCount++
                        }
                    }
                }
            }

            val subjName = subjectLookup[first.subjectId]?.name ?: first.subjectId
            val unitName = unitLookup[first.unitId].orEmpty()
            val topicName = topicLookup[first.topicId].orEmpty()
            val appName = appsById[normApp]?.name ?: normApp.uppercase(Locale.US)
            val displayFileName = first.source?.takeIf { it.isNotBlank() }
                ?: "${topicName.ifBlank { unitName.ifBlank { subjName } }.replace(" ", "_")}_mcqs.json"

            val derivativeStatus = when {
                approvedMcqsCount == uniqueQuestions.size && uniqueQuestions.isNotEmpty() -> "APPROVED"
                failedCount > 0 && translatedCount == 0 -> "FAILED"
                rejectedCount > 0 && approvedMcqsCount == 0 -> "REJECTED"
                translatedCount > 0 -> "PENDING"
                else -> "PENDING"
            }

            val derivative = TranslatedDerivativeRecord(
                translatedFileId = "${fileId}_$secondaryCode",
                parentOriginalFileId = fileId,
                languageCode = secondaryCode,
                languageLabel = secondaryLang.englishName,
                status = derivativeStatus,
                totalUnits = uniqueQuestions.size,
                translatedUnits = translatedCount,
                approvedUnits = approvedMcqsCount,
                failedUnits = failedCount,
                rejectedUnits = rejectedCount,
                pendingUnits = pendingCount,
                storageRefOrCacheKey = first.importBatchId.orEmpty()
            )

            recordsById[fileId] = ContentFileRecord(
                fileId = fileId,
                assetType = ManagedContentAssetType.JSON_PACKAGE,
                category = FileHierarchyCategory(
                    isCurrentAffairs = false,
                    appId = normApp,
                    appName = appName,
                    subjectId = first.subjectId,
                    subjectName = subjName,
                    unitId = first.unitId,
                    unitName = unitName,
                    topicId = first.topicId,
                    topicName = topicName
                ),
                title = displayFileName,
                fileName = displayFileName,
                importBatchId = first.importBatchId.orEmpty(),
                linkedQuestionIds = uniqueQuestions.map { it.id },
                targetSecondaryLanguageCode = secondaryCode,
                targetSecondaryLanguageLabel = secondaryLang.englishName,
                translatedDerivatives = listOf(derivative),
                stats = FileTranslationStats(
                    successfullyTranslated = translatedCount,
                    failed = failedCount,
                    rejected = rejectedCount,
                    pending = pendingCount,
                    approvedMcqs = approvedMcqsCount,
                    totalItems = uniqueQuestions.size
                ),
                publicationStatus = if (uniqueQuestions.any { it.isActive }) "PUBLISHED" else "DRAFT",
                updatedAt = uniqueQuestions.maxOfOrNull { it.updatedAt } ?: System.currentTimeMillis()
            )
        }

        // 2. Syllabus PDFs
        SampleData.pdfDocumentsState.toList()
            .filter { pdf ->
                pdf.id.isNotBlank() &&
                    !isTombstoned(pdf.id) &&
                    matchesAppFilter(pdf.appId, normFilter)
            }
            .distinctBy { it.id }
            .forEach { pdf ->
                val normApp = TenantAuthManager.normalizeInternalAppId(pdf.appId).ifBlank { pdf.appId }
                val fileId = "file_pdf_${pdf.id}"
                if (isTombstoned(fileId)) return@forEach
                val secondaryCode = LanguagePolicyEngine.resolveSecondaryLanguageCode(normApp)
                val secondaryLang = SupportedLanguageCatalog.findByCode(secondaryCode)
                recordsById[fileId] = ContentFileRecord(
                    fileId = fileId,
                    assetType = ManagedContentAssetType.PDF_DOCUMENT,
                    category = FileHierarchyCategory(
                        isCurrentAffairs = false,
                        appId = normApp,
                        appName = appsById[normApp]?.name ?: normApp.uppercase(Locale.US),
                        subjectId = pdf.subjectId,
                        subjectName = subjectLookup[pdf.subjectId]?.name ?: pdf.subjectId,
                        unitId = pdf.unitId,
                        unitName = unitLookup[pdf.unitId].orEmpty(),
                        topicId = pdf.topicId,
                        topicName = topicLookup[pdf.topicId].orEmpty()
                    ),
                    title = pdf.title.ifBlank { pdf.fileName },
                    fileName = pdf.fileName.ifBlank { pdf.title },
                    sourceUrl = pdf.pdfUrl,
                    storagePath = pdf.storagePath,
                    sizeBytes = pdf.fileSizeBytes,
                    linkedPdfId = pdf.id,
                    targetSecondaryLanguageCode = secondaryCode,
                    targetSecondaryLanguageLabel = secondaryLang.englishName,
                    stats = FileTranslationStats(totalItems = 1),
                    publicationStatus = if (pdf.isPublished) "PUBLISHED" else "DRAFT",
                    updatedAt = pdf.updatedAt
                )
            }

        // 3. Syllabus Website URLs
        SampleData.webUrlContentsState.toList()
            .filter { urlDoc ->
                urlDoc.id.isNotBlank() &&
                    !isTombstoned(urlDoc.id) &&
                    matchesAppFilter(urlDoc.appId, normFilter)
            }
            .distinctBy { it.id }
            .forEach { urlDoc ->
                val normApp = TenantAuthManager.normalizeInternalAppId(urlDoc.appId).ifBlank { urlDoc.appId }
                val fileId = "file_url_${urlDoc.id}"
                if (isTombstoned(fileId)) return@forEach
                val secondaryCode = LanguagePolicyEngine.resolveSecondaryLanguageCode(normApp)
                val secondaryLang = SupportedLanguageCatalog.findByCode(secondaryCode)
                val (stats, derivative) = computeUrlTranslationStats(
                    parentFileId = fileId,
                    urlDoc = urlDoc,
                    secondaryCode = secondaryCode,
                    secondaryLabel = secondaryLang.englishName
                )
                recordsById[fileId] = ContentFileRecord(
                    fileId = fileId,
                    assetType = ManagedContentAssetType.SYLLABUS_URL,
                    category = FileHierarchyCategory(
                        isCurrentAffairs = false,
                        appId = normApp,
                        appName = appsById[normApp]?.name ?: normApp.uppercase(Locale.US),
                        subjectId = urlDoc.subjectId,
                        subjectName = subjectLookup[urlDoc.subjectId]?.name ?: urlDoc.subjectId,
                        unitId = urlDoc.unitId,
                        unitName = unitLookup[urlDoc.unitId].orEmpty(),
                        topicId = urlDoc.topicId,
                        topicName = topicLookup[urlDoc.topicId].orEmpty()
                    ),
                    title = urlDoc.title.ifBlank { urlDoc.sourceHost },
                    fileName = urlDoc.normalizedUrl.ifBlank { urlDoc.url },
                    sourceUrl = urlDoc.normalizedUrl.ifBlank { urlDoc.url },
                    contentHash = urlDoc.sourceContentHash,
                    linkedUrlId = urlDoc.id,
                    targetSecondaryLanguageCode = secondaryCode,
                    targetSecondaryLanguageLabel = secondaryLang.englishName,
                    translatedDerivatives = listOf(derivative),
                    stats = stats,
                    publicationStatus = if (urlDoc.isPublished) "PUBLISHED" else "DRAFT",
                    updatedAt = urlDoc.updatedAt
                )
            }

        // 4. Current Affairs Articles & External Links (Year -> Month)
        SampleData.currentAffairsState.toList()
            .filter { ca ->
                ca.id.isNotBlank() &&
                    !isTombstoned(ca.id) &&
                    matchesAppFilter(ca.appId, normFilter)
            }
            .distinctBy { ca -> ca.id }
            .forEach { ca ->
                val rawApp = ca.appId.ifBlank { "ALL" }
                val normApp = if (rawApp.equals("ALL", ignoreCase = true)) "ALL" else TenantAuthManager.normalizeInternalAppId(rawApp)
                val fileId = "file_ca_${ca.id}"
                if (isTombstoned(fileId)) return@forEach
                val secondaryCode = if (normApp == "ALL") "hi" else LanguagePolicyEngine.resolveSecondaryLanguageCode(normApp)
                val secondaryLang = SupportedLanguageCatalog.findByCode(secondaryCode)
                val (stats, derivative) = computeCurrentAffairStats(
                    parentFileId = fileId,
                    article = ca,
                    secondaryCode = secondaryCode,
                    secondaryLabel = secondaryLang.englishName
                )
                val resolvedUrl = ca.externalUrl.ifBlank { ca.sourceUrl.orEmpty() }
                recordsById[fileId] = ContentFileRecord(
                    fileId = fileId,
                    assetType = ManagedContentAssetType.CA_ARTICLE,
                    category = FileHierarchyCategory(
                        isCurrentAffairs = true,
                        appId = normApp,
                        appName = if (normApp == "ALL") "All Exam Apps" else (appsById[normApp]?.name ?: normApp.uppercase(Locale.US)),
                        caYear = ca.year.ifBlank { extractYearFallback(ca.publishedDate) },
                        caMonth = ca.month.ifBlank { extractMonthFallback(ca.publishedDate) }
                    ),
                    title = ca.title,
                    fileName = if (resolvedUrl.isNotBlank()) resolvedUrl else "${ca.title.take(40)}.json",
                    sourceUrl = resolvedUrl,
                    contentHash = (ca.sourceContentHash as String?).orEmpty(),
                    linkedArticleId = ca.id,
                    targetSecondaryLanguageCode = secondaryCode,
                    targetSecondaryLanguageLabel = secondaryLang.englishName,
                    translatedDerivatives = listOf(derivative),
                    stats = stats,
                    publicationStatus = ca.status.ifBlank { "PUBLISHED" },
                    updatedAt = ca.updatedAt
                )
            }

        // 5. Universal Current Affairs Website URLs
        UniversalCurrentAffairsManager.currentAffairsWebUrlsState.toList()
            .filter { urlDoc ->
                urlDoc.id.isNotBlank() &&
                    !isTombstoned(urlDoc.id) &&
                    matchesAppFilter(urlDoc.appId, normFilter)
            }
            .distinctBy { it.id }
            .forEach { urlDoc ->
                val rawApp = urlDoc.appId.ifBlank { "ALL" }
                val normApp = if (rawApp.equals("ALL", ignoreCase = true)) "ALL" else TenantAuthManager.normalizeInternalAppId(rawApp)
                val fileId = "file_ca_url_${urlDoc.id}"
                if (isTombstoned(fileId)) return@forEach
                val secondaryCode = if (normApp == "ALL") "hi" else LanguagePolicyEngine.resolveSecondaryLanguageCode(normApp)
                val secondaryLang = SupportedLanguageCatalog.findByCode(secondaryCode)
                val (stats, derivative) = computeUrlTranslationStats(
                    parentFileId = fileId,
                    urlDoc = urlDoc,
                    secondaryCode = secondaryCode,
                    secondaryLabel = secondaryLang.englishName
                )
                val year = extractYearFromEpoch(urlDoc.uploadedAt)
                val month = extractMonthFromEpoch(urlDoc.uploadedAt)
                recordsById[fileId] = ContentFileRecord(
                    fileId = fileId,
                    assetType = ManagedContentAssetType.CA_EXTERNAL_URL,
                    category = FileHierarchyCategory(
                        isCurrentAffairs = true,
                        appId = normApp,
                        appName = if (normApp == "ALL") "All Exam Apps" else (appsById[normApp]?.name ?: normApp.uppercase(Locale.US)),
                        caYear = year,
                        caMonth = month
                    ),
                    title = urlDoc.title.ifBlank { urlDoc.sourceHost },
                    fileName = urlDoc.normalizedUrl.ifBlank { urlDoc.url },
                    sourceUrl = urlDoc.normalizedUrl.ifBlank { urlDoc.url },
                    contentHash = urlDoc.sourceContentHash,
                    linkedUrlId = urlDoc.id,
                    targetSecondaryLanguageCode = secondaryCode,
                    targetSecondaryLanguageLabel = secondaryLang.englishName,
                    translatedDerivatives = listOf(derivative),
                    stats = stats,
                    publicationStatus = if (urlDoc.isPublished) "PUBLISHED" else "DRAFT",
                    updatedAt = urlDoc.updatedAt
                )
            }

        return recordsById.values.sortedWith(
            compareBy<ContentFileRecord> { it.category.folderPath.lowercase(Locale.US) }
                .thenByDescending { it.updatedAt }
        )
    }

    /**
     * Strictly aggregates translation statistics ONCE PER FILE across unique file IDs.
     */
    fun computeDeduplicatedAggregateStats(records: List<ContentFileRecord>): FileTranslationStats {
        val unique = records.distinctBy { it.fileId }
        return FileTranslationStats(
            successfullyTranslated = unique.sumOf { it.stats.successfullyTranslated },
            failed = unique.sumOf { it.stats.failed },
            rejected = unique.sumOf { it.stats.rejected },
            pending = unique.sumOf { it.stats.pending },
            approvedMcqs = unique.sumOf { it.stats.approvedMcqs },
            totalItems = unique.sumOf { it.stats.totalItems }
        )
    }

    fun buildDeletionPlan(record: ContentFileRecord): SynchronizedDeletionPlan {
        val otherAppsCount = SampleData.appsListState.count {
            !TenantAuthManager.normalizeInternalAppId(it.id)
                .equals(TenantAuthManager.normalizeInternalAppId(record.category.appId), ignoreCase = true)
        }
        val translationIds = record.translatedDerivatives.map { it.translatedFileId }
        val cacheKeys = buildList {
            if (record.sourceUrl.isNotBlank()) add(record.sourceUrl)
            if (record.contentHash.isNotBlank()) add("hash:${record.contentHash}")
        }
        val storagePaths = listOfNotNull(record.storagePath.takeIf { it.isNotBlank() })
        val summary = buildString {
            append("Deletes '${record.title}' (${record.assetType.label})")
            if (translationIds.isNotEmpty()) {
                append(", ${translationIds.size} linked translation record(s)")
            }
            if (record.linkedQuestionIds.isNotEmpty()) {
                append(", ${record.linkedQuestionIds.size} linked MCQ(s) from this batch only")
            }
            if (cacheKeys.isNotEmpty()) {
                append(", and cached URL translation segments")
            }
            append(". Other files, unrelated MCQs, and $otherAppsCount exam app(s) stay untouched.")
        }
        return SynchronizedDeletionPlan(
            targetFile = record,
            associatedTranslatedFileIds = translationIds,
            associatedQuestionIds = record.linkedQuestionIds,
            cacheKeysToClear = cacheKeys,
            storagePathsToRemove = storagePaths,
            preservedAppsCount = otherAppsCount,
            summary = summary
        )
    }

    suspend fun performSynchronizedDelete(
        context: Context?,
        record: ContentFileRecord,
        syncToCloud: Boolean = true
    ): SynchronizedDeletionResult {
        val tombstones = buildList {
            add(record.fileId)
            if (record.linkedPdfId.isNotBlank()) add(record.linkedPdfId)
            if (record.linkedUrlId.isNotBlank()) add(record.linkedUrlId)
            if (record.linkedArticleId.isNotBlank()) add(record.linkedArticleId)
            if (record.importBatchId.isNotBlank()) add(record.importBatchId)
            addAll(record.linkedQuestionIds)
            record.translatedDerivatives.forEach { add(it.translatedFileId) }
        }
        addTombstones(tombstones, context)

        var removedQuestions = 0
        var clearedCacheEntries = 0
        var cloudOk = true

        if (record.sourceUrl.isNotBlank() || record.contentHash.isNotBlank()) {
            clearedCacheEntries += UrlArticleContentEngine.clearCachedArticleAndTranslations(
                context = context,
                rawUrl = record.sourceUrl,
                contentHash = record.contentHash
            )
        }

        when (record.assetType) {
            ManagedContentAssetType.SYLLABUS_URL -> {
                val urlId = record.linkedUrlId.ifBlank { record.fileId.removePrefix("file_url_") }
                SampleData.deleteWebUrlContent(urlId)
            }
            ManagedContentAssetType.CA_EXTERNAL_URL -> {
                val urlId = record.linkedUrlId.ifBlank { record.fileId.removePrefix("file_ca_url_") }
                UniversalCurrentAffairsManager.removeCurrentAffairsWebsiteUrl(urlId, context)
            }
            ManagedContentAssetType.CA_ARTICLE -> {
                val artId = record.linkedArticleId.ifBlank { record.fileId.removePrefix("file_ca_") }
                if (syncToCloud) {
                    val res = runCatching {
                        withContext(Dispatchers.IO) {
                            FirebaseSyncManager.deleteCurrentAffairsArticleFromFirestoreAndAwait(
                                id = artId,
                                appId = record.category.appId
                            )
                        }
                    }.getOrElse { Result.failure(it) }
                    cloudOk = res.isSuccess
                }
                SampleData.deleteCurrentAffairLocalOnly(artId)
            }
            ManagedContentAssetType.PDF_DOCUMENT -> {
                val pdfId = record.linkedPdfId.ifBlank { record.fileId.removePrefix("file_pdf_") }
                SampleData.deletePdfDocument(pdfId)
            }
            ManagedContentAssetType.CA_PDF_DOCUMENT -> {
                val pdfId = record.linkedPdfId.ifBlank { record.fileId.removePrefix("file_ca_pdf_") }
                UniversalCurrentAffairsManager.removeCurrentAffairsPdfDocument(pdfId)
            }
            ManagedContentAssetType.JSON_PACKAGE -> {
                val targetApp = record.category.appId
                record.linkedQuestionIds.distinct().forEach { qId ->
                    SampleData.deleteQuestion(qId, targetApp)
                    removedQuestions++
                }
            }
        }

        if (record.category.appId.isNotBlank() && !record.category.appId.equals("ALL", ignoreCase = true)) {
            runCatching { SampleData.syncCategoryCountsForApp(record.category.appId) }
        }
        registryRevision.intValue += 1

        val removedTranslations = record.translatedDerivatives.size
        return SynchronizedDeletionResult(
            deletedFileId = record.fileId,
            removedTranslationCount = removedTranslations,
            removedQuestionCount = removedQuestions,
            clearedCacheEntries = clearedCacheEntries,
            syncToCloudSucceeded = cloudOk,
            summaryMessage = "Synchronized deletion completed for '${record.title}': removed $removedTranslations translation link(s), $removedQuestions batch MCQ(s), and $clearedCacheEntries cached segment(s)."
        )
    }

    fun updateFileMetadata(
        context: Context?,
        record: ContentFileRecord,
        updatedTitle: String,
        isPublished: Boolean
    ): Boolean {
        val cleanTitle = updatedTitle.trim()
        if (cleanTitle.isBlank()) return false
        when (record.assetType) {
            ManagedContentAssetType.SYLLABUS_URL -> {
                val urlDoc = SampleData.webUrlContentsState.find { it.id == record.linkedUrlId } ?: return false
                val updated = urlDoc.copy(
                    title = cleanTitle,
                    isPublished = isPublished,
                    publicationStatus = if (isPublished) "PUBLISHED" else "DRAFT",
                    updatedAt = System.currentTimeMillis()
                )
                SampleData.updateWebUrlContentInPlace(updated, syncToCloud = true)
            }
            ManagedContentAssetType.CA_EXTERNAL_URL -> {
                val urlDoc = UniversalCurrentAffairsManager.currentAffairsWebUrlsState.find { it.id == record.linkedUrlId }
                    ?: return false
                val updated = urlDoc.copy(
                    title = cleanTitle,
                    isPublished = isPublished,
                    publicationStatus = if (isPublished) "PUBLISHED" else "DRAFT",
                    updatedAt = System.currentTimeMillis()
                )
                UniversalCurrentAffairsManager.upsertCurrentAffairsWebsiteUrl(
                    context = context,
                    updated = updated,
                    syncToCloud = true
                )
            }
            ManagedContentAssetType.CA_ARTICLE -> {
                val ca = SampleData.currentAffairsState.find { it.id == record.linkedArticleId } ?: return false
                val updated = ca.copy(
                    title = cleanTitle,
                    status = if (isPublished) "PUBLISHED" else "DRAFT",
                    updatedAt = System.currentTimeMillis()
                )
                SampleData.upsertCurrentAffairLocalOnly(updated)
            }
            ManagedContentAssetType.PDF_DOCUMENT -> {
                val idx = SampleData.pdfDocumentsState.indexOfFirst { it.id == record.linkedPdfId }
                if (idx == -1) return false
                val current = SampleData.pdfDocumentsState[idx]
                SampleData.pdfDocumentsState[idx] = current.copy(
                    title = cleanTitle,
                    isPublished = isPublished,
                    publicationStatus = if (isPublished) "PUBLISHED" else "DRAFT",
                    updatedAt = System.currentTimeMillis()
                )
            }
            else -> return false
        }
        registryRevision.intValue += 1
        return true
    }

    private fun buildDeterministicJsonFileId(normAppId: String, groupKey: String): String {
        val slug = groupKey.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        return "file_json_${normAppId}_$slug"
    }

    private fun matchesAppFilter(itemAppId: String, normFilter: String): Boolean {
        if (normFilter == "ALL") return true
        val normItem = TenantAuthManager.normalizeInternalAppId(itemAppId).ifBlank { itemAppId }
        return normItem.equals("ALL", ignoreCase = true) || normItem.equals(normFilter, ignoreCase = true)
    }

    private fun computeUrlTranslationStats(
        parentFileId: String,
        urlDoc: WebUrlContentModel,
        secondaryCode: String,
        secondaryLabel: String
    ): Pair<FileTranslationStats, TranslatedDerivativeRecord> {
        val status = urlDoc.resolvedTranslationStatus(secondaryCode)
        val hasText = urlDoc.hasLocalizedText(secondaryCode)
        val approved = if (urlDoc.isTranslationApproved(secondaryCode)) 1 else 0
        val translated = if (hasText && status != TranslationWorkflowStatus.FAILED && status != TranslationWorkflowStatus.REJECTED) 1 else 0
        val failed = if (status == TranslationWorkflowStatus.FAILED) 1 else 0
        val rejected = if (status == TranslationWorkflowStatus.REJECTED) 1 else 0
        val pending = if (approved == 0 && failed == 0 && rejected == 0) 1 else 0

        val derivative = TranslatedDerivativeRecord(
            translatedFileId = "${parentFileId}_$secondaryCode",
            parentOriginalFileId = parentFileId,
            languageCode = secondaryCode,
            languageLabel = secondaryLabel,
            status = status.code,
            totalUnits = 1,
            translatedUnits = translated,
            approvedUnits = approved,
            failedUnits = failed,
            rejectedUnits = rejected,
            pendingUnits = pending,
            storageRefOrCacheKey = urlDoc.sourceContentHash.ifBlank { urlDoc.normalizedUrl }
        )
        return FileTranslationStats(
            successfullyTranslated = translated,
            failed = failed,
            rejected = rejected,
            pending = pending,
            approvedMcqs = 0,
            totalItems = 1
        ) to derivative
    }

    private fun computeCurrentAffairStats(
        parentFileId: String,
        article: CurrentAffair,
        secondaryCode: String,
        secondaryLabel: String
    ): Pair<FileTranslationStats, TranslatedDerivativeRecord> {
        val status = article.resolvedTranslationStatus(secondaryCode)
        val hasText = article.hasLocalizedText(secondaryCode)
        val approved = if (article.isTranslationApproved(secondaryCode)) 1 else 0
        val translated = if (hasText && status != TranslationWorkflowStatus.FAILED && status != TranslationWorkflowStatus.REJECTED) 1 else 0
        val failed = if (status == TranslationWorkflowStatus.FAILED) 1 else 0
        val rejected = if (status == TranslationWorkflowStatus.REJECTED) 1 else 0
        val pending = if (approved == 0 && failed == 0 && rejected == 0) 1 else 0

        val derivative = TranslatedDerivativeRecord(
            translatedFileId = "${parentFileId}_$secondaryCode",
            parentOriginalFileId = parentFileId,
            languageCode = secondaryCode,
            languageLabel = secondaryLabel,
            status = status.code,
            totalUnits = 1,
            translatedUnits = translated,
            approvedUnits = approved,
            failedUnits = failed,
            rejectedUnits = rejected,
            pendingUnits = pending,
            storageRefOrCacheKey = (article.sourceContentHash as String?).orEmpty()
        )
        return FileTranslationStats(
            successfullyTranslated = translated,
            failed = failed,
            rejected = rejected,
            pending = pending,
            approvedMcqs = 0,
            totalItems = 1
        ) to derivative
    }

    private fun extractYearFallback(date: String): String {
        val match = Regex("(20\\d{2})").find(date)?.groupValues?.getOrNull(1)
        return match ?: java.util.Calendar.getInstance().get(java.util.Calendar.YEAR).toString()
    }

    private fun extractMonthFallback(date: String): String {
        val monthNames = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
        )
        monthNames.firstOrNull { date.contains(it, ignoreCase = true) || date.contains(it.take(3), ignoreCase = true) }
            ?.let { return it }
        return monthNames[java.util.Calendar.getInstance().get(java.util.Calendar.MONTH)]
    }

    private fun extractYearFromEpoch(epochMs: Long): String {
        val cal = java.util.Calendar.getInstance().apply {
            if (epochMs > 0L) timeInMillis = epochMs
        }
        return cal.get(java.util.Calendar.YEAR).toString()
    }

    private fun extractMonthFromEpoch(epochMs: Long): String {
        val monthNames = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
        )
        val cal = java.util.Calendar.getInstance().apply {
            if (epochMs > 0L) timeInMillis = epochMs
        }
        return monthNames[cal.get(java.util.Calendar.MONTH).coerceIn(0, 11)]
    }
}
