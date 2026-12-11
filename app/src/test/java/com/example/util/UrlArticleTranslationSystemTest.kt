package com.example.util

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.SampleData
import com.example.model.ExamType
import com.example.model.TranslationWorkflowStatus
import com.example.model.UnifiedExamConfig
import com.example.model.WebUrlContentModel
import com.example.ui.screens.WebUrlArticleReaderScreen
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
class UrlArticleTranslationSystemTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SampleData.initializeWithContext(context)
        UrlArticleContentEngine.htmlFetcherOverride = null
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = null
        UrlArticleContentEngine.clearCachesForTesting(context)
        MultilingualExamManager.replaceUnifiedExams(null, MultilingualExamManager.defaultUnifiedExams())
        MultilingualExamManager.resetVisibilityConfigForTesting(context)
        MultilingualExamManager.setActiveExam(context, "APPSC_GROUP_2")
        SampleData.currentActiveAppId.value = "APPSC_GROUP_2"
    }

    @After
    fun tearDown() {
        UrlArticleContentEngine.htmlFetcherOverride = null
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = null
        UrlArticleContentEngine.clearCachesForTesting(context)
        MultilingualExamManager.resetVisibilityConfigForTesting(context)
        SampleData.webUrlContentsState.removeAll { it.id.startsWith("test_url_") }
        UniversalCurrentAffairsManager.currentAffairsWebUrlsState.removeAll { it.id.startsWith("test_ca_url_") }
        SampleData.currentAffairsState.removeAll { it.id.startsWith("test_ext_") }
    }

    @Test
    fun htmlExtractionPreservesFormattingHeadingsListsLinksImagesAndDeduplicatesCache() = runBlocking {
        var fetchInvocations = 0
        var translationInvocations = 0

        val sampleHtml = """
            <html>
              <head>
                <title>Green Hydrogen Mission - PIB</title>
                <meta property="og:title" content="National Green Hydrogen Mission" />
                <meta property="og:description" content="Clean hydrogen roadmap for India's decarbonization." />
                <meta property="og:site_name" content="PIB India" />
                <meta property="og:image" content="https://pib.gov.in/images/hydrogen-hero.jpg" />
                <script>console.log('ignore script');</script>
              </head>
              <body>
                <nav>Skip navigation menu</nav>
                <article>
                  <h2>Policy Objectives</h2>
                  <p>India aims to become a <strong>global hub</strong> for green hydrogen production. Read <a href="https://mnre.gov.in/hydrogen">official guidelines</a>.</p>
                  <h3>Key Targets</h3>
                  <ul>
                    <li>Five million metric tonnes annual capacity by 2030</li>
                    <li>Dedicated export corridors across coastal states</li>
                  </ul>
                  <ol>
                    <li>Phase one pilot electrolyser deployment</li>
                    <li>Phase two commercial scale-up</li>
                  </ol>
                  <blockquote>Energy independence drives sustainable industrial growth.</blockquote>
                  <img src="https://pib.gov.in/images/electrolyser.png" alt="Electrolyser facility" />
                </article>
                <footer>Copyright Notice</footer>
              </body>
            </html>
        """.trimIndent()

        UrlArticleContentEngine.htmlFetcherOverride = { _ ->
            fetchInvocations++
            Result.success(sampleHtml)
        }
        EducationalTranslationEngine.remoteSegmentTranslatorOverride = { segment, targetLang ->
            translationInvocations++
            val translated = when (targetLang) {
                "te" -> when {
                    segment.contains("Hydrogen", ignoreCase = true) -> "జాతీయ గ్రీన్ హైడ్రోజన్ మిషన్"
                    segment.contains("Clean hydrogen", ignoreCase = true) -> "భారతదేశ స్వచ్ఛ ఇంధన ప్రణాళిక."
                    segment.contains("Policy Objectives", ignoreCase = true) -> "విధాన లక్ష్యాలు"
                    segment.contains("Key Targets", ignoreCase = true) -> "ప్రధాన లక్ష్యాలు"
                    segment.contains("Five million", ignoreCase = true) -> "2030 నాటికి ఐదు మిలియన్ మెట్రిక్ టన్నుల సామర్థ్యం"
                    segment.contains("Dedicated export", ignoreCase = true) -> "తీరప్రాంత రాష్ట్రాలలో ప్రత్యేక ఎగుమతి కారిడార్లు"
                    segment.contains("Phase one", ignoreCase = true) -> "మొదటి దశ పైలట్ ఎలక్ట్రోలైజర్ ఏర్పాటు"
                    segment.contains("Phase two", ignoreCase = true) -> "రెండవ దశ వాణిజ్య విస్తరణ"
                    segment.contains("Energy independence", ignoreCase = true) -> "ఇంధన స్వాతంత్ర్యం స్థిరమైన పారిశ్రామిక వృద్ధికి దోహదం చేస్తుంది."
                    else -> "గ్రీన్ హైడ్రోజన్ ఉత్పత్తిలో భారతదేశం ప్రపంచ కేంద్రంగా నిలవాలని లక్ష్యంగా పెట్టుకుంది."
                }
                else -> segment
            }
            Result.success(translated)
        }

        val initialUrlDoc = WebUrlContentModel(
            id = "test_url_hydrogen",
            appId = "APPSC_GROUP_2",
            subjectId = "SCI",
            unitId = "U1",
            topicId = "T1",
            title = "National Green Hydrogen Mission",
            url = "https://pib.gov.in/green-hydrogen",
            normalizedUrl = "https://pib.gov.in/green-hydrogen",
            sourceHost = "pib.gov.in",
            isPublished = true
        )
        SampleData.webUrlContentsState.add(0, initialUrlDoc)

        // Even if legacy 'ur' is passed, the 2-language policy strips 'ur' completely
        val (preparedDoc, firstOutcome) = UrlArticleContentEngine.fetchAndPrepareTranslationsForWebUrl(
            context = context,
            urlModel = initialUrlDoc,
            targetLanguageCodes = listOf("en", "te", "ur"),
            isUniversalCa = false
        )

        assertNull(firstOutcome.fetchError)
        assertEquals(1, fetchInvocations)
        assertTrue(preparedDoc.content.contains("## Policy Objectives"))
        assertTrue(preparedDoc.content.contains("### Key Targets"))
        assertTrue(preparedDoc.content.contains("- Five million metric tonnes"))
        assertTrue(preparedDoc.content.contains("1. Phase one pilot electrolyser deployment"))
        assertTrue(preparedDoc.content.contains("[official guidelines](https://mnre.gov.in/hydrogen)"))
        assertTrue(preparedDoc.content.contains("> Energy independence drives"))
        assertTrue(preparedDoc.content.contains("![Electrolyser facility](https://pib.gov.in/images/electrolyser.png)"))
        assertFalse(preparedDoc.content.contains("Skip navigation menu"))
        assertFalse(preparedDoc.content.contains("Copyright Notice"))
        assertTrue(preparedDoc.articleImages.contains("https://pib.gov.in/images/hydrogen-hero.jpg"))
        assertEquals(TranslationWorkflowStatus.PENDING, preparedDoc.resolvedTranslationStatus("te"))
        assertFalse("Retired Urdu must never be prepared", preparedDoc.localizedTitles.containsKey("ur"))
        assertTrue(preparedDoc.localizedContents["te"].orEmpty().contains("https://pib.gov.in/images/electrolyser.png"))

        // Second call hits cache with zero extra network/translator invocations
        val transCountAfterFirst = translationInvocations
        val (_, secondOutcome) = UrlArticleContentEngine.fetchAndPrepareTranslationsForWebUrl(
            context = context,
            urlModel = preparedDoc,
            targetLanguageCodes = listOf("en", "te"),
            isUniversalCa = false
        )
        assertEquals(1, fetchInvocations)
        assertEquals(transCountAfterFirst, translationInvocations)
        assertEquals(1, secondOutcome.reusedFromCacheCount)
    }

    @Test
    fun adminApprovalRejectReEditAndReapproveLifecycleEnforcedStrictly() {
        val urlDoc = WebUrlContentModel(
            id = "test_url_lifecycle",
            appId = "APPSC_GROUP_2",
            subjectId = "ECO",
            title = "Fiscal Deficit Report",
            summary = "Summary of annual budget fiscal path.",
            content = "## Highlights\n- Fiscal target narrowed to 4.5 percent.",
            url = "https://finmin.nic.in/fiscal-report",
            normalizedUrl = "https://finmin.nic.in/fiscal-report",
            isPublished = true,
            localizedTitles = mapOf(
                "en" to "Fiscal Deficit Report",
                "te" to "ద్రవ్య లోటు నివేదిక",
                "hi" to "राजकोषीय घाटा रिपोर्ट"
            ),
            localizedSummaries = mapOf(
                "en" to "Summary of annual budget fiscal path.",
                "te" to "వార్షిక బడ్జెట్ ఆర్థిక మార్గం సారాంశం.",
                "hi" to "वार्षिक बजट राजकोषीय पथ का सारांश।"
            ),
            localizedContents = mapOf(
                "en" to "## Highlights\n- Fiscal target narrowed to 4.5 percent.",
                "te" to "## ముఖ్యాంశాలు\n- ద్రవ్య లక్ష్యం 4.5 శాతానికి తగ్గించబడింది.",
                "hi" to "## मुख्य बिंदु\n- राजकोषीय लक्ष्य 4.5 प्रतिशत तक सीमित किया गया।"
            ),
            approvedLanguages = mapOf("en" to true, "te" to false, "hi" to false),
            translationStatuses = mapOf("en" to "APPROVED", "te" to "PENDING", "hi" to "PENDING")
        )
        SampleData.webUrlContentsState.add(0, urlDoc)

        // Unapproved Telugu/Hindi must NEVER be returned to students
        assertEquals("en", urlDoc.resolveStudentLanguageCode("te", "APPSC_GROUP_2"))
        assertEquals("en", urlDoc.resolveStudentLanguageCode("hi", "SSC_MTS"))

        // Approve Telugu
        val (afterTeApprove, teValidation) = UrlArticleContentEngine.verifyAndApproveWebUrlTranslation(
            context = context,
            urlModel = urlDoc,
            languageCode = "te"
        )
        assertTrue(teValidation.isValid)
        assertEquals("te", afterTeApprove.resolveStudentLanguageCode("te", "APPSC_GROUP_2"))
        assertEquals("en", afterTeApprove.resolveStudentLanguageCode("hi", "SSC_MTS"))

        // Reject Hindi with review note
        val afterHiReject = UrlArticleContentEngine.rejectWebUrlTranslation(
            context = context,
            urlModel = afterTeApprove,
            languageCode = "hi",
            rejectionNote = "Improve terminology in heading."
        )
        assertEquals(TranslationWorkflowStatus.REJECTED, afterHiReject.resolvedTranslationStatus("hi"))
        assertEquals("en", afterHiReject.resolveStudentLanguageCode("hi", "SSC_MTS"))

        // Re-edit Telugu resets approval back to PENDING until reapproved
        val afterTeEdit = UrlArticleContentEngine.saveManualTranslationEditForWebUrl(
            context = context,
            urlModel = afterHiReject,
            languageCode = "te",
            title = "సవరించిన ద్రవ్య లోటు నివేదిక",
            summary = "నవీకరించిన సారాంశం.",
            content = "## ముఖ్యాంశాలు\n- లక్ష్యం 4.5 శాతం."
        )
        assertEquals(TranslationWorkflowStatus.PENDING, afterTeEdit.resolvedTranslationStatus("te"))
        assertEquals("en", afterTeEdit.resolveStudentLanguageCode("te", "APPSC_GROUP_2"))

        // Re-approve Telugu & approve Hindi
        val (reapprovedTe, teReCheck) = UrlArticleContentEngine.verifyAndApproveWebUrlTranslation(
            context = context,
            urlModel = afterTeEdit,
            languageCode = "te"
        )
        assertTrue(teReCheck.isValid)
        val (finalApproved, hiCheck) = UrlArticleContentEngine.verifyAndApproveWebUrlTranslation(
            context = context,
            urlModel = reapprovedTe,
            languageCode = "hi",
            editedTitle = "संशोधित राजकोषीय घाटा रिपोर्ट"
        )
        assertTrue(hiCheck.isValid)
        assertEquals("te", finalApproved.resolveStudentLanguageCode("te", "APPSC_GROUP_2"))
        assertEquals("hi", finalApproved.resolveStudentLanguageCode("hi", "SSC_MTS"))
        assertEquals("సవరించిన ద్రవ్య లోటు నివేదిక", finalApproved.resolveLocalizedTitle("te"))
        assertEquals("संशोधित राजकोषीय घाटा रिपोर्ट", finalApproved.resolveLocalizedTitle("hi"))
    }

    @Test
    fun visibilityControlsIsolateAppsAndEnforceTwoLanguageStateAndCentralPolicies() {
        // State exam enforces strictly English + State's Mother Tongue (2 languages max)
        MultilingualExamManager.upsertUnifiedExam(
            context = context,
            exam = UnifiedExamConfig(
                examId = "CUSTOM_STATE_KARNATAKA",
                name = "KPSC KAS",
                shortName = "KPSC",
                category = "Karnataka",
                stateName = "Karnataka",
                examType = ExamType.STATE,
                supportedLanguages = listOf("en", "kn", "ur"),
                defaultLanguage = "en"
            )
        )
        val stateLangs = MultilingualExamManager.getReaderLanguagesForExam("CUSTOM_STATE_KARNATAKA", respectStudentVisibility = false)
        assertEquals(listOf("en", "kn"), stateLangs.map { it.code })

        // Central exam enforces strictly English + Hindi
        val centralLangs = MultilingualExamManager.getReaderLanguagesForExam("SSC_MTS", respectStudentVisibility = false)
        assertEquals(listOf("en", "hi"), centralLangs.map { it.code })

        val caUrl1 = WebUrlContentModel(
            id = "test_ca_url_1",
            appId = "ALL",
            title = "Monetary Policy Highlights",
            url = "https://rbi.org.in/policy",
            isPublished = true,
            localizedTitles = mapOf(
                "en" to "Monetary Policy Highlights",
                "te" to "ద్రవ్య విధాన ముఖ్యాంశాలు",
                "kn" to "ಹಣಕಾಸು ನೀತಿ ಮುಖ್ಯಾಂಶಗಳು",
                "hi" to "मौद्रिक नीति की मुख्य बातें"
            ),
            approvedLanguages = mapOf("en" to true, "te" to true, "kn" to true, "hi" to true),
            translationStatuses = mapOf("en" to "APPROVED", "te" to "APPROVED", "kn" to "APPROVED", "hi" to "APPROVED")
        )
        val caUrl2 = caUrl1.copy(id = "test_ca_url_2", title = "Trade Pact Update")
        UniversalCurrentAffairsManager.currentAffairsWebUrlsState.add(0, caUrl1)
        UniversalCurrentAffairsManager.currentAffairsWebUrlsState.add(0, caUrl2)

        // Hide translations strictly for app "APPSC_GROUP_2" on caUrl1 only
        val hiddenForAppsc = UrlArticleContentEngine.setWebUrlTranslationVisibility(
            context = context,
            urlModel = caUrl1,
            translationHidden = false,
            hiddenAppIds = listOf("APPSC_GROUP_2"),
            isUniversalCa = true
        )
        assertFalse(hiddenForAppsc.isTranslationVisibleToStudent("APPSC_GROUP_2"))
        assertTrue(hiddenForAppsc.isTranslationVisibleToStudent("TSPSC_GROUP_2"))
        assertTrue(hiddenForAppsc.isTranslationVisibleToStudent("CUSTOM_STATE_KARNATAKA"))
        assertTrue(caUrl2.isTranslationVisibleToStudent("APPSC_GROUP_2"))
        assertEquals("en", hiddenForAppsc.resolveStudentLanguageCode("te", "APPSC_GROUP_2"))
        assertEquals("te", hiddenForAppsc.resolveStudentLanguageCode("te", "TSPSC_GROUP_2"))
        assertEquals("kn", hiddenForAppsc.resolveStudentLanguageCode("kn", "CUSTOM_STATE_KARNATAKA"))

        // Global hide on caUrl2 hides translations for every exam app without touching caUrl1's global flag
        val hiddenGlobally = UrlArticleContentEngine.setWebUrlTranslationVisibility(
            context = context,
            urlModel = caUrl2,
            translationHidden = true,
            isUniversalCa = true
        )
        assertFalse(hiddenGlobally.isTranslationVisibleToStudent("TSPSC_GROUP_2"))
        assertTrue(hiddenForAppsc.isTranslationVisibleToStudent("TSPSC_GROUP_2"))
    }

    @Test
    fun composeWebUrlReaderSwitchesTwoLanguagesAndNeverExposesUrdu() {
        val urlDoc = WebUrlContentModel(
            id = "test_url_compose_reader",
            appId = "APPSC_GROUP_2",
            subjectId = "POL",
            title = "Parliamentary Committees",
            summary = "Oversight mechanisms in Indian democracy.",
            content = "## Standing Committees\n- Public Accounts Committee reviews CAG reports.\n\n> Parliamentary scrutiny strengthens accountability.",
            url = "https://sansad.in/committees",
            normalizedUrl = "https://sansad.in/committees",
            sourceHost = "sansad.in",
            isPublished = true,
            localizedTitles = mapOf(
                "en" to "Parliamentary Committees",
                "te" to "పార్లమెంటరీ కమిటీలు",
                "ur" to "پارلیمانی کمیٹیاں"
            ),
            localizedSummaries = mapOf(
                "en" to "Oversight mechanisms in Indian democracy.",
                "te" to "భారత ప్రజాస్వామ్యంలో పర్యవేక్షణ యంత్రాంగాలు.",
                "ur" to "بھارتی جمہوریت میں نگرانی کا نظام۔"
            ),
            localizedContents = mapOf(
                "en" to "## Standing Committees\n- Public Accounts Committee reviews CAG reports.\n\n> Parliamentary scrutiny strengthens accountability.",
                "te" to "## స్థాయీ కమిటీలు\n- పబ్లిక్ అకౌంట్స్ కమిటీ కాగ్ నివేదికలను సమీక్షిస్తుంది.",
                "ur" to "## قائمہ کمیٹیاں\n- پبلک اکاؤنٹس کمیٹی سی اے جی کی رپورٹس کا جائزہ لیتی ہے۔"
            ),
            approvedLanguages = mapOf("en" to true, "te" to true, "ur" to true),
            translationStatuses = mapOf("en" to "APPROVED", "te" to "APPROVED", "ur" to "APPROVED")
        )
        SampleData.webUrlContentsState.add(0, urlDoc)

        composeTestRule.setContent {
            WebUrlArticleReaderScreen(
                urlDocId = urlDoc.id,
                isUniversalCa = false,
                levelLabel = "TOPIC ARTICLE",
                onBack = {},
                onHome = {}
            )
        }

        // English rendered initially with formatted body
        composeTestRule.onNodeWithTag("web_url_reader_title").assertTextEquals("Parliamentary Committees")
        composeTestRule.onNodeWithText("Standing Committees").assertIsDisplayed()
        // Retired Urdu chip must NEVER appear
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("lang_switch_ur")).fetchSemanticsNodes().size)
        // Approved Telugu chip IS displayed and switches cleanly
        composeTestRule.onNodeWithTag("lang_switch_te").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("web_url_reader_title")
            .assertIsDisplayed()
            .assertTextEquals("పార్లమెంటరీ కమిటీలు")
        composeTestRule.onNodeWithText("స్థాయీ కమిటీలు").assertIsDisplayed()

        // Admin hides translations for this article -> switcher disappears & reverts to English
        UrlArticleContentEngine.setWebUrlTranslationVisibility(
            context = context,
            urlModel = urlDoc,
            translationHidden = true,
            isUniversalCa = false
        )
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("web_url_language_switcher")).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("web_url_reader_title").assertTextEquals("Parliamentary Committees")
    }
}
