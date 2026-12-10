package com.example.util

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.CatalogPersistenceStore
import com.example.data.SampleData
import com.example.db.AppDatabase
import com.example.db.toDomain
import com.example.db.toEntity
import com.example.repository.toDomainQuestion
import com.example.repository.toEntity
import com.example.model.CurrentAffair
import com.example.model.LocalizedQuestionContent
import com.example.model.Question
import com.example.model.TranslationVisibilityScope
import com.example.model.TranslationWorkflowStatus
import com.example.ui.screens.CurrentAffairsArticleDetailScreen
import com.example.ui.screens.ExternalArticleReaderScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UrduTranslationWorkflowE2ETest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = null
        MultilingualExamManager.replaceUnifiedExams(null, MultilingualExamManager.defaultUnifiedExams())
        MultilingualExamManager.setActiveExam(context, "APPSC_GROUP_2")
        MultilingualExamManager.setSelectedLanguage(context, "en", "APPSC_GROUP_2")
        MultilingualExamManager.resetVisibilityConfigForTesting(context)
        SampleData.currentActiveAppId.value = "APPSC_GROUP_2"
    }

    @After
    fun tearDown() {
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = null
        MultilingualExamManager.resetVisibilityConfigForTesting(context)
        SampleData.questionsState.removeAll { it.id.startsWith("E2E_UR_") }
        SampleData.currentAffairsState.removeAll { it.id.startsWith("e2e-ur-") }
    }

    @Test
    fun externalUrlAndLongFormattedArticleTranslateToNativeUrduWithoutTruncation() = runBlocking {
        // Deterministic translator producing authentic Urdu script with no English leakage
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = { segment, targetLang ->
            assertEquals("ur", targetLang)
            Result.success(
                when {
                    segment.contains("RBI Monetary Policy", ignoreCase = true) ->
                        "ریزرو بینک آف انڈیا کی مانیٹری پالیسی کمیٹی کا فیصلہ"
                    segment.contains("summary", ignoreCase = true) ->
                        "مرکزی بینک نے افراط زر کو کنٹرول کرنے کے لیے پالیسی ریٹ برقرار رکھا۔"
                    segment.contains("Policy Overview", ignoreCase = true) ->
                        "پالیسی کا جائزہ"
                    segment.contains("Expert Note", ignoreCase = true) ->
                        "اقتصادی استحکام قومی ترقی کی بنیاد ہے۔"
                    segment.contains("Repo rate remains", ignoreCase = true) ->
                        "ریپو ریٹ بغیر تبدیلی کے برقرار ہے۔"
                    else ->
                        "یہ تفصیلی پیراگراف معاشی اشاریوں، افراط زر کے دباؤ، مالیاتی نظم و ضبط اور عوامی سرمایہ کاری کے اثرات کی واضح وضاحت پیش کرتا ہے۔"
                }
            )
        }

        val longEnglishBody = buildString {
            appendLine("## Policy Overview")
            appendLine("> Expert Note: Balanced inflation supports long-term growth.")
            appendLine("- Repo rate remains unchanged at six percent.")
            repeat(8) { idx ->
                appendLine(
                    "Paragraph ${idx + 1}: Monetary transmission across rural and urban banking channels requires steady liquidity monitoring, transparent fiscal coordination, and resilient credit growth across agriculture and manufacturing sectors."
                )
            }
        }

        val externalArticle = ExternalArticleUtils.buildExternalArticleRecord(
            id = "e2e-ur-ext-1",
            appId = "APPSC_GROUP_2",
            title = "RBI Monetary Policy Committee Update",
            externalUrl = "https://www.rbi.org.in/scripts/monetary-policy.aspx",
            sourceWebsiteName = "RBI",
            category = "Economy",
            language = "English",
            month = "December",
            year = "2026",
            publishedDate = "2026-12-08",
            status = "PUBLISHED",
            summary = "Executive summary of monetary decisions."
        )
        // Strict invariant: EXTERNAL articles keep empty body content
        assertEquals("", externalArticle.content)

        val extOutcome = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
            title = externalArticle.title,
            summary = externalArticle.summary,
            content = externalArticle.content,
            targetLanguageCode = "ur"
        )
        assertTrue("External article translation must succeed: ${extOutcome.errorMessage}", extOutcome.isSuccess)
        assertEquals(TranslationWorkflowStatus.PENDING, extOutcome.status)
        assertEquals("", extOutcome.content)
        assertTrue(extOutcome.title.contains("ریزرو بینک"))
        assertTrue(extOutcome.summary.contains("مرکزی بینک"))

        // Long internal article must preserve markdown headings, quotes, bullets, and all 8 paragraphs
        val longOutcome = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
            title = "RBI Monetary Policy Committee Update",
            summary = "Executive summary of fiscal strategy.",
            content = longEnglishBody,
            keyPoints = listOf("Repo rate remains unchanged."),
            targetLanguageCode = "ur"
        )
        assertTrue("Long article translation must succeed: ${longOutcome.errorMessage}", longOutcome.isSuccess)
        val lines = longOutcome.content.lines().filter { it.isNotBlank() }
        assertTrue("Markdown heading must be preserved", lines.any { it.startsWith("## ") && it.contains("پالیسی کا جائزہ") })
        assertTrue("Markdown quote must be preserved", lines.any { it.startsWith("> ") && it.contains("اقتصادی استحکام") })
        assertTrue("Markdown bullet must be preserved", lines.any { it.startsWith("- ") && it.contains("ریپو ریٹ") })
        assertTrue("All long paragraphs must be preserved without truncation", lines.size >= 11)
        assertTrue(EducationalTranslationEngine.validateTranslationOutput("ur", longOutcome.content, longEnglishBody).isValid)
    }

    @Test
    fun validationRejectsHindiRomanUrduEmptyUntranslatedAndTruncatedOutputs() = runBlocking {
        // Devanagari Hindi blocked for Urdu
        val hindiAttempt = EducationalTranslationEngine.validateTranslationOutput(
            targetLanguageCode = "ur",
            translatedText = "भारत की राजधानी नई दिल्ली है।",
            sourceText = "What is the capital of India?"
        )
        assertFalse(hindiAttempt.isValid)
        assertTrue(hindiAttempt.errorMessage.contains("Hindi", ignoreCase = true))

        // Roman Urdu blocked
        val romanAttempt = EducationalTranslationEngine.validateTranslationOutput(
            targetLanguageCode = "ur",
            translatedText = "Bharat ka darul hakumat New Delhi hai.",
            sourceText = "What is the capital of India?"
        )
        assertFalse(romanAttempt.isValid)

        // Blank blocked
        assertFalse(EducationalTranslationEngine.validateTranslationOutput("ur", "   ", "Hello").isValid)

        // Untranslated English blocked
        assertFalse(
            EducationalTranslationEngine.validateTranslationOutput(
                "ur",
                "Monetary policy focuses on price stability",
                "Monetary policy focuses on price stability"
            ).isValid
        )

        // Truncated long content blocked
        val longSource = "Indian federalism balances union authority with state autonomy across legislative, administrative, and financial domains under the Constitution."
        val shortTruncatedUrdu = "آئین"
        val truncatedAttempt = EducationalTranslationEngine.validateTranslationOutput(
            targetLanguageCode = "ur",
            translatedText = shortTruncatedUrdu,
            sourceText = longSource
        )
        assertFalse(truncatedAttempt.isValid)
        assertTrue(truncatedAttempt.errorMessage.contains("incomplete", ignoreCase = true) || truncatedAttempt.errorMessage.contains("short", ignoreCase = true))

        // Simulated network failure yields FAILED status + error reason, then retry succeeds
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = { _, _ ->
            Result.failure(RuntimeException("Simulated network timeout"))
        }
        val enOnly = LocalizedQuestionContent(
            question = "Explain the significance of the Green Revolution in Punjab.",
            options = mapOf(
                "A" to "Wheat yield increase",
                "B" to "Canal irrigation",
                "C" to "Fertilizer subsidy",
                "D" to "Grain procurement"
            ),
            explanation = "High-yielding varieties transformed food security across northern India.",
            isVerified = true
        )
        val failedContent = EducationalTranslationEngine.generateAutoTranslationCheckedAsync(enOnly, "ur")
        assertEquals(TranslationWorkflowStatus.FAILED.code, failedContent.translationStatus)
        assertFalse(failedContent.isVerified)
        assertTrue(failedContent.errorMessage.isNotBlank())

        // Retry with healthy translator
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = { src, _ ->
            Result.success(
                when {
                    src.contains("Green Revolution") -> "پنجاب میں سبز انقلاب کی اہمیت بیان کریں۔"
                    src.contains("Wheat") -> "گندم کی پیداوار میں اضافہ"
                    src.contains("Canal") -> "نہری آبپاشی"
                    src.contains("Fertilizer") -> "کھاد پر سبسڈی"
                    src.contains("Grain") -> "اناج کی خریداری"
                    else -> "زیادہ پیداوار دینے والی اقسام نے شمالی بھارت میں غذائی تحفظ کو مضبوط بنایا۔"
                }
            )
        }
        val retriedContent = EducationalTranslationEngine.generateAutoTranslationCheckedAsync(enOnly, "ur")
        assertEquals(TranslationWorkflowStatus.PENDING.code, retriedContent.translationStatus)
        assertEquals("", retriedContent.errorMessage)
        assertFalse(retriedContent.isVerified)
        assertTrue(retriedContent.question.contains("سبز انقلاب"))
    }

    @Test
    fun adminWorkflowSupportsRejectEditApproveBulkApproveAndBlocksInvalidApproval() {
        val validDraftQ = Question(
            id = "E2E_UR_Q1",
            appId = "APPSC_GROUP_2",
            subjectId = "POLITY",
            questionText = "What is the capital of India?",
            options = mapOf("A" to "New Delhi", "B" to "Mumbai", "C" to "Chennai", "D" to "Kolkata"),
            correctOption = "A",
            explanation = "New Delhi is the capital of India.",
            isVerified = true,
            languages = mapOf(
                "en" to LocalizedQuestionContent(
                    question = "What is the capital of India?",
                    options = mapOf("A" to "New Delhi", "B" to "Mumbai", "C" to "Chennai", "D" to "Kolkata"),
                    explanation = "New Delhi is the capital of India.",
                    isVerified = true,
                    translationStatus = TranslationWorkflowStatus.APPROVED.code
                ),
                "ur" to LocalizedQuestionContent(
                    question = "بھارت کا دارالحکومت کیا ہے؟",
                    options = mapOf("A" to "نئی دہلی", "B" to "ممبئی", "C" to "چنئی", "D" to "کولکتہ"),
                    explanation = "نئی دہلی بھارت کا دارالحکومت ہے۔",
                    isVerified = false,
                    translationStatus = TranslationWorkflowStatus.PENDING.code
                )
            )
        )
        val hindiCorruptedQ = Question(
            id = "E2E_UR_Q2_BAD",
            appId = "APPSC_GROUP_2",
            subjectId = "POLITY",
            questionText = "Who is the President of India?",
            options = mapOf("A" to "Head of State", "B" to "Speaker", "C" to "Governor", "D" to "Chief Justice"),
            correctOption = "A",
            explanation = "President is the Head of State.",
            isVerified = true,
            languages = mapOf(
                "en" to LocalizedQuestionContent(
                    question = "Who is the President of India?",
                    options = mapOf("A" to "Head of State", "B" to "Speaker", "C" to "Governor", "D" to "Chief Justice"),
                    explanation = "President is the Head of State.",
                    isVerified = true,
                    translationStatus = TranslationWorkflowStatus.APPROVED.code
                ),
                "ur" to LocalizedQuestionContent(
                    question = "भारत के राष्ट्रपति कौन हैं?", // Hindi script wrongly stored under 'ur'
                    options = mapOf("A" to "राज्य प्रमुख", "B" to "अध्यक्ष", "C" to "राज्यपाल", "D" to "मुख्य न्यायाधीश"),
                    explanation = "",
                    isVerified = false,
                    translationStatus = TranslationWorkflowStatus.PENDING.code
                )
            )
        )

        SampleData.questionsState.addAll(listOf(validDraftQ, hindiCorruptedQ))

        // While PENDING, student resolution must fall back to English
        val pendingStudentView = MultilingualExamManager.resolveLocalizedMcq(validDraftQ, "ur", requireVerified = true)
        assertFalse(pendingStudentView.isExactLanguageMatch)
        assertEquals("What is the capital of India?", pendingStudentView.questionText)

        // Admin rejects Q1 with note
        val rejected = MultilingualExamManager.rejectTranslationForQuestion(
            questionId = "E2E_UR_Q1",
            languageCode = "ur",
            rejectionReason = "Refine explanation phrasing"
        )!!
        assertEquals(TranslationWorkflowStatus.REJECTED, rejected.languages["ur"]?.resolvedStatus())
        assertEquals("Refine explanation phrasing", rejected.languages["ur"]?.resolvedRejectionReason)
        assertFalse(MultilingualExamManager.resolveLocalizedMcq(rejected, "ur", requireVerified = true).isExactLanguageMatch)

        // Attempting to approve Hindi-script Q2 must fail and mark FAILED
        val failedApproval = MultilingualExamManager.verifyTranslationForQuestion(
            questionId = "E2E_UR_Q2_BAD",
            languageCode = "ur",
            verified = true
        )!!
        assertFalse(failedApproval.languages["ur"]!!.isVerified)
        assertEquals(TranslationWorkflowStatus.FAILED, failedApproval.languages["ur"]?.resolvedStatus())
        assertTrue(failedApproval.languages["ur"]!!.resolvedErrorMessage.contains("Hindi", ignoreCase = true))

        // Bulk approve Q1 + Q2: only Q1 is valid so count == 1, Q2 remains FAILED
        val editedQ1 = rejected.languages["ur"]!!.copy(
            explanation = "نئی دہلی جمہوریہ ہند کا دارالحکومت ہے۔",
            translationStatus = TranslationWorkflowStatus.PENDING.code,
            rejectionReason = ""
        )
        SampleData.updateQuestion(rejected.copy(languages = rejected.languages + ("ur" to editedQ1)))

        val approvedCount = MultilingualExamManager.batchVerifyTranslations(
            questionIds = listOf("E2E_UR_Q1", "E2E_UR_Q2_BAD"),
            languageCode = "ur"
        )
        assertEquals(1, approvedCount)

        val approvedQ1 = SampleData.questionsState.first { it.id == "E2E_UR_Q1" }
        assertTrue(approvedQ1.languages["ur"]!!.isVerified)
        assertEquals(TranslationWorkflowStatus.APPROVED, approvedQ1.languages["ur"]?.resolvedStatus())

        val studentUrduView = MultilingualExamManager.resolveLocalizedMcq(approvedQ1, "ur", requireVerified = true)
        assertTrue(studentUrduView.isExactLanguageMatch)
        assertEquals("ur", studentUrduView.resolvedLanguageCode)
        assertEquals("بھارت کا دارالحکومت کیا ہے؟", studentUrduView.questionText)
    }

    @Test
    fun roomMigrationDaoAndDiskPersistencePreserveUrduTranslationsAndStatuses() = runBlocking {
        // 1. Verify MIGRATION_18_19 upgrades legacy schema without data loss
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null) // in-memory SQLite DB
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(18) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS question_bank (
                                id TEXT NOT NULL PRIMARY KEY,
                                appId TEXT NOT NULL,
                                subjectId TEXT NOT NULL,
                                unitId TEXT NOT NULL,
                                topicId TEXT NOT NULL,
                                setName TEXT NOT NULL,
                                questionText TEXT NOT NULL,
                                optionsJson TEXT NOT NULL,
                                correctOption TEXT NOT NULL,
                                explanation TEXT NOT NULL,
                                year TEXT NOT NULL,
                                difficulty TEXT NOT NULL,
                                questionHighlightsJson TEXT NOT NULL,
                                explanationHighlightsJson TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS current_affairs (
                                id TEXT NOT NULL PRIMARY KEY,
                                appId TEXT NOT NULL,
                                title TEXT NOT NULL,
                                category TEXT NOT NULL,
                                content TEXT NOT NULL,
                                month TEXT NOT NULL,
                                publishedDate TEXT NOT NULL,
                                imageUrl TEXT,
                                sourceUrl TEXT,
                                attachmentsJson TEXT NOT NULL,
                                tagsJson TEXT NOT NULL,
                                readTimeMinutes INTEGER NOT NULL,
                                isFeatured INTEGER NOT NULL,
                                authorName TEXT NOT NULL,
                                status TEXT NOT NULL,
                                explanation TEXT
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        val rawDb = helper.writableDatabase
        AppDatabase.MIGRATION_18_19.migrate(rawDb)
        rawDb.query("PRAGMA table_info(current_affairs)").use { cursor ->
            val cols = mutableSetOf<String>()
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                cols.add(cursor.getString(nameIdx))
            }
            assertTrue(cols.contains("localizedTitles"))
            assertTrue(cols.contains("translationStatuses"))
            assertTrue(cols.contains("translationErrors"))
            assertTrue(cols.contains("translationRejectionNotes"))
        }
        helper.close()

        // 2. Room DAO round-trip + CatalogPersistenceStore round-trip
        val memDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val q = Question(
                id = "E2E_UR_ROOM_Q",
                appId = "APPSC_GROUP_2",
                subjectId = "ECONOMY",
                questionText = "What is Repo Rate?",
                options = mapOf("A" to "Policy lending rate", "B" to "Tax rate", "C" to "Import tariff", "D" to "Fiscal deficit"),
                correctOption = "A",
                explanation = "Rate at which RBI lends short-term funds to banks.",
                isVerified = true,
                languages = mapOf(
                    "en" to LocalizedQuestionContent(
                        question = "What is Repo Rate?",
                        options = mapOf("A" to "Policy lending rate", "B" to "Tax rate", "C" to "Import tariff", "D" to "Fiscal deficit"),
                        explanation = "Rate at which RBI lends short-term funds to banks.",
                        isVerified = true,
                        translationStatus = TranslationWorkflowStatus.APPROVED.code
                    ),
                    "ur" to LocalizedQuestionContent(
                        question = "ریپو ریٹ کیا ہے؟",
                        options = mapOf("A" to "پالیسی قرض کی شرح", "B" to "ٹیکس کی شرح", "C" to "درآمدی محصول", "D" to "مالی خسارہ"),
                        explanation = "وہ شرح جس پر آر بی آئی بینکوں کو قلیل مدتی قرض دیتا ہے۔",
                        isVerified = true,
                        translationStatus = TranslationWorkflowStatus.APPROVED.code
                    )
                )
            )
            memDb.questionDao().insertQuestions(listOf(q.toEntity("APPSC_GROUP_2")))
            val reloadedQ = memDb.questionDao().getAllQuestionsDirect("APPSC_GROUP_2")
                .first { it.id == "E2E_UR_ROOM_Q" }
                .toDomainQuestion()
            assertEquals("ریپو ریٹ کیا ہے؟", reloadedQ.languages["ur"]?.question)
            assertEquals(TranslationWorkflowStatus.APPROVED, reloadedQ.languages["ur"]?.resolvedStatus())

            val ca = CurrentAffair(
                id = "e2e-ur-room-ca",
                appId = "APPSC_GROUP_2",
                title = "Clean Energy Grid",
                summary = "Solar corridor approved.",
                content = "",
                articleType = "EXTERNAL",
                externalUrl = "https://pib.gov.in/clean-energy",
                normalizedExternalUrl = "https://pib.gov.in/clean-energy",
                sourceWebsiteName = "PIB",
                month = "December",
                year = "2026",
                publishedDate = "2026-12-08",
                status = "PUBLISHED",
                localizedTitles = mapOf("en" to "Clean Energy Grid", "ur" to "کلین انرجی گرڈ"),
                localizedSummaries = mapOf("en" to "Solar corridor approved.", "ur" to "شمسی راہداری منظور کی گئی۔"),
                approvedLanguages = mapOf("en" to true, "ur" to true),
                translationStatuses = mapOf("en" to "APPROVED", "ur" to "APPROVED")
            )
            memDb.currentAffairsDao().insertCurrentAffairs(listOf(ca.toEntity()))
            val reloadedCa = memDb.currentAffairsDao().getCurrentAffairById("e2e-ur-room-ca")!!.toDomain()
            assertEquals("کلین انرجی گرڈ", reloadedCa.localizedTitles["ur"])
            assertEquals("شمسی راہداری منظور کی گئی۔", reloadedCa.localizedSummaries["ur"])
            assertEquals(TranslationWorkflowStatus.APPROVED, reloadedCa.resolvedTranslationStatus("ur"))

            CatalogPersistenceStore.saveCurrentAffairsArticles(context, listOf(ca))
            val diskLoaded = CatalogPersistenceStore.loadCurrentAffairsArticles(context).first { it.id == "e2e-ur-room-ca" }
            assertEquals("کلین انرجی گرڈ", diskLoaded.localizedTitles["ur"])
            assertTrue(diskLoaded.isTranslationApproved("ur"))
        } finally {
            memDb.close()
        }
    }

    @Test
    fun composeStudentReadersRenderApprovedUrduInRtlLayout() {
        val approvedExternalArticle = ExternalArticleUtils.buildExternalArticleRecord(
            id = "e2e-ur-ui-ext",
            appId = "APPSC_GROUP_2",
            title = "National Quantum Mission",
            externalUrl = "https://dst.gov.in/quantum-mission",
            sourceWebsiteName = "DST",
            category = "Science",
            language = "English",
            month = "December",
            year = "2026",
            publishedDate = "2026-12-09",
            status = "PUBLISHED",
            summary = "Quantum computing roadmap.",
            localizedTitles = mapOf(
                "en" to "National Quantum Mission",
                "ur" to "قومی کوانٹم مشن"
            ),
            localizedSummaries = mapOf(
                "en" to "Quantum computing roadmap.",
                "ur" to "کوانٹم کمپیوٹنگ کا روڈ میپ۔"
            ),
            approvedLanguages = mapOf("en" to true, "ur" to true)
        ).copy(
            translationStatuses = mapOf("en" to "APPROVED", "ur" to "APPROVED")
        )

        composeTestRule.setContent {
            ExternalArticleReaderScreen(
                article = approvedExternalArticle,
                onBack = {},
                onHome = {}
            )
        }

        // Initially shows English (LTR)
        composeTestRule.onNodeWithTag("ca_external_article_title")
            .assertIsDisplayed()
            .assertTextEquals("National Quantum Mission")

        // Tap Urdu switcher chip
        composeTestRule.onNodeWithTag("lang_switch_ur").performClick()
        composeTestRule.waitForIdle()

        // Verifies RTL layout direction and authentic Urdu title + summary rendered
        val titleNode = composeTestRule.onNodeWithTag("ca_external_article_title")
            .assertIsDisplayed()
            .assertTextEquals("قومی کوانٹم مشن")
            .fetchSemanticsNode()
        assertEquals(LayoutDirection.Rtl, titleNode.layoutInfo.layoutDirection)
        composeTestRule.onNodeWithText("کوانٹم کمپیوٹنگ کا روڈ میپ۔").assertIsDisplayed()
    }

    @Test
    fun composeInternalArticleDetailRendersUrduRtlAndRespectsAdminVisibilityControls() {
        val article = CurrentAffair(
            id = "e2e-ur-ui-int",
            appId = "APPSC_GROUP_2",
            title = "Constitutional Amendments",
            summary = "Key parliamentary reforms.",
            content = "## Key Clause\n- Fundamental rights protection strengthened.",
            articleType = "INTERNAL",
            month = "December",
            year = "2026",
            publishedDate = "2026-12-09",
            status = "PUBLISHED",
            localizedTitles = mapOf("en" to "Constitutional Amendments", "ur" to "آئینی ترامیم"),
            localizedSummaries = mapOf("en" to "Key parliamentary reforms.", "ur" to "اہم پارلیمانی اصلاحات۔"),
            localizedContents = mapOf(
                "en" to "## Key Clause\n- Fundamental rights protection strengthened.",
                "ur" to "## اہم شق\n- بنیادی حقوق کے تحفظ کو مضبوط بنایا گیا۔"
            ),
            approvedLanguages = mapOf("en" to true, "ur" to true),
            translationStatuses = mapOf("en" to "APPROVED", "ur" to "APPROVED")
        )

        composeTestRule.setContent {
            CurrentAffairsArticleDetailScreen(
                article = article,
                onBack = {},
                onHome = {},
                onOpenAttachmentPdf = { _, _ -> }
            )
        }

        composeTestRule.onNodeWithTag("lang_switch_ur").performClick()
        composeTestRule.waitForIdle()
        val rtlTitle = composeTestRule.onNodeWithTag("ca_article_detail_title").fetchSemanticsNode()
        assertEquals(LayoutDirection.Rtl, rtlTitle.layoutInfo.layoutDirection)
        composeTestRule.onNodeWithText("آئینی ترامیم").assertIsDisplayed()

        // Admin hides Urdu strictly for Individual App ("APPSC_GROUP_2")
        MultilingualExamManager.setLanguageVisibility(
            context = context,
            scope = TranslationVisibilityScope.INDIVIDUAL_APP,
            appIds = listOf("APPSC_GROUP_2"),
            languageCode = "ur",
            visible = false
        )
        composeTestRule.waitForIdle()

        // Student chip for Urdu disappears and reader automatically falls back to English
        assertEquals(0, composeTestRule.onAllNodes(androidx.compose.ui.test.hasTestTag("lang_switch_ur")).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithText("Constitutional Amendments").assertIsDisplayed()
    }

    @Test
    fun translationVisibilityControlsWorkAcrossIndividualSelectedAndAllApps() {
        val appA = "APPSC_GROUP_2"
        val appB = "TSPSC_GROUP_2"
        val appC = "AP_DSC"

        val urduArticleA = CurrentAffair(
            id = "e2e-ur-vis-a",
            appId = appA,
            title = "Water Treaty",
            summary = "Basin sharing framework.",
            content = "",
            articleType = "EXTERNAL",
            externalUrl = "https://jalshakti-dowr.gov.in/treaty",
            approvedLanguages = mapOf("en" to true, "ur" to true, "te" to true),
            localizedTitles = mapOf("en" to "Water Treaty", "ur" to "آبی معاہدہ", "te" to "జల ఒప్పందం"),
            translationStatuses = mapOf("en" to "APPROVED", "ur" to "APPROVED", "te" to "APPROVED")
        )
        val mcqA = Question(
            id = "E2E_UR_VIS_MCQ_A",
            appId = appA,
            subjectId = "GEO",
            questionText = "Origin of Krishna River?",
            options = mapOf("A" to "Mahabaleshwar", "B" to "Trimbak", "C" to "Amarkantak", "D" to "Coorg"),
            correctOption = "A",
            isVerified = true,
            languages = mapOf(
                "en" to LocalizedQuestionContent("Origin of Krishna River?", mapOf("A" to "Mahabaleshwar"), isVerified = true),
                "ur" to LocalizedQuestionContent("دریائے کرشنا کہاں سے نکلتا ہے؟", mapOf("A" to "مہابلیشور"), isVerified = true, translationStatus = "APPROVED"),
                "te" to LocalizedQuestionContent("కృష్ణా నది ఎక్కడ పుడుతుంది?", mapOf("A" to "మహాబలేశ్వర్"), isVerified = true, translationStatus = "APPROVED")
            )
        )

        // 1. Individual App: Hide Urdu ONLY for appA
        MultilingualExamManager.setLanguageVisibility(
            context = context,
            scope = TranslationVisibilityScope.INDIVIDUAL_APP,
            appIds = listOf(appA),
            languageCode = "ur",
            visible = false
        )
        assertFalse(MultilingualExamManager.isLanguageVisibleForStudent(appA, "ur"))
        assertTrue(MultilingualExamManager.isLanguageVisibleForStudent(appA, "te"))
        assertTrue(MultilingualExamManager.isLanguageVisibleForStudent(appB, "ur"))
        assertEquals("en", urduArticleA.resolveStudentLanguageCode("ur", appIdOverride = appA))
        assertEquals("te", urduArticleA.resolveStudentLanguageCode("te", appIdOverride = appA))
        assertEquals("en", MultilingualExamManager.resolveLocalizedMcq(mcqA, "ur", bypassVisibilityCheck = false).resolvedLanguageCode)
        // Admin bypass always sees Urdu
        assertEquals("ur", MultilingualExamManager.resolveLocalizedMcq(mcqA, "ur", bypassVisibilityCheck = true).resolvedLanguageCode)
        assertFalse(MultilingualExamManager.getReaderLanguagesForExam(appA, respectStudentVisibility = true).any { it.code == "ur" })
        assertTrue(MultilingualExamManager.getReaderLanguagesForExam(appA, respectStudentVisibility = false).any { it.code == "ur" })

        // 2. Selected Apps: Hide Urdu for appA & appB, leave appC untouched
        MultilingualExamManager.resetVisibilityConfigForTesting(context)
        MultilingualExamManager.setLanguageVisibility(
            context = context,
            scope = TranslationVisibilityScope.SELECTED_APPS,
            appIds = listOf(appA, appB),
            languageCode = "ur",
            visible = false
        )
        assertFalse(MultilingualExamManager.isLanguageVisibleForStudent(appA, "ur"))
        assertFalse(MultilingualExamManager.isLanguageVisibleForStudent(appB, "ur"))
        assertTrue(MultilingualExamManager.isLanguageVisibleForStudent(appC, "ur"))

        // 3. All Apps: Hide all non-English translations globally
        MultilingualExamManager.setAllTranslationsVisibility(
            context = context,
            scope = TranslationVisibilityScope.ALL_APPS,
            appIds = emptyList(),
            visible = false
        )
        assertFalse(MultilingualExamManager.isLanguageVisibleForStudent(appA, "te"))
        assertFalse(MultilingualExamManager.isLanguageVisibleForStudent(appB, "ur"))
        assertFalse(MultilingualExamManager.isLanguageVisibleForStudent(appC, "te"))
        assertTrue(MultilingualExamManager.isLanguageVisibleForStudent(appC, "en"))
        assertEquals(listOf("en"), MultilingualExamManager.getReaderLanguagesForExam(appC, respectStudentVisibility = true).map { it.code })

        // Re-enable All Apps restores full visibility
        MultilingualExamManager.setAllTranslationsVisibility(
            context = context,
            scope = TranslationVisibilityScope.ALL_APPS,
            appIds = emptyList(),
            visible = true
        )
        assertTrue(MultilingualExamManager.isLanguageVisibleForStudent(appC, "te"))
        assertTrue(MultilingualExamManager.isLanguageVisibleForStudent(appA, "ur"))
    }
}
