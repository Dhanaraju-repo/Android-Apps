package com.example.model

enum class ManagedContentAssetType(
    val code: String,
    val label: String
) {
    JSON_PACKAGE("JSON_PACKAGE", "MCQ JSON"),
    PDF_DOCUMENT("PDF_DOCUMENT", "PDF"),
    SYLLABUS_URL("SYLLABUS_URL", "Syllabus URL"),
    CA_ARTICLE("CA_ARTICLE", "Current Affairs"),
    CA_EXTERNAL_URL("CA_EXTERNAL_URL", "CA URL"),
    CA_PDF_DOCUMENT("CA_PDF_DOCUMENT", "CA PDF")
}

data class FileHierarchyCategory(
    val isCurrentAffairs: Boolean = false,
    val appId: String = "",
    val appName: String = "",
    val subjectId: String = "",
    val subjectName: String = "",
    val unitId: String = "",
    val unitName: String = "",
    val topicId: String = "",
    val topicName: String = "",
    val caYear: String = "",
    val caMonth: String = ""
) {
    val folderPath: String
        get() = if (isCurrentAffairs) {
            listOf(
                appName.ifBlank { appId.ifBlank { "All Exam Apps" } },
                "Current Affairs",
                caYear.ifBlank { "General Year" },
                caMonth.ifBlank { "All Months" }
            ).filter { it.isNotBlank() }.joinToString(" / ")
        } else {
            listOfNotNull(
                appName.ifBlank { appId },
                subjectName.takeIf { it.isNotBlank() },
                unitName.takeIf { it.isNotBlank() },
                topicName.takeIf { it.isNotBlank() }
            ).filter { it.isNotBlank() }.joinToString(" / ")
        }
}

data class TranslatedDerivativeRecord(
    val translatedFileId: String,
    val parentOriginalFileId: String,
    val languageCode: String,
    val languageLabel: String,
    val status: String, // APPROVED, PENDING, FAILED, REJECTED
    val totalUnits: Int = 1,
    val translatedUnits: Int = 0,
    val approvedUnits: Int = 0,
    val failedUnits: Int = 0,
    val rejectedUnits: Int = 0,
    val pendingUnits: Int = 0,
    val storageRefOrCacheKey: String = ""
)

/**
 * Strictly deduplicated translation metrics computed ONCE per unique file ID.
 */
data class FileTranslationStats(
    val successfullyTranslated: Int = 0,
    val failed: Int = 0,
    val rejected: Int = 0,
    val pending: Int = 0,
    val approvedMcqs: Int = 0,
    val totalItems: Int = 0
)

data class ContentFileRecord(
    val fileId: String,
    val assetType: ManagedContentAssetType,
    val category: FileHierarchyCategory,
    val title: String,
    val fileName: String,
    val sourceUrl: String = "",
    val storagePath: String = "",
    val contentHash: String = "",
    val sizeBytes: Long = 0L,
    val importBatchId: String = "",
    val linkedQuestionIds: List<String> = emptyList(),
    val linkedPdfId: String = "",
    val linkedUrlId: String = "",
    val linkedArticleId: String = "",
    val targetSecondaryLanguageCode: String = "hi",
    val targetSecondaryLanguageLabel: String = "Hindi",
    val translatedDerivatives: List<TranslatedDerivativeRecord> = emptyList(),
    val stats: FileTranslationStats = FileTranslationStats(),
    val publicationStatus: String = "PUBLISHED",
    val updatedAt: Long = 0L
)

data class SynchronizedDeletionPlan(
    val targetFile: ContentFileRecord,
    val associatedTranslatedFileIds: List<String>,
    val associatedQuestionIds: List<String>,
    val cacheKeysToClear: List<String>,
    val storagePathsToRemove: List<String>,
    val preservedAppsCount: Int,
    val summary: String
)

data class SynchronizedDeletionResult(
    val deletedFileId: String,
    val removedTranslationCount: Int,
    val removedQuestionCount: Int,
    val clearedCacheEntries: Int,
    val syncToCloudSucceeded: Boolean,
    val summaryMessage: String
)
