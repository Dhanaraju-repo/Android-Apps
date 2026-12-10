package com.example.util

import com.example.model.LocalizedQuestionContent
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * High-quality educational translation engine for Indian competitive exams.
 * Supports automatic online translation from English (primary language) into each app's
 * mother tongue (Telugu, Hindi, Tamil, Kannada, Malayalam, Marathi, Bengali, Odia,
 * Gujarati, Assamese, Punjabi, etc.) with an instant offline glossary fallback.
 */
object EducationalTranslationEngine {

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

    fun translateQuestion(text: String, targetLanguageCode: String): String {
        val clean = text.trim()
        if (clean.isBlank()) return ""

        when (targetLanguageCode.lowercase(Locale.ROOT)) {
            "te" -> {
                for ((regex, replacement) in teluguQuestionPhrases) {
                    if (regex.containsMatchIn(clean)) {
                        return clean.replace(regex, replacement)
                    }
                }
                return applyVocabulary(clean, teluguVocab)
            }
            "hi" -> {
                for ((regex, replacement) in hindiQuestionPhrases) {
                    if (regex.containsMatchIn(clean)) {
                        return clean.replace(regex, replacement)
                    }
                }
                return applyVocabulary(clean, hindiVocab)
            }
            "ur" -> {
                for ((regex, replacement) in urduQuestionPhrases) {
                    if (regex.containsMatchIn(clean)) {
                        return clean.replace(regex, replacement)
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
        val lang = targetLanguageCode.lowercase(Locale.ROOT)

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
        val lang = targetLanguageCode.lowercase(Locale.ROOT)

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
     */
    fun generateDraftContent(
        enContent: LocalizedQuestionContent,
        targetLanguageCode: String
    ): LocalizedQuestionContent {
        val targetLang = targetLanguageCode.trim().lowercase(Locale.ROOT)
        if (targetLang == "en" || targetLang.isBlank()) return enContent

        val translatedQuestion = translateQuestion(enContent.question, targetLang)
        val translatedOptions = enContent.options.mapValues { (_, optVal) ->
            translateOption(optVal, targetLang)
        }
        val translatedExplanation = translateExplanation(enContent.explanation, targetLang)

        return LocalizedQuestionContent(
            question = translatedQuestion.ifBlank { enContent.question },
            options = if (translatedOptions.isNotEmpty()) translatedOptions else enContent.options,
            explanation = translatedExplanation.ifBlank { enContent.explanation },
            isVerified = false,
            updatedAt = System.currentTimeMillis()
        )
    }

    /**
     * Translates arbitrary English text to any supported Indian mother tongue via Google Translate
     * HTTPS endpoint on Dispatchers.IO, automatically falling back to the local educational glossary
     * if the device is offline or the remote service is unavailable.
     */
    suspend fun translateTextAsync(
        text: String,
        targetLanguageCode: String,
        fallbackTranslator: (String) -> String = { translateQuestion(it, targetLanguageCode) }
    ): String = withContext(Dispatchers.IO) {
        val clean = text.trim()
        val lang = normalizeTranslateApiCode(targetLanguageCode)
        if (clean.isBlank() || lang == "en") return@withContext clean

        val remote = runCatching {
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val endpoint = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=$lang&dt=t&q=$encoded"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${conn.responseCode}")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseGoogleTranslateResponse(body)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

        if (!remote.isNullOrBlank()) {
            remote.trim()
        } else {
            fallbackTranslator(clean).ifBlank { clean }
        }
    }

    /**
     * Full automatic translation of an English MCQ (question, options A-D, explanation)
     * into the app's secondary mother tongue.
     */
    suspend fun generateAutoTranslationAsync(
        enContent: LocalizedQuestionContent,
        targetLanguageCode: String,
        markVerified: Boolean = false
    ): LocalizedQuestionContent = withContext(Dispatchers.IO) {
        val targetLang = targetLanguageCode.trim().lowercase(Locale.ROOT)
        if (targetLang == "en" || targetLang.isBlank()) {
            return@withContext enContent.copy(updatedAt = System.currentTimeMillis())
        }

        val translatedQuestion = translateTextAsync(
            text = enContent.question,
            targetLanguageCode = targetLang,
            fallbackTranslator = { translateQuestion(it, targetLang) }
        )

        val translatedOptions = linkedMapOf<String, String>()
        listOf("A", "B", "C", "D").forEach { key ->
            val raw = enContent.options[key].orEmpty()
            if (raw.isNotBlank()) {
                translatedOptions[key] = translateTextAsync(
                    text = raw,
                    targetLanguageCode = targetLang,
                    fallbackTranslator = { translateOption(it, targetLang) }
                )
            }
        }
        // Preserve any non-standard keys if present
        enContent.options.forEach { (k, v) ->
            if (!translatedOptions.containsKey(k) && v.isNotBlank()) {
                translatedOptions[k] = translateTextAsync(
                    text = v,
                    targetLanguageCode = targetLang,
                    fallbackTranslator = { translateOption(it, targetLang) }
                )
            }
        }

        val translatedExplanation = if (enContent.explanation.isNotBlank()) {
            translateTextAsync(
                text = enContent.explanation,
                targetLanguageCode = targetLang,
                fallbackTranslator = { translateExplanation(it, targetLang) }
            )
        } else {
            ""
        }

        LocalizedQuestionContent(
            question = translatedQuestion.ifBlank { enContent.question },
            options = if (translatedOptions.isNotEmpty()) translatedOptions else enContent.options,
            explanation = translatedExplanation.ifBlank { enContent.explanation },
            isVerified = markVerified,
            updatedAt = System.currentTimeMillis()
        )
    }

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
        return when (val normalized = code.trim().lowercase(Locale.ROOT)) {
            "mni" -> "mni-Mtei"
            "" -> "en"
            else -> normalized
        }
    }
}
