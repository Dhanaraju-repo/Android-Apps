package com.example.util

import com.example.model.LocalizedQuestionContent
import com.example.model.TranslationWorkflowStatus
import com.example.model.normalizeTranslationLanguageCode
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class TranslationValidationResult(
    val isValid: Boolean,
    val errorMessage: String = ""
)

data class TranslationOutcome(
    val translatedText: String,
    val status: TranslationWorkflowStatus,
    val errorMessage: String = ""
) {
    val isSuccess: Boolean
        get() = status != TranslationWorkflowStatus.FAILED && translatedText.isNotBlank()
}

data class ArticleTranslationOutcome(
    val title: String,
    val summary: String,
    val content: String,
    val keyPoints: List<String>,
    val status: TranslationWorkflowStatus,
    val errorMessage: String = ""
) {
    val isSuccess: Boolean
        get() = status != TranslationWorkflowStatus.FAILED && title.isNotBlank()
}

/**
 * High-quality educational translation engine for Indian competitive exams.
 * - Supports chunked long-content translation preserving paragraphs, headings, quotes, and bullets.
 * - Strictly validates Urdu output to guarantee native Arabic/Nastaliq Urdu script and reject
 *   Hindi (Devanagari), Roman Urdu, empty strings, truncation, or untranslated English.
 */
object EducationalTranslationEngine {

    // Test hook allowing deterministic verification of chunking, formatting preservation,
    // failure/retry handling, and script validation without requiring live internet.
    @Volatile
    internal var remoteSegmentTranslatorOverride: (suspend (text: String, targetLangCode: String) -> Result<String>)? = null

    private const val MAX_CHUNK_CHARS = 700
    private val MARKDOWN_LINE_REGEX = Regex("^((?:#{1,6}\\s+|>\\s+|[-*•]\\s+|\\d+[.)]\\s+))(.*)$")
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?۔؟])\\s+")

    // Common examination question patterns in Telugu
    private val teluguQuestionPhrases = listOf(
        Regex("(?i)^Which of the following is correct\\??") to "కింది వాటిలో ఏది సరైనది?",
        Regex("(?i)^Which of the following statements is correct\\??") to "కింది ప్రకటనలలో ఏది సరైనది?",
        Regex("(?i)^Which of the following statements is not correct\\??") to "కింది ప్రకటనలలో ఏది సరైనది కాదు?",
        Regex("(?i)^Which of the following is not correct\\??") to "కింది వాటిలో ఏది సరైనది కాదు?",
        Regex("(?i)^Consider the following statements:?") to "కింది ప్రకటనలను పరిశీలించండి:",
        Regex("(?i)^Who among the following was the founder of\\s+") to "కింది వారిలో ఎవరు స్థాపకుడు: ",
        Regex("(?i)^Who among the following was\\s+") to "కింది వారిలో ఎవరు ",
        Regex("(?i)^Who was the first\\s+") to "మొదటి వ్యక్తి ఎవరు: ",
        Regex("(?i)^Who is the current\\s+") to "ప్రస్తుతం ఎవరు: ",
        Regex("(?i)^Who appoints the\\s+") to "ఎవరిని నియమిస్తారు: ",
        Regex("(?i)^When did the Constitution of India come into force\\??") to "భారత రాజ్యాంగం ఎప్పుడు అమలులోకి వచ్చింది?",
        Regex("(?i)^When was (.+) established\\??") to "$1 ఎప్పుడు స్థాపించబడింది?",
        Regex("(?i)^Where is the headquarters of (.+) located\\??") to "$1 ప్రధాన కార్యాలయం ఎక్కడ ఉంది?",
        Regex("(?i)^What is the capital of (.+)\\??") to "$1 రాజధాని ఏది?",
        Regex("(?i)^In which year (.+)\\??") to "ఏ సంవత్సరంలో $1?",
        Regex("(?i)^Which Article of the Constitution of India deals with\\s+") to "భారత రాజ్యాంగంలోని ఏ అధికరణం దీనికి సంబంధించింది: ",
        Regex("(?i)^Which Article of the Indian Constitution deals with\\s+") to "భారత రాజ్యాంగంలోని ఏ అధికరణం దీనికి సంబంధించింది: ",
        Regex("(?i)^The Tropic of Cancer passes through how many states in India\\??") to "భారతదేశంలో కర్కటరేఖ ఎన్ని రాష్ట్రాల గుండా వెళుతుంది?",
        Regex("(?i)^Which river is known as (.+)\\??") to "ఏ నదిని $1 అని పిలుస్తారు?"
    )

    // Common examination question patterns in Hindi
    private val hindiQuestionPhrases = listOf(
        Regex("(?i)^Which of the following is correct\\??") to "निम्नलिखित में से कौन सा सही है?",
        Regex("(?i)^Which of the following statements is correct\\??") to "निम्नलिखित कथनों में से कौन सा सही है?",
        Regex("(?i)^Which of the following statements is not correct\\??") to "निम्नलिखित कथनों में से कौन सा सही नहीं है?",
        Regex("(?i)^Which of the following is not correct\\??") to "निम्नलिखित में से कौन सा सही नहीं है?",
        Regex("(?i)^Consider the following statements:?") to "निम्नलिखित कथनों पर विचार कीजिए:",
        Regex("(?i)^Who among the following was the founder of\\s+") to "निम्नलिखित में से कौन संस्थापक थे: ",
        Regex("(?i)^Who among the following was\\s+") to "निम्नलिखित में से कौन ",
        Regex("(?i)^Who was the first\\s+") to "प्रथम कौन थे: ",
        Regex("(?i)^Who is the current\\s+") to "वर्तमान में कौन हैं: ",
        Regex("(?i)^Who appoints the\\s+") to "किसके द्वारा नियुक्त किया जाता है: ",
        Regex("(?i)^When did the Constitution of India come into force\\??") to "भारत का संविधान कब लागू हुआ था?",
        Regex("(?i)^When was (.+) established\\??") to "$1 की स्थापना कब हुई थी?",
        Regex("(?i)^Where is the headquarters of (.+) located\\??") to "$1 का मुख्यालय कहाँ स्थित है?",
        Regex("(?i)^What is the capital of (.+)\\??") to "$1 की राजधानी क्या है?",
        Regex("(?i)^In which year (.+)\\??") to "किस वर्ष में $1?",
        Regex("(?i)^Which Article of the Constitution of India deals with\\s+") to "भारतीय संविधान का कौन सा अनुच्छेद इससे संबंधित है: ",
        Regex("(?i)^Which Article of the Indian Constitution deals with\\s+") to "भारतीय संविधान का कौन सा अनुच्छेद इससे संबंधित है: "
    )

    // Common examination question patterns in Urdu
    private val urduQuestionPhrases = listOf(
        Regex("(?i)^Which of the following is correct\\??") to "مندرجہ ذیل میں سے کون سا درست ہے؟",
        Regex("(?i)^Which of the following statements is correct\\??") to "مندرجہ ذیل بیانات میں سے کون سا درست ہے؟",
        Regex("(?i)^Which of the following statements is not correct\\??") to "مندرجہ ذیل بیانات میں سے کون سا درست نہیں ہے؟",
        Regex("(?i)^Which of the following is not correct\\??") to "مندرجہ ذیل میں سے کون سا درست نہیں ہے؟",
        Regex("(?i)^Consider the following statements:?") to "مندرجہ ذیل بیانات پر غور کریں:",
        Regex("(?i)^Who among the following was the founder of\\s+") to "مندرجہ ذیل میں سے کون بانی تھے: ",
        Regex("(?i)^Who among the following was\\s+") to "مندرجہ ذیل میں سے کون ",
        Regex("(?i)^Who was the first\\s+") to "پہلا کون تھا: ",
        Regex("(?i)^Who is the current\\s+") to "موجودہ کون ہیں: ",
        Regex("(?i)^Who appoints the\\s+") to "کس کے ذریعے تقرری کی جاتی ہے: ",
        Regex("(?i)^When did the Constitution of India come into force\\??") to "بھارت کا آئین کب نافذ ہوا؟",
        Regex("(?i)^When was (.+) established\\??") to "$1 کب قائم ہوا؟",
        Regex("(?i)^Where is the headquarters of (.+) located\\??") to "$1 کا صدر دفتر کہاں واقع ہے؟",
        Regex("(?i)^What is the capital of (.+)\\??") to "$1 کا دارالحکومت کیا ہے؟",
        Regex("(?i)^In which year (.+)\\??") to "کس سال میں $1؟",
        Regex("(?i)^Which Article of the Constitution of India deals with\\s+") to "بھارتی آئین کا کون سا آرٹیکل اس سے متعلق ہے: ",
        Regex("(?i)^Which Article of the Indian Constitution deals with\\s+") to "بھارتی آئین کا کون سا آرٹیکل اس سے متعلق ہے: "
    )

    // Standard MCQ Option Translations
    private val teluguOptionGlossary = mapOf(
        "All of the above" to "పైవన్నీ",
        "None of the above" to "పైవేవీ కావు",
        "Both 1 and 2" to "1 మరియు 2 రెండూ",
        "Neither 1 nor 2" to "1 మరియు 2 రెండూ కావు",
        "Only 1" to "1 మాత్రమే",
        "Only 2" to "2 మాత్రమే",
        "1, 2 and 3" to "1, 2 మరియు 3",
        "Only 1 and 3" to "1 మరియు 3 మాత్రమే",
        "Only 2 and 3" to "2 మరియు 3 మాత్రమే",
        "Yes" to "అవును",
        "No" to "కాదు",
        "True" to "నిజం",
        "False" to "తప్పు",
        "New Delhi" to "న్యూఢిల్లీ",
        "Hyderabad" to "హైదరాబాద్",
        "Amaravati" to "అమరావతి",
        "Visakhapatnam" to "విశాఖపట్నం",
        "Mumbai" to "ముంబై",
        "Kolkata" to "కోల్‌కతా",
        "Chennai" to "చెన్నై",
        "Bengaluru" to "బెంగళూరు",
        "Article 14" to "అధికరణం 14",
        "Article 19" to "అధికరణం 19",
        "Article 21" to "అధికరణం 21",
        "Article 32" to "అధికరణం 32",
        "Article 370" to "అధికరణం 370",
        "President" to "రాష్ట్రపతి",
        "Prime Minister" to "ప్రధానమంత్రి",
        "Governor" to "గవర్నర్",
        "Chief Minister" to "ముఖ్యమంత్రి",
        "Supreme Court" to "సుప్రీంకోర్టు",
        "High Court" to "హైకోర్టు",
        "Parliament" to "పార్లమెంటు",
        "Lok Sabha" to "లోక్‌సభ",
        "Rajya Sabha" to "రాజ్యసభ"
    )

    private val hindiOptionGlossary = mapOf(
        "All of the above" to "उपरोक्त सभी",
        "None of the above" to "उपरोक्त में से कोई नहीं",
        "Both 1 and 2" to "1 और 2 दोनों",
        "Neither 1 nor 2" to "न तो 1 और न ही 2",
        "Only 1" to "केवल 1",
        "Only 2" to "केवल 2",
        "1, 2 and 3" to "1, 2 और 3",
        "Only 1 and 3" to "केवल 1 और 3",
        "Only 2 and 3" to "केवल 2 और 3",
        "Yes" to "हाँ",
        "No" to "नहीं",
        "True" to "सत्य",
        "False" to "असत्य",
        "New Delhi" to "नई दिल्ली",
        "Article 14" to "अनुच्छेद 14",
        "Article 19" to "अनुच्छेद 19",
        "Article 21" to "अनुच्छेद 21",
        "Article 32" to "अनुच्छेद 32",
        "President" to "राष्ट्रपति",
        "Prime Minister" to "प्रधानमंत्री",
        "Governor" to "राज्यपाल",
        "Chief Minister" to "मुख्यमंत्री",
        "Supreme Court" to "सर्वोच्च न्यायालय",
        "High Court" to "उच्च न्यायालय",
        "Parliament" to "संसद",
        "Lok Sabha" to "लोकसभा",
        "Rajya Sabha" to "राज्यसभा"
    )

    private val urduOptionGlossary = mapOf(
        "All of the above" to "مندرجہ بالا تمام",
        "None of the above" to "مندرجہ بالا میں سے کوئی نہیں",
        "Both 1 and 2" to "1 اور 2 دونوں",
        "Neither 1 nor 2" to "نہ 1 اور نہ 2",
        "Only 1" to "صرف 1",
        "Only 2" to "صرف 2",
        "1, 2 and 3" to "1، 2 اور 3",
        "Only 1 and 3" to "صرف 1 اور 3",
        "Only 2 and 3" to "صرف 2 اور 3",
        "Yes" to "ہاں",
        "No" to "نہیں",
        "True" to "صحیح",
        "False" to "غلط",
        "New Delhi" to "نئی دہلی",
        "Hyderabad" to "حیدرآباد",
        "Mumbai" to "ممبئی",
        "Chennai" to "چنئی",
        "Kolkata" to "کولکتہ",
        "Bengaluru" to "بنگلورو",
        "President" to "صدر",
        "Prime Minister" to "وزیر اعظم",
        "Governor" to "گورنر",
        "Chief Minister" to "وزیر اعلیٰ",
        "Supreme Court" to "سپریم کورٹ",
        "High Court" to "ہائی کورٹ",
        "Parliament" to "پارلیمنٹ",
        "Lok Sabha" to "لوک سبھا",
        "Rajya Sabha" to "راجیہ سبھا"
    )

    private val regionalCommonOptionGlossaries: Map<String, Map<String, String>> = mapOf(
        "ta" to mapOf("All of the above" to "மேற்கண்ட அனைத்தும்", "None of the above" to "மேற்கண்ட எதுவும் இல்லை", "Yes" to "ஆம்", "No" to "இல்லை"),
        "kn" to mapOf("All of the above" to "ಮೇಲಿನ ಎಲ್ಲವೂ", "None of the above" to "ಮೇಲಿನ ಯಾವುದೂ ಅಲ್ಲ", "Yes" to "ಹೌದು", "No" to "ಇಲ್ಲ"),
        "ml" to mapOf("All of the above" to "മുകളിലുള്ളവയെല്ലാം", "None of the above" to "മുകളിലുള്ളവയൊന്നുമല്ല", "Yes" to "അതെ", "No" to "അല്ല"),
        "mr" to mapOf("All of the above" to "वरील सर्व", "None of the above" to "वरीलपैकी काहीही नाही", "Yes" to "होय", "No" to "नाही"),
        "bn" to mapOf("All of the above" to "উপরের সবগুলো", "None of the above" to "উপরের কোনোটিই নয়", "Yes" to "হ্যাঁ", "No" to "না"),
        "gu" to mapOf("All of the above" to "ઉપરના બધા", "None of the above" to "ઉપરમાંથી કોઈ નહીં", "Yes" to "હા", "No" to "ના"),
        "or" to mapOf("All of the above" to "ଉପରୋକ୍ତ ସମସ୍ତ", "None of the above" to "ଉପରୋକ୍ତ ମଧ୍ୟରୁ କେହି ନୁହଁନ୍ତି", "Yes" to "ହଁ", "No" to "ନା"),
        "pa" to mapOf("All of the above" to "ਉਪਰੋਕਤ ਸਾਰੇ", "None of the above" to "ਉਪਰੋਕਤ ਵਿੱਚੋਂ ਕੋਈ ਨਹੀਂ", "Yes" to "ਹਾਂ", "No" to "ਨਹੀਂ"),
        "as" to mapOf("All of the above" to "ওপৰৰ সকলোবোৰ", "None of the above" to "ওপৰৰ কোনো এটাও নহয়", "Yes" to "হয়", "No" to "নহয়")
    )

    // Key Subject Terminology in Telugu
    private val teluguVocab = mapOf(
        "constitution" to "రాజ్యాంగం",
        "constitution of india" to "భారత రాజ్యాంగం",
        "fundamental rights" to "ప్రాథమిక హక్కులు",
        "fundamental duties" to "ప్రాథమిక విధులు",
        "directive principles" to "ఆదేశిక సూత్రాలు",
        "parliament" to "పార్లమెంట్",
        "president" to "రాష్ట్రపతి",
        "prime minister" to "ప్రధానమంత్రి",
        "governor" to "గవర్నర్",
        "chief minister" to "ముఖ్యమంత్రి",
        "supreme court" to "సుప్రీంకోర్టు",
        "high court" to "హైకోర్టు",
        "article" to "అధికరణం",
        "amendment" to "సవరణ",
        "judiciary" to "న్యాయవ్యవస్థ",
        "executive" to "కార్యనిర్వాహక వర్గం",
        "legislature" to "శాసనసభ",
        "monsoon" to "రుతుపవనాలు",
        "tropic of cancer" to "కర్కటరేఖ",
        "capital" to "రాజధాని",
        "headquarters" to "ప్రధాన కార్యాలయం",
        "river" to "నది",
        "states" to "రాష్ట్రాలు",
        "district" to "జిల్లా",
        "andhra pradesh" to "ఆంధ్రప్రదేశ్",
        "telangana" to "తెలంగాణ",
        "india" to "భారతదేశం",
        "freedom" to "స్వేచ్ఛ",
        "equality" to "సమానత్వం",
        "democracy" to "ప్రజాస్వామ్యం",
        "republic" to "గణతంత్రం",
        "sovereign" to "సార్వభౌమ",
        "secular" to "లౌకిక",
        "socialist" to "సోషలిస్ట్",
        "election commission" to "ఎన్నికల సంఘం",
        "panchayat raj" to "పంచాయతీ రాజ్"
    )

    // Key Subject Terminology in Hindi
    private val hindiVocab = mapOf(
        "constitution" to "संविधान",
        "constitution of india" to "भारत का संविधान",
        "fundamental rights" to "मौलिक अधिकार",
        "fundamental duties" to "मौलिक कर्तव्य",
        "directive principles" to "नीति निर्देशक तत्व",
        "parliament" to "संसद",
        "president" to "राष्ट्रपति",
        "prime minister" to "प्रधानमंत्री",
        "governor" to "राज्यपाल",
        "chief minister" to "मुख्यमंत्री",
        "supreme court" to "सर्वोच्च न्यायालय",
        "high court" to "उच्च न्यायालय",
        "article" to "अनुच्छेद",
        "amendment" to "संशोधन",
        "judiciary" to "न्यायपालिका",
        "executive" to "कार्यपालिका",
        "legislature" to "विधायिका",
        "monsoon" to "मानसून",
        "tropic of cancer" to "कर्क रेखा",
        "capital" to "राजधानी",
        "headquarters" to "मुख्यालय",
        "river" to "नदी",
        "states" to "राज्य",
        "district" to "जिला",
        "india" to "भारत",
        "freedom" to "स्वतंत्रता",
        "equality" to "समानता",
        "democracy" to "लोकतंत्र",
        "republic" to "गणतंत्र",
        "election commission" to "चुनाव आयोग",
        "panchayat raj" to "पंचायती राज"
    )

    private val urduVocab = mapOf(
        "constitution" to "آئین",
        "constitution of india" to "بھارت کا آئین",
        "fundamental rights" to "بنیادی حقوق",
        "fundamental duties" to "بنیادی فرائض",
        "directive principles" to "رہنما اصول",
        "parliament" to "پارلیمنٹ",
        "president" to "صدر",
        "prime minister" to "وزیر اعظم",
        "governor" to "گورنر",
        "chief minister" to "وزیر اعلیٰ",
        "supreme court" to "سپریم کورٹ",
        "high court" to "ہائی کورٹ",
        "article" to "آرٹیکل",
        "amendment" to "ترمیم",
        "judiciary" to "عدلیہ",
        "executive" to "انتظامیہ",
        "legislature" to "مقننہ",
        "capital" to "دارالحکومت",
        "headquarters" to "صدر دفتر",
        "river" to "دریا",
        "states" to "ریاستیں",
        "district" to "ضلع",
        "india" to "بھارت",
        "freedom" to "آزادی",
        "equality" to "مساوات",
        "democracy" to "جمہوریت",
        "republic" to "جمہوریہ",
        "election commission" to "الیکشن کمیشن",
        "panchayat raj" to "پنچایتی راج"
    )

    // =========================================================================
    // URDU SCRIPT & QUALITY VALIDATION
    // =========================================================================

    fun isArabicUrduChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x0600..0x06FF ||
            code in 0x0750..0x077F ||
            code in 0x08A0..0x08FF ||
            code in 0xFB50..0xFDFF ||
            code in 0xFE70..0xFEFF
    }

    fun isDevanagariChar(ch: Char): Boolean = ch.code in 0x0900..0x097F

    fun containsUrduArabicScript(text: String): Boolean = text.any { isArabicUrduChar(it) }

    fun containsDevanagariHindi(text: String): Boolean = text.any { isDevanagariChar(it) }

    fun validateTranslationOutput(
        targetLanguageCode: String,
        translatedText: String,
        sourceText: String = ""
    ): TranslationValidationResult {
        val normLang = normalizeTranslationLanguageCode(targetLanguageCode)
        val clean = translatedText.trim()
        val cleanSource = sourceText.trim()

        if (clean.isBlank()) {
            return TranslationValidationResult(
                isValid = false,
                errorMessage = "Translation output is empty."
            )
        }

        if (normLang == "en") {
            return TranslationValidationResult(isValid = true)
        }

        if (normLang == "ur") {
            if (containsDevanagariHindi(clean)) {
                return TranslationValidationResult(
                    isValid = false,
                    errorMessage = "Invalid Urdu output: Hindi (Devanagari) characters detected instead of native Urdu script."
                )
            }
            val sourceHasLatinWords = cleanSource.any { it in 'A'..'Z' || it in 'a'..'z' }
            val urduCharCount = clean.count { isArabicUrduChar(it) }
            val latinCharCount = clean.count { it in 'A'..'Z' || it in 'a'..'z' }

            if ((cleanSource.isBlank() || sourceHasLatinWords) && urduCharCount == 0) {
                return TranslationValidationResult(
                    isValid = false,
                    errorMessage = "Invalid Urdu output: native Urdu (Arabic/Nastaliq) script is required; Roman Urdu or untranslated English is rejected."
                )
            }
            if (cleanSource.length >= 8 && sourceHasLatinWords && clean.equals(cleanSource, ignoreCase = true)) {
                return TranslationValidationResult(
                    isValid = false,
                    errorMessage = "Invalid Urdu output: returned untranslated English text."
                )
            }
            if (latinCharCount > 0 && (urduCharCount + latinCharCount) >= 10) {
                val urduRatio = urduCharCount.toFloat() / (urduCharCount + latinCharCount).toFloat()
                if (urduRatio < 0.35f) {
                    return TranslationValidationResult(
                        isValid = false,
                        errorMessage = "Invalid Urdu output: incomplete translation containing mostly untranslated English or Roman Urdu."
                    )
                }
            }
            if (cleanSource.length >= 120) {
                val minExpectedLength = (cleanSource.length * 0.15).toInt().coerceAtLeast(18)
                if (clean.length < minExpectedLength) {
                    return TranslationValidationResult(
                        isValid = false,
                        errorMessage = "Invalid Urdu output: translation appears truncated or incomplete for long content."
                    )
                }
            }
            return TranslationValidationResult(isValid = true)
        }

        // Generic validation for other regional mother tongues
        if (cleanSource.length >= 16 &&
            cleanSource.any { it in 'A'..'Z' || it in 'a'..'z' } &&
            clean.equals(cleanSource, ignoreCase = true)
        ) {
            return TranslationValidationResult(
                isValid = false,
                errorMessage = "Translation returned untranslated English text."
            )
        }
        return TranslationValidationResult(isValid = true)
    }

    // =========================================================================
    // OFFLINE GLOSSARY & PHRASE TRANSLATION HELPERS
    // =========================================================================

    fun translateQuestion(text: String, targetLanguageCode: String): String {
        val clean = text.trim()
        if (clean.isBlank()) return ""

        when (normalizeTranslationLanguageCode(targetLanguageCode)) {
            "te" -> {
                for ((regex, replacement) in teluguQuestionPhrases) {
                    if (regex.containsMatchIn(clean)) {
                        return applyVocabulary(clean.replace(regex, replacement), teluguVocab)
                    }
                }
                return applyVocabulary(clean, teluguVocab)
            }
            "hi" -> {
                for ((regex, replacement) in hindiQuestionPhrases) {
                    if (regex.containsMatchIn(clean)) {
                        return applyVocabulary(clean.replace(regex, replacement), hindiVocab)
                    }
                }
                return applyVocabulary(clean, hindiVocab)
            }
            "ur" -> {
                for ((regex, replacement) in urduQuestionPhrases) {
                    if (regex.containsMatchIn(clean)) {
                        return applyVocabulary(clean.replace(regex, replacement), urduVocab)
                    }
                }
                return applyVocabulary(clean, urduVocab)
            }
            else -> return clean
        }
    }

    fun translateOption(optionText: String, targetLanguageCode: String): String {
        val clean = optionText.trim()
        if (clean.isBlank()) return ""
        val lang = normalizeTranslationLanguageCode(targetLanguageCode)

        val glossary = when (lang) {
            "te" -> teluguOptionGlossary
            "hi" -> hindiOptionGlossary
            "ur" -> urduOptionGlossary
            else -> regionalCommonOptionGlossaries[lang].orEmpty()
        }

        glossary[clean]?.let { return it }

        for ((k, v) in glossary) {
            if (k.equals(clean, ignoreCase = true)) return v
        }

        val vocab = when (lang) {
            "te" -> teluguVocab
            "hi" -> hindiVocab
            "ur" -> urduVocab
            else -> emptyMap()
        }
        return if (vocab.isNotEmpty()) applyVocabulary(clean, vocab) else clean
    }

    fun translateExplanation(explanationText: String, targetLanguageCode: String): String {
        val clean = explanationText.trim()
        if (clean.isBlank()) return ""
        val lang = normalizeTranslationLanguageCode(targetLanguageCode)

        val vocab = when (lang) {
            "te" -> teluguVocab
            "hi" -> hindiVocab
            "ur" -> urduVocab
            else -> emptyMap()
        }

        val prefix = when (lang) {
            "te" -> "వివరణ: "
            "hi" -> "व्याख्या: "
            "ur" -> "وضاحت: "
            else -> ""
        }

        val stripped = clean.removePrefix("Explanation:").removePrefix("Explanation :").trim()
        return prefix + if (vocab.isNotEmpty()) applyVocabulary(stripped, vocab) else stripped
    }

    private fun applyVocabulary(text: String, vocab: Map<String, String>): String {
        var result = text
        val sorted = vocab.entries.sortedByDescending { it.key.length }
        for ((eng, trans) in sorted) {
            val regex = Regex("(?i)\\b" + Regex.escape(eng) + "\\b")
            result = result.replace(regex, trans)
        }
        return result
    }

    /**
     * Synchronous offline draft generator using educational phrase templates & subject glossary.
     * For Urdu, incomplete/untranslated outputs are NOT treated as valid completed Urdu.
     */
    fun generateDraftContent(
        enContent: LocalizedQuestionContent,
        targetLanguageCode: String
    ): LocalizedQuestionContent {
        val targetLang = normalizeTranslationLanguageCode(targetLanguageCode)
        if (targetLang == "en" || targetLang.isBlank()) return enContent

        val translatedQuestion = translateQuestion(enContent.question, targetLang)
        val translatedOptions = enContent.options.mapValues { (_, optVal) ->
            translateOption(optVal, targetLang)
        }
        val translatedExplanation = translateExplanation(enContent.explanation, targetLang)

        if (targetLang == "ur") {
            val qValidation = validateTranslationOutput("ur", translatedQuestion, enContent.question)
            if (!qValidation.isValid) {
                return LocalizedQuestionContent(
                    question = "",
                    options = emptyMap(),
                    explanation = "",
                    isVerified = false,
                    translationStatus = TranslationWorkflowStatus.FAILED.code,
                    errorMessage = "Online Urdu translation required (${qValidation.errorMessage})",
                    updatedAt = System.currentTimeMillis()
                )
            }
            val cleanOptions = translatedOptions.mapValues { (key, value) ->
                val src = enContent.options[key].orEmpty()
                if (validateTranslationOutput("ur", value, src).isValid) value else ""
            }
            val cleanExplanation = if (enContent.explanation.isBlank() ||
                validateTranslationOutput("ur", translatedExplanation, enContent.explanation).isValid
            ) {
                translatedExplanation
            } else {
                ""
            }
            return LocalizedQuestionContent(
                question = translatedQuestion,
                options = cleanOptions,
                explanation = cleanExplanation,
                isVerified = false,
                translationStatus = TranslationWorkflowStatus.PENDING.code,
                errorMessage = "",
                updatedAt = System.currentTimeMillis()
            )
        }

        return LocalizedQuestionContent(
            question = translatedQuestion.ifBlank { enContent.question },
            options = if (translatedOptions.isNotEmpty()) translatedOptions else enContent.options,
            explanation = translatedExplanation.ifBlank { enContent.explanation },
            isVerified = false,
            translationStatus = TranslationWorkflowStatus.PENDING.code,
            updatedAt = System.currentTimeMillis()
        )
    }

    // =========================================================================
    // CHUNKED LONG-CONTENT TRANSLATION WITH FORMATTING PRESERVATION & RETRIES
    // =========================================================================

    private fun splitSegmentToSafeChunks(segment: String, maxChunkChars: Int = MAX_CHUNK_CHARS): List<String> {
        val clean = segment.trim()
        if (clean.isBlank()) return emptyList()
        if (clean.length <= maxChunkChars) return listOf(clean)

        val chunks = mutableListOf<String>()
        val sentences = clean.split(SENTENCE_SPLIT_REGEX)
        val current = StringBuilder()

        fun flushCurrent() {
            if (current.isNotEmpty()) {
                chunks.add(current.toString().trim())
                current.clear()
            }
        }

        for (sentence in sentences) {
            val piece = sentence.trim()
            if (piece.isBlank()) continue
            if (piece.length > maxChunkChars) {
                flushCurrent()
                // Split extra-long single sentence cleanly by words without truncating
                val words = piece.split(Regex("\\s+"))
                val wordBuf = StringBuilder()
                for (w in words) {
                    if (wordBuf.isNotEmpty() && wordBuf.length + 1 + w.length > maxChunkChars) {
                        chunks.add(wordBuf.toString().trim())
                        wordBuf.clear()
                    }
                    if (wordBuf.isNotEmpty()) wordBuf.append(' ')
                    wordBuf.append(w)
                }
                if (wordBuf.isNotEmpty()) {
                    chunks.add(wordBuf.toString().trim())
                }
            } else {
                if (current.isNotEmpty() && current.length + 1 + piece.length > maxChunkChars) {
                    flushCurrent()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(piece)
            }
        }
        flushCurrent()
        return chunks
    }

    private suspend fun translateSingleSegmentRemote(
        segment: String,
        apiLangCode: String,
        maxRetries: Int = 2
    ): Result<String> {
        val clean = segment.trim()
        if (clean.isBlank()) return Result.success("")
        var lastError: Throwable? = null

        for (attempt in 0..maxRetries) {
            val attemptResult = runCatching {
                val override = remoteSegmentTranslatorOverride
                if (override != null) {
                    override(clean, apiLangCode).getOrThrow()
                } else {
                    performGoogleTranslateHttpRequest(clean, apiLangCode)
                }
            }
            if (attemptResult.isSuccess) {
                val parsed = attemptResult.getOrNull().orEmpty().trim()
                if (parsed.isNotBlank()) {
                    return Result.success(parsed)
                }
                lastError = IllegalStateException("Translation service returned empty output.")
            } else {
                lastError = attemptResult.exceptionOrNull()
            }
            if (attempt < maxRetries) {
                delay(250L * (attempt + 1))
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Translation request failed."))
    }

    private fun performGoogleTranslateHttpRequest(cleanText: String, apiLangCode: String): String {
        val encoded = URLEncoder.encode(cleanText, "UTF-8")
        val endpoint = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=$apiLangCode&dt=t&q=$encoded"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 9000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            setRequestProperty("Accept-Charset", "UTF-8")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Translation HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val parsed = parseGoogleTranslateResponse(body)
            if (parsed.isBlank()) {
                throw IllegalStateException("Empty response parsed from translation service.")
            }
            parsed
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Translates arbitrary English text (including long multi-paragraph articles with headings,
     * blockquotes, and bullet lists) into [targetLanguageCode], validating output before success.
     */
    suspend fun translateTextCheckedAsync(
        text: String,
        targetLanguageCode: String,
        maxRetries: Int = 2
    ): TranslationOutcome = withContext(Dispatchers.IO) {
        val normLang = normalizeTranslationLanguageCode(targetLanguageCode)
        val trimmed = text.trim()
        if (trimmed.isBlank()) {
            return@withContext TranslationOutcome("", TranslationWorkflowStatus.PENDING, "")
        }
        if (normLang == "en") {
            return@withContext TranslationOutcome(trimmed, TranslationWorkflowStatus.APPROVED, "")
        }

        val apiLang = normalizeTranslateApiCode(normLang)
        val lines = text.replace("\r\n", "\n").split("\n")
        val translatedLines = ArrayList<String>(lines.size)

        for (rawLine in lines) {
            val lineTrimmed = rawLine.trim()
            if (lineTrimmed.isBlank()) {
                translatedLines.add("")
                continue
            }
            if (lineTrimmed.startsWith("![") && lineTrimmed.contains("](http", ignoreCase = true)) {
                translatedLines.add(rawLine)
                continue
            }
            val markerMatch = MARKDOWN_LINE_REGEX.matchEntire(rawLine.trimStart())
            val prefix = markerMatch?.groupValues?.getOrNull(1).orEmpty()
            val bodyText = (markerMatch?.groupValues?.getOrNull(2) ?: lineTrimmed).trim()

            if (bodyText.isBlank()) {
                translatedLines.add(rawLine)
                continue
            }

            val chunks = splitSegmentToSafeChunks(bodyText, MAX_CHUNK_CHARS)
            val translatedParts = ArrayList<String>(chunks.size)
            for (chunk in chunks) {
                val res = translateSingleSegmentRemote(chunk, apiLang, maxRetries = maxRetries)
                if (res.isFailure) {
                    val err = res.exceptionOrNull()?.message ?: "Translation network failure."
                    return@withContext TranslationOutcome(
                        translatedText = "",
                        status = TranslationWorkflowStatus.FAILED,
                        errorMessage = err
                    )
                }
                translatedParts.add(res.getOrThrow())
            }
            val joinedBody = translatedParts.joinToString(" ").trim()
            translatedLines.add(
                if (prefix.isNotBlank()) "$prefix$joinedBody" else joinedBody
            )
        }

        val assembled = translatedLines.joinToString("\n").trim()
        val validation = validateTranslationOutput(normLang, assembled, trimmed)
        if (!validation.isValid) {
            return@withContext TranslationOutcome(
                translatedText = "",
                status = TranslationWorkflowStatus.FAILED,
                errorMessage = validation.errorMessage
            )
        }

        TranslationOutcome(
            translatedText = assembled,
            status = TranslationWorkflowStatus.PENDING,
            errorMessage = ""
        )
    }

    /**
     * Backward-compatible async translator returning translated text or `""` when translation fails validation.
     * Never returns raw untranslated English or Hindi text when translating into Urdu.
     */
    suspend fun translateTextAsync(
        text: String,
        targetLanguageCode: String,
        fallbackTranslator: ((String) -> String)? = null
    ): String = withContext(Dispatchers.IO) {
        val normLang = normalizeTranslationLanguageCode(targetLanguageCode)
        val clean = text.trim()
        if (clean.isBlank() || normLang == "en") return@withContext clean

        val outcome = translateTextCheckedAsync(clean, normLang)
        if (outcome.isSuccess) {
            return@withContext outcome.translatedText
        }

        if (fallbackTranslator != null) {
            val fallbackCandidate = fallbackTranslator(clean).trim()
            if (validateTranslationOutput(normLang, fallbackCandidate, clean).isValid) {
                return@withContext fallbackCandidate
            }
        }
        ""
    }

    /**
     * Translates an entire article (Title, optional Summary, optional Content, optional KeyPoints)
     * into [targetLanguageCode], preserving long paragraphs and markdown headings.
     */
    suspend fun translateArticleIntoLanguageAsync(
        title: String,
        summary: String,
        content: String,
        keyPoints: List<String> = emptyList(),
        targetLanguageCode: String
    ): ArticleTranslationOutcome = withContext(Dispatchers.IO) {
        val normLang = normalizeTranslationLanguageCode(targetLanguageCode)
        if (normLang == "en") {
            return@withContext ArticleTranslationOutcome(
                title = title.trim(),
                summary = summary.trim(),
                content = content.trim(),
                keyPoints = keyPoints,
                status = TranslationWorkflowStatus.APPROVED
            )
        }

        val titleRes = if (title.isNotBlank()) {
            translateTextCheckedAsync(title, normLang)
        } else {
            TranslationOutcome("", TranslationWorkflowStatus.FAILED, "Source English title is blank.")
        }
        if (!titleRes.isSuccess) {
            return@withContext ArticleTranslationOutcome(
                title = "",
                summary = "",
                content = "",
                keyPoints = emptyList(),
                status = TranslationWorkflowStatus.FAILED,
                errorMessage = titleRes.errorMessage.ifBlank { "Title translation failed." }
            )
        }

        val summaryRes = if (summary.isNotBlank()) {
            translateTextCheckedAsync(summary, normLang)
        } else {
            TranslationOutcome("", TranslationWorkflowStatus.PENDING, "")
        }
        if (summary.isNotBlank() && !summaryRes.isSuccess) {
            return@withContext ArticleTranslationOutcome(
                title = titleRes.translatedText,
                summary = "",
                content = "",
                keyPoints = emptyList(),
                status = TranslationWorkflowStatus.FAILED,
                errorMessage = "Summary translation failed: ${summaryRes.errorMessage}"
            )
        }

        val contentRes = if (content.isNotBlank()) {
            translateTextCheckedAsync(content, normLang)
        } else {
            TranslationOutcome("", TranslationWorkflowStatus.PENDING, "")
        }
        if (content.isNotBlank() && !contentRes.isSuccess) {
            return@withContext ArticleTranslationOutcome(
                title = titleRes.translatedText,
                summary = summaryRes.translatedText,
                content = "",
                keyPoints = emptyList(),
                status = TranslationWorkflowStatus.FAILED,
                errorMessage = "Body translation failed: ${contentRes.errorMessage}"
            )
        }

        val translatedPoints = mutableListOf<String>()
        for (kp in keyPoints) {
            if (kp.isBlank()) continue
            val kpRes = translateTextCheckedAsync(kp, normLang)
            if (!kpRes.isSuccess) {
                return@withContext ArticleTranslationOutcome(
                    title = titleRes.translatedText,
                    summary = summaryRes.translatedText,
                    content = contentRes.translatedText,
                    keyPoints = emptyList(),
                    status = TranslationWorkflowStatus.FAILED,
                    errorMessage = "Key point translation failed: ${kpRes.errorMessage}"
                )
            }
            translatedPoints.add(kpRes.translatedText)
        }

        ArticleTranslationOutcome(
            title = titleRes.translatedText,
            summary = summaryRes.translatedText,
            content = contentRes.translatedText,
            keyPoints = translatedPoints,
            status = TranslationWorkflowStatus.PENDING,
            errorMessage = ""
        )
    }

    /**
     * Full automatic translation of an English MCQ (question, options A-D, explanation)
     * returning a validated [LocalizedQuestionContent] with explicit `PENDING` or `FAILED` status.
     */
    suspend fun generateAutoTranslationCheckedAsync(
        enContent: LocalizedQuestionContent,
        targetLanguageCode: String,
        markVerified: Boolean = false
    ): LocalizedQuestionContent = withContext(Dispatchers.IO) {
        val targetLang = normalizeTranslationLanguageCode(targetLanguageCode)
        if (targetLang == "en" || targetLang.isBlank()) {
            return@withContext enContent.copy(
                translationStatus = TranslationWorkflowStatus.APPROVED.code,
                errorMessage = "",
                updatedAt = System.currentTimeMillis()
            )
        }

        val qOutcome = translateTextCheckedAsync(enContent.question, targetLang)
        if (!qOutcome.isSuccess) {
            return@withContext LocalizedQuestionContent(
                question = "",
                options = emptyMap(),
                explanation = "",
                isVerified = false,
                translationStatus = TranslationWorkflowStatus.FAILED.code,
                errorMessage = qOutcome.errorMessage.ifBlank { "Question translation failed." },
                updatedAt = System.currentTimeMillis()
            )
        }

        val translatedOptions = linkedMapOf<String, String>()
        val orderedKeys = (listOf("A", "B", "C", "D") + enContent.options.keys).distinct()
        for (key in orderedKeys) {
            val raw = enContent.options[key].orEmpty()
            if (raw.isNotBlank()) {
                val optOutcome = translateTextCheckedAsync(raw, targetLang)
                if (!optOutcome.isSuccess) {
                    return@withContext LocalizedQuestionContent(
                        question = qOutcome.translatedText,
                        options = translatedOptions,
                        explanation = "",
                        isVerified = false,
                        translationStatus = TranslationWorkflowStatus.FAILED.code,
                        errorMessage = "Option $key translation failed: ${optOutcome.errorMessage}",
                        updatedAt = System.currentTimeMillis()
                    )
                }
                translatedOptions[key] = optOutcome.translatedText
            }
        }

        val translatedExplanation = if (enContent.explanation.isNotBlank()) {
            val expOutcome = translateTextCheckedAsync(enContent.explanation, targetLang)
            if (!expOutcome.isSuccess) {
                return@withContext LocalizedQuestionContent(
                    question = qOutcome.translatedText,
                    options = translatedOptions,
                    explanation = "",
                    isVerified = false,
                    translationStatus = TranslationWorkflowStatus.FAILED.code,
                    errorMessage = "Explanation translation failed: ${expOutcome.errorMessage}",
                    updatedAt = System.currentTimeMillis()
                )
            }
            expOutcome.translatedText
        } else {
            ""
        }

        val effectiveVerified = markVerified &&
            qOutcome.translatedText.isNotBlank() &&
            translatedOptions.isNotEmpty()
        LocalizedQuestionContent(
            question = qOutcome.translatedText,
            options = translatedOptions,
            explanation = translatedExplanation,
            isVerified = effectiveVerified,
            translationStatus = if (effectiveVerified) {
                TranslationWorkflowStatus.APPROVED.code
            } else {
                TranslationWorkflowStatus.PENDING.code
            },
            errorMessage = "",
            rejectionReason = "",
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun generateAutoTranslationAsync(
        enContent: LocalizedQuestionContent,
        targetLanguageCode: String,
        markVerified: Boolean = false
    ): LocalizedQuestionContent =
        generateAutoTranslationCheckedAsync(enContent, targetLanguageCode, markVerified)

    internal fun parseGoogleTranslateResponse(rawJson: String): String {
        val root = JsonParser.parseString(rawJson)
        if (!root.isJsonArray) return ""
        val sentences = root.asJsonArray.firstOrNull()?.takeIf { it.isJsonArray }?.asJsonArray ?: return ""
        val sb = StringBuilder()
        for (segment in sentences) {
            if (segment.isJsonArray && segment.asJsonArray.size() > 0) {
                val piece = segment.asJsonArray[0]
                if (!piece.isJsonNull) {
                    sb.append(piece.asString)
                }
            }
        }
        return sb.toString().trim()
    }

    private fun normalizeTranslateApiCode(code: String): String {
        return when (val normalized = normalizeTranslationLanguageCode(code)) {
            "mni" -> "mni-Mtei"
            "" -> "en"
            else -> normalized
        }
    }
}

