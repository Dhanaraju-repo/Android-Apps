package com.example.model

/**
 * Represents a supported examination language with native script display label.
 */
data class SupportedLanguage(
    val code: String,
    val englishName: String,
    val nativeLabel: String,
    val scriptFamily: String
) {
    val isRtl: Boolean
        get() = code.trim().equals("ur", ignoreCase = true)
}

fun isRtlLanguage(code: String): Boolean = code.trim().equals("ur", ignoreCase = true)

enum class ExamType(val displayName: String) {
    CENTRAL("Central Government"),
    STATE("State Government")
}

/**
 * Configurable unified examination profile combining two languages
 * (Mother Language + English for State exams; Hindi + English for Central exams).
 * Managed dynamically from the Admin Panel — never hardcoded to fixed pairs.
 */
data class UnifiedExamConfig(
    val examId: String,
    val name: String,
    val shortName: String,
    val category: String,
    val examType: ExamType,
    val stateName: String = "",
    val supportedLanguages: List<String>, // Exactly 2 language codes, e.g. ["te", "en"] or ["hi", "en"]
    val defaultLanguage: String = "en",
    val accentColorHex: Long = 0xFF2563EB,
    val secondaryAccentHex: Long = 0xFF1D4ED8,
    val isPublished: Boolean = true,
    val isVisible: Boolean = true,
    val legacyAppIds: List<String> = emptyList(),
    val packageBase: String = "",
    val description: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Professionally reviewed, separately stored content for a single language
 * within a shared-identity multilingual MCQ.
 */
data class LocalizedQuestionContent(
    val question: String = "",
    val options: Map<String, String> = emptyMap(), // Keys: "A", "B", "C", "D"
    val explanation: String = "",
    val isVerified: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun missingFields(): List<String> {
        val missing = mutableListOf<String>()
        if (question.isBlank()) missing.add("Question text")
        listOf("A", "B", "C", "D").forEach { key ->
            if (options[key].isNullOrBlank()) missing.add("Option $key")
        }
        if (explanation.isBlank()) missing.add("Explanation")
        return missing
    }

    val isComplete: Boolean
        get() = missingFields().isEmpty()
}

data class LanguageCompletionStatus(
    val languageCode: String,
    val languageName: String,
    val nativeLabel: String,
    val isComplete: Boolean,
    val isVerified: Boolean,
    val missingFields: List<String> = emptyList()
) {
    val badgeText: String
        get() = when {
            !isComplete -> "$languageName: Missing"
            !isVerified -> "$languageName: Unverified"
            else -> "$languageName: Completed"
        }
}

data class MultilingualMcqValidationResult(
    val questionId: String,
    val examId: String,
    val languageStatuses: List<LanguageCompletionStatus>,
    val missingLanguages: List<String>,
    val unverifiedLanguages: List<String>,
    val duplicateOfQuestionId: String? = null,
    val isPublishable: Boolean,
    val issues: List<String> = emptyList()
)

/**
 * Localized title and body text for exam notifications.
 */
data class LocalizedNotificationContent(
    val title: String = "",
    val message: String = "",
    val actionText: String? = null
)

enum class ExamNotificationType(
    val key: String,
    val displayName: String,
    val defaultIconName: String,
    val accentHex: Long
) {
    NEW_RECRUITMENT("NEW_RECRUITMENT", "New Recruitment", "siren", 0xFFDC2626),
    REGISTRATION_STARTED("REGISTRATION_STARTED", "Registration Started", "star", 0xFF2563EB),
    LAST_DATE_APPROACHING("LAST_DATE_APPROACHING", "Last Date Approaching", "alert", 0xFFD97706),
    HALL_TICKET_RELEASED("HALL_TICKET_RELEASED", "Hall Ticket Released", "bell", 0xFF7C3AED),
    EXAM_DATE_ANNOUNCED("EXAM_DATE_ANNOUNCED", "Exam Date Announced", "bell", 0xFF0284C7),
    ANSWER_KEY_RELEASED("ANSWER_KEY_RELEASED", "Answer Key Released", "flask", 0xFF059669),
    RESULTS_PUBLISHED("RESULTS_PUBLISHED", "Results Published", "trophy", 0xFF16A34A),
    NEW_MCQ_SETS("NEW_MCQ_SETS", "New MCQ Sets Available", "newspaper", 0xFF0D9488)
}

/**
 * Legacy medium-split app entry parsed from apps_config.json or runtime catalog.
 */
data class MigrationLegacyAppRecord(
    val id: String,
    val name: String,
    val medium: String,
    val languageCode: String,
    val packageName: String
)

/**
 * A safely paired consolidation group derived from verified canonical base ID & package prefix.
 */
data class MigrationExamGroup(
    val unifiedExamId: String,
    val unifiedDisplayName: String,
    val examType: ExamType,
    val stateOrCategory: String,
    val packageBase: String,
    val supportedLanguages: List<String>,
    val legacyRecords: List<MigrationLegacyAppRecord>,
    val confidenceNote: String,
    val isSafeToMerge: Boolean
)

data class MigrationAuditEntry(
    val unifiedExamId: String,
    val unifiedExamName: String,
    val sourceLegacyAppIds: List<String>,
    val mergedLanguages: List<String>,
    val mergedQuestionCount: Int,
    val preservedDistinctQuestionCount: Int,
    val duplicateQuestionCount: Int,
    val status: String, // "MERGED", "SKIPPED_AMBIGUOUS", "SINGLE_LANGUAGE_PRESERVED"
    val notes: String
)

data class MigrationAuditReport(
    val reportId: String,
    val backupId: String,
    val executedAt: Long,
    val totalLegacyAppsScanned: Int,
    val totalUnifiedExamsGenerated: Int,
    val totalPairsConsolidated: Int,
    val totalSkippedAmbiguous: Int,
    val totalQuestionsMerged: Int,
    val totalDuplicatesFlagged: Int,
    val legacyRecordsDeleted: Int = 0, // Always 0: non-destructive policy
    val entries: List<MigrationAuditEntry> = emptyList()
)

data class MigrationBackupSnapshot(
    val backupId: String,
    val createdAt: Long,
    val label: String,
    val previousUnifiedExamsJson: String,
    val previousQuestionsJson: String,
    val examCount: Int,
    val questionCount: Int
)

/**
 * Result of resolving an MCQ in a requested language without machine translation.
 */
data class ResolvedLocalizedMcq(
    val questionId: String,
    val requestedLanguageCode: String,
    val resolvedLanguageCode: String,
    val questionText: String,
    val options: Map<String, String>,
    val explanation: String?,
    val isExactLanguageMatch: Boolean,
    val isVerified: Boolean,
    val isPendingAdminVerification: Boolean = false
)

data class TranslationVerificationSummary(
    val totalCount: Int,
    val verifiedCount: Int,
    val pendingVerificationCount: Int,
    val targetLanguageCode: String,
    val targetLanguageName: String
)

/**
 * Standardized catalog of supported Indian and English examination languages.
 */
object SupportedLanguageCatalog {
    val allLanguages: List<SupportedLanguage> = listOf(
        SupportedLanguage("en", "English", "English", "Latin"),
        SupportedLanguage("hi", "Hindi", "हिंदी", "Devanagari"),
        SupportedLanguage("te", "Telugu", "తెలుగు", "Telugu"),
        SupportedLanguage("ta", "Tamil", "தமிழ்", "Tamil"),
        SupportedLanguage("kn", "Kannada", "ಕನ್ನಡ", "Kannada"),
        SupportedLanguage("ml", "Malayalam", "മലയാളം", "Malayalam"),
        SupportedLanguage("mr", "Marathi", "मराठी", "Devanagari"),
        SupportedLanguage("bn", "Bengali", "বাংলা", "Bengali"),
        SupportedLanguage("or", "Odia", "ଓଡ଼ିଆ", "Odia"),
        SupportedLanguage("gu", "Gujarati", "ગુજરાતી", "Gujarati"),
        SupportedLanguage("as", "Assamese", "অসমীয়া", "Assamese"),
        SupportedLanguage("pa", "Punjabi", "ਪੰਜਾਬੀ", "Gurmukhi"),
        SupportedLanguage("ur", "Urdu", "اردو", "Arabic")
    )

    private val byCode = allLanguages.associateBy { it.code.lowercase() }

    fun findByCode(code: String): SupportedLanguage {
        val normalized = code.trim().lowercase()
        return byCode[normalized] ?: SupportedLanguage(
            code = normalized.ifBlank { "en" },
            englishName = normalized.uppercase().ifBlank { "English" },
            nativeLabel = normalized.uppercase().ifBlank { "English" },
            scriptFamily = "Default"
        )
    }

    fun isKnownCode(code: String): Boolean = byCode.containsKey(code.trim().lowercase())
}
