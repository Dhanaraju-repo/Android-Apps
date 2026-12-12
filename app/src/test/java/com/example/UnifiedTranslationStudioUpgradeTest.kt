package com.example

import com.example.data.SampleData
import com.example.model.AppTenantModel
import com.example.model.CurrentAffair
import com.example.model.LocalizedQuestionContent
import com.example.model.MonthlyCurrentAffairsEdition
import com.example.model.MonthlyCurrentAffairsSet
import com.example.model.Question
import com.example.model.Subject
import com.example.model.TopicModel
import com.example.model.TranslationContentType
import com.example.model.TranslationJobStatus
import com.example.model.TranslationWorkflowStatus
import com.example.model.UnitModel
import com.example.model.WebUrlContentModel
import com.example.ui.screens.TranslationPaginationHelper
import com.example.util.CurrentAffairsTranslationManager
import com.example.util.EducationalTranslationEngine
import com.example.util.LanguagePolicyEngine
import com.example.util.MultilingualExamManager
import com.example.util.TranslationHistoryManager
import com.example.util.TranslationJobQueueManager
import com.example.util.TranslationMemoryAndGlossaryManager
import com.example.util.UrlArticleContentEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Pure JVM end-to-end verification tests for the Learning Academy Unified AI Translation Studio Upgrade.
 */
class UnifiedTranslationStudioUpgradeTest {

    @Before
    fun setUp() {
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = null
        UrlArticleContentEngine.htmlFetcherOverride = null
        TranslationJobQueueManager.customItemExecutorOverride = null
        TranslationJobQueueManager.retryBackoffDelaysMs = listOf(0L, 0L)
        TranslationJobQueueManager.resetForTesting()
        TranslationMemoryAndGlossaryManager.clearAllForTesting()
        TranslationHistoryManager.clearAllForTesting()
        MultilingualExamManager.replaceUnifiedExams(null, MultilingualExamManager.defaultUnifiedExams())
        MultilingualExamManager.setActiveExam(null, "APPSC_GROUP_2")
        SampleData.currentActiveAppId.value = "APPSC_GROUP_2"
    }

    @After
    fun tearDown() {
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = null
        UrlArticleContentEngine.htmlFetcherOverride = null
        TranslationJobQueueManager.customItemExecutorOverride = null
        TranslationJobQueueManager.resetForTesting()
        TranslationMemoryAndGlossaryManager.clearAllForTesting()
        TranslationHistoryManager.clearAllForTesting()
        SampleData.questionsState.removeAll { it.id.startsWith("UTSU_") }
        SampleData.subjectsState.removeAll { it.id.startsWith("utsu_subj_") }
        SampleData.currentAffairsState.removeAll { it.id.startsWith("utsu_ca_") }
        SampleData.monthlyCurrentAffairsState.removeAll { it.id.startsWith("utsu_ca_ed_") }
        SampleData.webUrlContentsState.removeAll { it.id.startsWith("utsu_url_") }
    }

    @Test
    fun examWiseLanguagePolicy_strictTwoLanguagesStateAndCentralZeroUrdu() {
        assertTrue(LanguagePolicyEngine.isRemovedLegacyLanguage("ur"))
        assertEquals(listOf("en", "te"), LanguagePolicyEngine.resolveTwoLanguageCodes("APPSC_GROUP_2"))
        assertEquals(listOf("en", "te"), LanguagePolicyEngine.resolveTwoLanguageCodes("TSPSC_GROUP_2"))
        assertEquals(listOf("en", "hi"), LanguagePolicyEngine.resolveTwoLanguageCodes("SSC_CGL"))
        assertEquals(listOf("en", "hi"), LanguagePolicyEngine.resolveTwoLanguageCodes("RRB_NTPC"))

        val kaTenant = AppTenantModel(
            id = "kpsc-kas-custom",
            name = "KPSC KAS",
            shortName = "KPSC",
            category = "State Govt",
            tagline = "Karnataka PSC",
            accentColorHex = "#2563EB",
            studentCount = "10K+",
            stateName = "Karnataka",
            examCategory = "STATE_GOVT"
        )
        assertEquals(listOf("en", "kn"), LanguagePolicyEngine.resolveTwoLanguageCodes(kaTenant.id, tenant = kaTenant))
    }

    @Test
    fun englishOnlyJsonUpload_andAutoTranslateQueue_preservesEnglishAndGatesStudentsUntilApproved() = runBlocking {
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = { text, targetLang, _ ->
            if (targetLang == "te") Result.success("తెలుగు: $text") else Result.success("हिंदी: $text")
        }

        val json = """
            [
              {
                "id": "UTSU_Q1",
                "subjectId": "polity",
                "unitId": "u1",
                "topicId": "t1",
                "questionText": "Which Article guarantees Fundamental Rights in India?",
                "options": {
                  "A": "Part III",
                  "B": "Part IV",
                  "C": "Part V",
                  "D": "Part IX"
                },
                "correctOption": "A",
                "explanation": "Fundamental Rights are enshrined in Part III."
              }
            ]
        """.trimIndent()

        val summary = MultilingualExamManager.importQuestionsFromJson(json, examId = "APPSC_GROUP_2")
        assertEquals(1, summary.importedQuestions.size)
        val imported = summary.importedQuestions.first()
        SampleData.questionsState.add(imported)

        // Student should fall back cleanly to English while Telugu is not yet approved
        val studentBeforeApproval = MultilingualExamManager.resolveLocalizedMcq(
            question = imported,
            requestedLanguageCode = "te",
            requireVerified = true,
            bypassVisibilityCheck = true
        )
        assertEquals("en", studentBeforeApproval.resolvedLanguageCode)
        assertFalse(studentBeforeApproval.isVerifiedTranslation)

        // Enqueue and process background queue job
        val job = TranslationJobQueueManager.enqueueTranslationJob(
            appId = "APPSC_GROUP_2",
            contentType = TranslationContentType.MCQ,
            targetLang = "te",
            itemIds = listOf("UTSU_Q1"),
            batchSize = 25
        )
        val doneJob = TranslationJobQueueManager.processJobSynchronously(job.jobId)
        assertNotNull(doneJob)
        assertEquals(TranslationJobStatus.COMPLETED, doneJob?.status)
        assertTrue(TranslationJobQueueManager.canPublishJobResults(job.jobId))

        val drafted = SampleData.questionsState.first { it.id == "UTSU_Q1" }
        assertEquals(TranslationWorkflowStatus.PENDING_VERIFICATION, drafted.languages["te"]?.resolvedStatus())

        // Still hidden from student until explicit Admin approval!
        val studentWhilePending = MultilingualExamManager.resolveLocalizedMcq(
            question = drafted,
            requestedLanguageCode = "te",
            requireVerified = true,
            bypassVisibilityCheck = true
        )
        assertEquals("en", studentWhilePending.resolvedLanguageCode)

        // Admin approves
        val approved = MultilingualExamManager.verifyTranslationForQuestion("UTSU_Q1", "te", verified = true)
        assertNotNull(approved)
        assertEquals(TranslationWorkflowStatus.APPROVED, approved?.languages?.get("te")?.resolvedStatus())

        val studentAfterApproval = MultilingualExamManager.resolveLocalizedMcq(
            question = approved!!,
            requestedLanguageCode = "te",
            requireVerified = true,
            bypassVisibilityCheck = true
        )
        assertEquals("te", studentAfterApproval.resolvedLanguageCode)
        assertTrue(studentAfterApproval.isVerifiedTranslation)
        assertEquals("A", approved.correctOption)
    }

    @Test
    fun translationMemoryAndGlossary_preserveFormulasMarkdownTablesAndEnforceTerms() = runBlocking {
        TranslationMemoryAndGlossaryManager.upsertGlossaryEntry(
            sourceTerm = "Supreme Court",
            targetLang = "te",
            preferredTranslation = "సుప్రీంకోర్టు",
            domainTag = "POLITY"
        )

        var remoteCalls = 0
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = { text, targetLang, _ ->
            remoteCalls++
            if (targetLang == "te") {
                Result.success("అనువాదం: $text")
            } else {
                Result.success("अनुवाद: $text")
            }
        }

        val input = "What is the formula for water H2O?\n\n| Ion | Charge |\n|---|---|\n| Na+ | +1 |"
        val first = EducationalTranslationEngine.translateTextCheckedAsync(input, "te", domain = "SCIENCE")
        assertTrue(first.isSuccess)
        assertTrue(first.translatedText.contains("H2O"))
        assertTrue(first.translatedText.contains("| Ion | Charge |"))
        assertTrue(first.translatedText.contains("| Na+ | +1 |"))
        val callsAfterFirst = remoteCalls

        // Second call with identical text hits Translation Memory without remote calls
        val second = EducationalTranslationEngine.translateTextCheckedAsync(input, "te", domain = "SCIENCE")
        assertTrue(second.isSuccess)
        assertEquals(first.translatedText, second.translatedText)
        assertEquals(callsAfterFirst, remoteCalls)

        // Glossary post-enforcement works deterministically
        val glossaryOut = TranslationMemoryAndGlossaryManager.applyGlossaryEnforcement(
            sourceEnglish = "Power of Supreme Court",
            translatedCandidate = "అధికారం సుప్రీం కోర్ట్ ఉంది",
            targetLang = "te"
        )
        assertTrue(glossaryOut.contains("సుప్రీంకోర్టు"))
    }

    @Test
    fun paginationAndPageApproval_max25ItemsPerPageAcrossSyllabusAndCaMcqs() = runBlocking {
        val questions = (1..60).map { i ->
            Question(
                id = "UTSU_PG_$i",
                appId = "APPSC_GROUP_2",
                subjectId = "polity",
                unitId = "u1",
                topicId = "t1",
                questionText = "Question $i text",
                options = mapOf("A" to "Opt A$i", "B" to "Opt B$i", "C" to "Opt C$i", "D" to "Opt D$i"),
                correctOption = "A",
                explanation = "Explanation $i",
                languages = mapOf(
                    "en" to LocalizedQuestionContent(
                        question = "Question $i text",
                        options = mapOf("A" to "Opt A$i", "B" to "Opt B$i", "C" to "Opt C$i", "D" to "Opt D$i"),
                        explanation = "Explanation $i",
                        isVerified = true,
                        translationStatus = TranslationWorkflowStatus.APPROVED.code
                    ),
                    "te" to LocalizedQuestionContent(
                        question = "తెలుగు ప్రశ్న $i",
                        options = mapOf("A" to "ఎ$i", "B" to "బి$i", "C" to "సి$i", "D" to "డి$i"),
                        explanation = "వివరణ $i",
                        isVerified = false,
                        translationStatus = TranslationWorkflowStatus.PENDING_VERIFICATION.code
                    )
                )
            )
        }
        SampleData.questionsState.addAll(questions)

        assertEquals(3, TranslationPaginationHelper.totalPagesFor(questions.size))
        val page1 = TranslationPaginationHelper.slicePage(questions, 1)
        val page2 = TranslationPaginationHelper.slicePage(questions, 2)
        val page3 = TranslationPaginationHelper.slicePage(questions, 3)
        assertEquals(25, page1.size)
        assertEquals(25, page2.size)
        assertEquals(10, page3.size)

        // Approve only Page 1 (<=25)
        val approvedCount = MultilingualExamManager.approveQuestionsPage(page1.map { it.id }, "te")
        assertEquals(25, approvedCount)
        assertEquals(TranslationWorkflowStatus.APPROVED, SampleData.questionsState.first { it.id == "UTSU_PG_1" }.languages["te"]?.resolvedStatus())
        assertEquals(TranslationWorkflowStatus.PENDING_VERIFICATION, SampleData.questionsState.first { it.id == "UTSU_PG_26" }.languages["te"]?.resolvedStatus())
    }

    @Test
    fun syllabusNodes_translationApprovalAndStudentFallbackGate() = runBlocking {
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = { text, lang, _ ->
            if (lang == "te") Result.success("తెలుగు: $text") else Result.success("हिंदी: $text")
        }

        val topic = TopicModel(id = "utsu_topic_1", unitId = "utsu_unit_1", name = "Preamble", subtitle = "Core values")
        val unit = UnitModel(id = "utsu_unit_1", subjectId = "utsu_subj_1", unitNumber = 1, name = "Indian Constitution", topics = listOf(topic))
        val subject = Subject(id = "utsu_subj_1", appId = "APPSC_GROUP_2", name = "Indian Polity", iconName = "Gavel", quote = "Governance", units = listOf(unit))
        SampleData.subjectsState.add(subject)

        assertTrue(MultilingualExamManager.autoTranslateSyllabusNodeAndSave(TranslationContentType.SUBJECT, subject.id, "te"))
        assertTrue(MultilingualExamManager.autoTranslateSyllabusNodeAndSave(TranslationContentType.UNIT, unit.id, "te"))
        assertTrue(MultilingualExamManager.autoTranslateSyllabusNodeAndSave(TranslationContentType.TOPIC, topic.id, "te"))

        // Student sees English until Admin approves
        val draftSubject = SampleData.subjectsState.first { it.id == subject.id }
        assertEquals("Indian Polity", draftSubject.resolveLocalizedName("te", enforceApproval = true))

        assertTrue(MultilingualExamManager.approveSyllabusNodeTranslation(TranslationContentType.SUBJECT, subject.id, "te"))
        val approvedSubject = SampleData.subjectsState.first { it.id == subject.id }
        assertTrue(approvedSubject.resolveLocalizedName("te", enforceApproval = true).startsWith("తెలుగు:"))

        // Reject falls back to English
        assertTrue(MultilingualExamManager.rejectSyllabusNodeTranslation(TranslationContentType.SUBJECT, subject.id, "te", "Fix term"))
        val rejectedSubject = SampleData.subjectsState.first { it.id == subject.id }
        assertEquals("Indian Polity", rejectedSubject.resolveLocalizedName("te", enforceApproval = true))
    }

    @Test
    fun caMcqsAndUrlArticles_isolatedPerExamApp_andPartialHtmlExtractionFlaggedExplicitly() = runBlocking {
        val qA = Question(
            id = "UTSU_CA_Q1",
            appId = "APPSC_GROUP_2",
            subjectId = "ca",
            unitId = "u1",
            topicId = "t1",
            questionText = "Which space mission launched?",
            options = mapOf("A" to "M1", "B" to "M2", "C" to "M3", "D" to "M4"),
            correctOption = "B",
            languages = mapOf(
                "en" to LocalizedQuestionContent(
                    question = "Which space mission launched?",
                    options = mapOf("A" to "M1", "B" to "M2", "C" to "M3", "D" to "M4"),
                    isVerified = true,
                    translationStatus = TranslationWorkflowStatus.APPROVED.code
                ),
                "te" to LocalizedQuestionContent(
                    question = "ఏ అంతరిక్ష ప్రయోగం జరిగింది?",
                    options = mapOf("A" to "ఎ1", "B" to "బి2", "C" to "సి3", "D" to "డి4"),
                    isVerified = false,
                    translationStatus = TranslationWorkflowStatus.PENDING_VERIFICATION.code
                )
            )
        )
        val editionA = MonthlyCurrentAffairsEdition(
            id = "utsu_ca_ed_appsc",
            appId = "APPSC_GROUP_2",
            month = "January",
            year = 2026,
            sets = listOf(MonthlyCurrentAffairsSet(id = "s1", title = "Set 1", questions = listOf(qA)))
        )
        val editionB = editionA.copy(id = "utsu_ca_ed_tspsc", appId = "TSPSC_GROUP_2")
        SampleData.monthlyCurrentAffairsState.addAll(listOf(editionA, editionB))

        val res = CurrentAffairsTranslationManager.approveQuestionTranslationForApp(
            appId = "APPSC_GROUP_2",
            editionId = "utsu_ca_ed_appsc",
            setId = "s1",
            questionId = "UTSU_CA_Q1",
            languageCode = "te"
        )
        assertTrue(res.isSuccess)
        val reloadedA = SampleData.monthlyCurrentAffairsState.first { it.id == "utsu_ca_ed_appsc" }.sets.first().questions.first()
        val reloadedB = SampleData.monthlyCurrentAffairsState.first { it.id == "utsu_ca_ed_tspsc" }.sets.first().questions.first()
        assertTrue(CurrentAffairsTranslationManager.isTranslationApprovedForStudent(reloadedA, "te"))
        assertFalse(CurrentAffairsTranslationManager.isTranslationApprovedForStudent(reloadedB, "te"))

        // HTML table & partial SPA extraction detection
        val htmlWithTable = """
            <html><head><title>RBI Monetary Report</title></head>
            <body><article>
            <h1>RBI Policy Summary</h1>
            <p>The committee kept rates steady.</p>
            <table><tr><th>Rate</th><th>Value</th></tr><tr><td>Repo</td><td>6.50%</td></tr></table>
            </article></body></html>
        """.trimIndent()
        val snap = UrlArticleContentEngine.extractArticleFromHtml("https://rbi.org.in/report", htmlWithTable)
        assertTrue(snap.markdownContent.contains("| Rate | Value |"))
        assertTrue(snap.markdownContent.contains("| Repo | 6.50% |"))
        assertFalse(snap.isPartialExtraction)

        val spaHtml = """<html><head><title>JS Portal</title></head><body><div id="root"></div><noscript>Please enable JavaScript</noscript></body></html>"""
        val spaSnap = UrlArticleContentEngine.extractArticleFromHtml("https://example.org/spa", spaHtml)
        assertTrue(spaSnap.isPartialExtraction)
        assertTrue(spaSnap.extractionWarning.isNotBlank())
    }

    @Test
    fun translationVersionHistory_restoreNonDestructiveAndQueuePauseResumeRetry() = runBlocking {
        val urlModel = WebUrlContentModel(
            id = "utsu_url_1",
            appId = "APPSC_GROUP_2",
            title = "Original English Headline",
            summary = "Short English summary.",
            content = "Full English body paragraph.",
            url = "https://example.org/news",
            normalizedUrl = "https://example.org/news",
            localizedTitles = mapOf("en" to "Original English Headline", "te" to "పాత తెలుగు శీర్షిక"),
            localizedContents = mapOf("en" to "Full English body paragraph.", "te" to "పాత తెలుగు వ్యాసం"),
            translationStatuses = mapOf("en" to "APPROVED", "te" to "PENDING_VERIFICATION")
        )
        SampleData.webUrlContentsState.add(urlModel)

        val v1 = TranslationHistoryManager.recordVersion(
            appId = "APPSC_GROUP_2",
            contentType = TranslationContentType.URL_ARTICLE,
            contentId = urlModel.id,
            languageCode = "te",
            titleOrQuestion = "పాత తెలుగు శీర్షిక",
            bodyOrExplanation = "పాత తెలుగు వ్యాసం",
            status = TranslationWorkflowStatus.APPROVED,
            changeSummary = "Initial approved version"
        )
        UrlArticleContentEngine.saveManualTranslationEditForWebUrl(
            context = null,
            urlModel = urlModel,
            languageCode = "te",
            title = "కొత్త సవరణ శీర్షిక",
            summary = "సారాంశం",
            content = "కొత్త వ్యాసం",
            isUniversalCa = false
        )
        assertTrue(TranslationHistoryManager.restoreVersion(null, v1.versionId))
        val restored = SampleData.webUrlContentsState.first { it.id == urlModel.id }
        assertEquals("Original English Headline", restored.title) // English intact!
        assertEquals("పాత తెలుగు శీర్షిక", restored.localizedTitles["te"])
        assertEquals(TranslationWorkflowStatus.PENDING_VERIFICATION, restored.resolvedTranslationStatus("te"))

        // Queue pause, duplicate guard, retry failed & publish guard
        var attempts = 0
        TranslationJobQueueManager.customItemExecutorOverride = { item, _ ->
            attempts++
            if (attempts == 1 && item.itemId == "Q_RETRY") {
                Result.failure(IllegalStateException("Transient network error"))
            } else {
                Result.success(Unit)
            }
        }
        val qJob = TranslationJobQueueManager.enqueueTranslationJob(
            appId = "APPSC_GROUP_2",
            contentType = TranslationContentType.MCQ,
            targetLang = "te",
            itemIds = listOf("Q_RETRY"),
            batchSize = 10
        )
        // Duplicate active job returns existing job instead of duplicating
        val dupJob = TranslationJobQueueManager.enqueueTranslationJob(
            appId = "APPSC_GROUP_2",
            contentType = TranslationContentType.MCQ,
            targetLang = "te",
            itemIds = listOf("Q_RETRY"),
            batchSize = 10
        )
        assertEquals(qJob.jobId, dupJob.jobId)

        TranslationJobQueueManager.pauseJob(qJob.jobId)
        assertFalse(TranslationJobQueueManager.canPublishJobResults(qJob.jobId))
        TranslationJobQueueManager.resumeJob(qJob.jobId)
        val finished = TranslationJobQueueManager.processJobSynchronously(qJob.jobId)
        assertEquals(TranslationJobStatus.COMPLETED, finished?.status)
        assertTrue(TranslationJobQueueManager.canPublishJobResults(qJob.jobId))
        assertTrue(attempts >= 2)
    }
}
