package com.example.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil.request.Options
import coil.request.Parameters
import com.example.model.CdnStorageConfig
import com.example.model.CurrentAffair
import com.example.model.LocalizedQuestionContent
import com.example.model.Question
import com.example.model.isRtlLanguage
import com.example.ui.components.optimizeImageUrlForFhd
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnifiedLearningAcademyUpdatesTest {

    @Before
    fun setUp() {
        CdnConfigManager.resetForTesting()
        MultilingualExamManager.replaceUnifiedExams(null, MultilingualExamManager.defaultUnifiedExams())
        MultilingualExamManager.setActiveExam(null, "APPSC_GROUP_2")
    }

    @After
    fun tearDown() {
        CdnConfigManager.resetForTesting()
    }

    @Test
    fun readerLanguagesIncludeEnglishMotherTongueAndRtlUrdu() {
        val readerLangs = MultilingualExamManager.getReaderLanguagesForExam("APPSC_GROUP_2")
        assertEquals(listOf("en", "te", "ur"), readerLangs.map { it.code })
        assertFalse(readerLangs[0].isRtl)
        assertFalse(readerLangs[1].isRtl)
        assertTrue(readerLangs[2].isRtl)
        assertTrue(isRtlLanguage("ur"))
        assertFalse(isRtlLanguage("te"))
    }

    @Test
    fun urduQuestionAndArticleTranslationsRequireAdminApprovalBeforeDisplay() {
        val urduDraftQ = Question(
            id = "Q_UR_GATE",
            appId = "APPSC_GROUP_2",
            subjectId = "POLITY",
            questionText = "Who is the constitutional head of India?",
            options = mapOf("A" to "Prime Minister", "B" to "President", "C" to "Chief Justice", "D" to "Speaker"),
            correctOption = "B",
            explanation = "The President is the constitutional head of state.",
            isVerified = true,
            languages = mapOf(
                "en" to LocalizedQuestionContent(
                    question = "Who is the constitutional head of India?",
                    options = mapOf("A" to "Prime Minister", "B" to "President", "C" to "Chief Justice", "D" to "Speaker"),
                    explanation = "The President is the constitutional head of state.",
                    isVerified = true
                ),
                "ur" to LocalizedQuestionContent(
                    question = "بھارت کا آئینی سربراہ کون ہے؟",
                    options = mapOf("A" to "وزیراعظم", "B" to "صدر", "C" to "چیف جسٹس", "D" to "اسپیکر"),
                    explanation = "صدر ریاست کا آئینی سربراہ ہوتا ہے۔",
                    isVerified = false
                )
            )
        )

        val unapprovedView = MultilingualExamManager.resolveLocalizedMcq(urduDraftQ, "ur", requireVerified = true)
        assertFalse(unapprovedView.isExactLanguageMatch)
        assertEquals("en", unapprovedView.resolvedLanguageCode)
        assertEquals("Who is the constitutional head of India?", unapprovedView.questionText)

        val approvedUrduQ = urduDraftQ.copy(
            languages = urduDraftQ.languages + ("ur" to urduDraftQ.languages["ur"]!!.copy(isVerified = true))
        )
        val approvedView = MultilingualExamManager.resolveLocalizedMcq(approvedUrduQ, "ur", requireVerified = true)
        assertTrue(approvedView.isExactLanguageMatch)
        assertEquals("ur", approvedView.resolvedLanguageCode)
        assertEquals("بھارت کا آئینی سربراہ کون ہے؟", approvedView.questionText)
    }

    @Test
    fun externalArticleApprovalGatePublishesEnglishByDefaultAndGatesMotherTongueAndUrdu() {
        val article = ExternalArticleUtils.buildExternalArticleRecord(
            id = "ext-approval-1",
            appId = "andhra-pradesh-appsc-group-2-en",
            title = "Union Budget Highlights",
            externalUrl = "https://www.clearias.com/union-budget/",
            sourceWebsiteName = "ClearIAS",
            category = "Economy",
            language = "English",
            month = "November",
            year = "2026",
            publishedDate = "2026-11-20",
            status = "PUBLISHED",
            summary = "Key fiscal policy proposals.",
            localizedTitles = mapOf(
                "en" to "Union Budget Highlights",
                "te" to "కేంద్ర బడ్జెట్ ముఖ్యాంశాలు",
                "ur" to "مرکزی بجٹ کی جھلکیاں"
            ),
            localizedSummaries = mapOf(
                "en" to "Key fiscal policy proposals.",
                "te" to "ముఖ్యమైన ఆర్థిక విధాన ప్రతిపాదనలు.",
                "ur" to "اہم مالیاتی پالیسی تجاویز۔"
            ),
            approvedLanguages = mapOf(
                "en" to true,
                "te" to false,
                "ur" to true
            )
        )

        // External articles always remain metadata-only (content == "")
        assertEquals("", article.content)
        // English is approved by default
        assertTrue(article.isTranslationApproved("en"))
        assertEquals("en", article.resolveStudentLanguageCode("en"))

        // Telugu draft exists, but approved == false -> students fall back to English
        assertFalse(article.isTranslationApproved("te"))
        assertEquals("en", article.resolveStudentLanguageCode("te"))
        assertEquals("Union Budget Highlights", article.resolveLocalizedTitle("te"))

        // Urdu has approved == true -> students see Urdu title & summary
        assertTrue(article.isTranslationApproved("ur"))
        assertEquals("ur", article.resolveStudentLanguageCode("ur"))
        assertEquals("مرکزی بجٹ کی جھلکیاں", article.resolveLocalizedTitle("ur"))
        assertEquals("اہم مالیاتی پالیسی تجاویز۔", article.resolveLocalizedSummary("ur"))
    }

    @Test
    fun urduOfflineDraftEngineProducesNonEmptyUrduDraft() {
        val draft = EducationalTranslationEngine.translateQuestion("What is the capital of India?", "ur")
        assertTrue(draft.isNotBlank())
        assertFalse(draft.equals("What is the capital of India?", ignoreCase = true))
    }

    @Test
    fun fallbackCandidateUrlsPreserveDirectR2HostWhenBypassCdnRewriteIsSet() {
        CdnConfigManager.resetForTesting(
            CdnStorageConfig(
                cdnBaseUrl = "https://cdn.myexamapp.in",
                configVersion = 2L,
                enabled = true,
                isFromRemote = true
            )
        )
        val r2Url = "https://pub-ee05aad5ae274a19848aa435db1bd1c7.r2.dev/apps/app-id/card_artwork/subject.jpg"
        assertEquals(
            "https://cdn.myexamapp.in/apps/app-id/card_artwork/subject.jpg",
            optimizeImageUrlForFhd(r2Url, rewriteCdn = true)
        )
        // When preparing fallback URLs, rewriteCdn = false must keep pub-*.r2.dev untouched
        assertEquals(r2Url, optimizeImageUrlForFhd(r2Url, rewriteCdn = false))

        // Coil mapper respects bypass_cdn_rewrite parameter on fallback retries
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mapper = CdnUrlCoilMapper()
        val bypassOptions = Options(
            context = context,
            parameters = Parameters.Builder().set("bypass_cdn_rewrite", true).build()
        )
        assertNull(mapper.map(r2Url, bypassOptions))

        val normalOptions = Options(context = context)
        assertNotNull(mapper.map(r2Url, normalOptions))
    }
}
