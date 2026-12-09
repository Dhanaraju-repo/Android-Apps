package com.example.util

import com.example.model.LocalizedQuestionContent
import java.util.Locale

/**
 * High-quality educational translation engine for Indian competitive exams.
 * Translates English questions, options, and explanations into Telugu or Hindi drafts
 * for administrative review and verification before release to students.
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

    fun translateQuestion(text: String, targetLanguageCode: String): String {
        val clean = text.trim()
        if (clean.isBlank()) return ""

        when (targetLanguageCode.lowercase(Locale.ROOT)) {
            "te" -> {
                // Check regex question phrases
                for ((regex, replacement) in teluguQuestionPhrases) {
                    if (regex.containsMatchIn(clean)) {
                        return clean.replace(regex, replacement)
                    }
                }
                // Try word/phrase substitutions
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
            else -> return clean
        }
    }

    fun translateOption(optionText: String, targetLanguageCode: String): String {
        val clean = optionText.trim()
        if (clean.isBlank()) return ""

        val glossary = when (targetLanguageCode.lowercase(Locale.ROOT)) {
            "te" -> teluguOptionGlossary
            "hi" -> hindiOptionGlossary
            else -> emptyMap()
        }

        glossary[clean]?.let { return it }

        // Case-insensitive match in glossary
        for ((k, v) in glossary) {
            if (k.equals(clean, ignoreCase = true)) return v
        }

        // Apply vocab substitution for composite option text
        val vocab = if (targetLanguageCode == "te") teluguVocab else hindiVocab
        return applyVocabulary(clean, vocab)
    }

    fun translateExplanation(explanationText: String, targetLanguageCode: String): String {
        val clean = explanationText.trim()
        if (clean.isBlank()) return ""

        val vocab = when (targetLanguageCode.lowercase(Locale.ROOT)) {
            "te" -> teluguVocab
            "hi" -> hindiVocab
            else -> emptyMap()
        }

        val prefix = when (targetLanguageCode.lowercase(Locale.ROOT)) {
            "te" -> "వివరణ: "
            "hi" -> "व्याख्या: "
            else -> "Explanation: "
        }

        val stripped = clean.removePrefix("Explanation:").removePrefix("Explanation :").trim()
        return prefix + applyVocabulary(stripped, vocab)
    }

    private fun applyVocabulary(text: String, vocab: Map<String, String>): String {
        var result = text
        // Sort vocab by key length descending so multi-word phrases match before single words
        val sorted = vocab.entries.sortedByDescending { it.key.length }
        for ((eng, trans) in sorted) {
            val regex = Regex("(?i)\\b" + Regex.escape(eng) + "\\b")
            result = result.replace(regex, trans)
        }
        return result
    }

    fun generateDraftContent(
        enContent: LocalizedQuestionContent,
        targetLanguageCode: String
    ): LocalizedQuestionContent {
        if (targetLanguageCode == "en") return enContent

        val translatedQuestion = translateQuestion(enContent.question, targetLanguageCode)
        val translatedOptions = enContent.options.mapValues { (_, optVal) ->
            translateOption(optVal, targetLanguageCode)
        }
        val translatedExplanation = translateExplanation(enContent.explanation, targetLanguageCode)

        return LocalizedQuestionContent(
            question = translatedQuestion.ifBlank { enContent.question },
            options = if (translatedOptions.isNotEmpty()) translatedOptions else enContent.options,
            explanation = translatedExplanation.ifBlank { enContent.explanation },
            isVerified = false, // ALWAYS false until verified manually by Admin in UI
            updatedAt = System.currentTimeMillis()
        )
    }
}
