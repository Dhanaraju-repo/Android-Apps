package com.example.util

import android.content.Context
import com.example.data.SampleData
import com.example.model.CurrentAffair
import com.example.model.TranslationContentType
import com.example.model.TranslationWorkflowStatus
import com.example.model.WebUrlContentModel
import com.example.model.normalizeTranslationLanguageCode
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ExtractedUrlArticleSnapshot(
    val normalizedUrl: String,
    val sourceUrl: String,
    val title: String,
    val summary: String,
    val markdownContent: String,
    val imageUrls: List<String>,
    val authorName: String = "",
    val sourceWebsiteName: String = "",
    val publishedDate: String = "",
    val contentHash: String = "",
    val fetchedAt: Long = System.currentTimeMillis(),
    val isPartialExtraction: Boolean = false,
    val extractionWarning: String = ""
)

data class CachedTranslatedArticleSegment(
    val cacheKey: String,
    val languageCode: String,
    val title: String,
    val summary: String,
    val content: String,
    val statusCode: String,
    val errorMessage: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

data class UrlArticlePrepareResult(
    val preparedLanguages: List<String>,
    val failedLanguages: Map<String, String>,
    val reusedFromCacheCount: Int,
    val fetchError: String? = null,
    val isPartialExtraction: Boolean = false,
    val extractionWarning: String = ""
)

/**
 * Fetches, cleans, extracts, caches, translates, verifies, approves, and controls
 * student visibility for both Subject/Unit/Topic URL articles and Current Affairs URL articles.
 */
object UrlArticleContentEngine {

    private const val PREFS_NAME = "url_article_translation_cache_v1"
    private const val KEY_FETCH_PREFIX = "fetch_"
    private const val KEY_TRANS_PREFIX = "trans_"
    private const val MAX_HTML_BYTES = 1_500_000
    private val gson = Gson()

    private val memoryFetchCache = ConcurrentHashMap<String, ExtractedUrlArticleSnapshot>()
    private val memoryTranslationCache = ConcurrentHashMap<String, CachedTranslatedArticleSegment>()

    /**
     * Test hook for deterministic Robolectric HTML fetch tests without live network calls.
     */
    @Volatile
    internal var htmlFetcherOverride: (suspend (String) -> Result<String>)? = null

    fun clearCachesForTesting(context: Context? = null) {
        memoryFetchCache.clear()
        memoryTranslationCache.clear()
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
    }

    /**
     * Clears only cached extracted HTML and cached translations belonging to a single URL/hash.
     * Preserves all other cached articles and translations.
     */
    fun clearCachedArticleAndTranslations(
        context: Context?,
        rawUrl: String,
        contentHash: String = ""
    ): Int {
        val normUrl = ExternalArticleUtils.normalizeExternalArticleUrl(rawUrl)
            .ifBlank { rawUrl.trim().lowercase(Locale.US) }
        var removedCount = 0

        if (normUrl.isNotBlank() && memoryFetchCache.remove(normUrl) != null) {
            removedCount++
        }

        val matchingPrefixes = buildList {
            if (contentHash.isNotBlank()) add("${contentHash.trim()}_")
            if (normUrl.isNotBlank()) add("${normUrl}_")
        }
        if (matchingPrefixes.isNotEmpty()) {
            val keysToDrop = memoryTranslationCache.keys.filter { key ->
                matchingPrefixes.any { prefix -> key.startsWith(prefix) }
            }
            keysToDrop.forEach { key ->
                if (memoryTranslationCache.remove(key) != null) removedCount++
            }
        }

        val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs != null) {
            val editor = prefs.edit()
            var dirty = false
            if (normUrl.isNotBlank()) {
                val fetchPrefKey = "$KEY_FETCH_PREFIX$normUrl"
                if (prefs.contains(fetchPrefKey)) {
                    editor.remove(fetchPrefKey)
                    dirty = true
                    removedCount++
                }
            }
            if (matchingPrefixes.isNotEmpty()) {
                prefs.all.keys.forEach { prefKey ->
                    if (prefKey.startsWith(KEY_TRANS_PREFIX)) {
                        val suffix = prefKey.removePrefix(KEY_TRANS_PREFIX)
                        if (matchingPrefixes.any { prefix -> suffix.startsWith(prefix) }) {
                            editor.remove(prefKey)
                            dirty = true
                            removedCount++
                        }
                    }
                }
            }
            if (dirty) editor.apply()
        }
        return removedCount
    }

    fun computeContentHash(title: String, summary: String, content: String): String {
        val raw = "${title.trim()}\n${summary.trim()}\n${content.trim()}"
        if (raw.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    suspend fun fetchHtmlSafely(
        rawUrl: String,
        timeoutMs: Int = 9000
    ): Result<String> {
        val trimmed = rawUrl.trim()
        if (!ExternalArticleUtils.isValidHttpUrl(trimmed)) {
            return Result.failure(IllegalArgumentException("Invalid article URL: $trimmed"))
        }
        val override = htmlFetcherOverride
        if (override != null) {
            return runCatching { override.invoke(trimmed).getOrThrow() }
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                var currentUrl = trimmed
                var redirects = 0
                var conn: HttpURLConnection? = null
                try {
                    while (redirects <= 4) {
                        val connection = (URL(currentUrl).openConnection() as? HttpURLConnection)
                            ?: error("Unable to open HTTP connection.")
                        conn = connection
                        connection.instanceFollowRedirects = false
                        connection.requestMethod = "GET"
                        connection.connectTimeout = timeoutMs
                        connection.readTimeout = timeoutMs
                        connection.setRequestProperty(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"
                        )
                        connection.setRequestProperty("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8")
                        connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                        val status = connection.responseCode
                        if (status in 300..399) {
                            val location = connection.getHeaderField("Location")?.trim().orEmpty()
                            connection.disconnect()
                            if (location.isBlank()) error("Empty redirect location")
                            currentUrl = URI(currentUrl).resolve(location).toString()
                            if (!ExternalArticleUtils.isValidHttpUrl(currentUrl)) {
                                error("Redirected to non-HTTP URL")
                            }
                            redirects++
                            continue
                        }
                        if (status !in 200..299) {
                            error("HTTP $status while loading article")
                        }
                        val contentType = connection.contentType.orEmpty().lowercase(Locale.US)
                        if (contentType.isNotBlank() &&
                            !contentType.contains("html") &&
                            !contentType.contains("text/") &&
                            !contentType.contains("xml")
                        ) {
                            error("URL points to non-article content ($contentType)")
                        }
                        val charsetName = Regex("charset=([A-Za-z0-9_\\-]+)", RegexOption.IGNORE_CASE)
                            .find(contentType)?.groupValues?.getOrNull(1)
                        val charset = runCatching {
                            if (!charsetName.isNullOrBlank()) Charset.forName(charsetName) else Charsets.UTF_8
                        }.getOrDefault(Charsets.UTF_8)

                        val out = ByteArrayOutputStream()
                        BufferedInputStream(connection.inputStream).use { input ->
                            val buffer = ByteArray(16 * 1024)
                            var total = 0
                            while (total < MAX_HTML_BYTES) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                val allowed = minOf(read, MAX_HTML_BYTES - total)
                                out.write(buffer, 0, allowed)
                                total += allowed
                            }
                        }
                        return@runCatching out.toString(charset.name())
                    }
                    error("Too many redirects while loading article")
                } finally {
                    try {
                        conn?.disconnect()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /**
     * Extracts clean title, summary, formatted Markdown body (headings, paragraphs, quotes,
     * lists, inline bold, inline images), image gallery URLs, and author/site metadata from HTML.
     */
    fun extractArticleFromHtml(rawHtml: String, sourceUrl: String): ExtractedUrlArticleSnapshot {
        val normUrl = ExternalArticleUtils.normalizeExternalArticleUrl(sourceUrl)
            .ifBlank { sourceUrl.trim().lowercase(Locale.US) }
        val host = ExternalArticleUtils.extractDisplayHost(sourceUrl)

        val jsonLd = extractJsonLdMetadata(rawHtml)

        val ogTitle = extractMetaContent(rawHtml, "og:title")
        val docTitle = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
            .find(rawHtml)?.groupValues?.getOrNull(1)?.let { cleanInlineText(it) }.orEmpty()
        val firstH1 = Regex("<h1[^>]*>([\\s\\S]*?)</h1>", RegexOption.IGNORE_CASE)
            .find(rawHtml)?.groupValues?.getOrNull(1)?.let { cleanInlineText(it) }.orEmpty()
        val resolvedTitle = listOf(ogTitle, jsonLd.headline, firstH1, docTitle)
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .take(240)

        val summary = listOf(
            extractMetaContent(rawHtml, "og:description"),
            extractMetaContent(rawHtml, "description"),
            jsonLd.description
        ).firstOrNull { it.isNotBlank() }.orEmpty().take(500)

        val author = listOf(
            extractMetaContent(rawHtml, "author"),
            extractMetaContent(rawHtml, "article:author"),
            jsonLd.author
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val siteName = extractMetaContent(rawHtml, "og:site_name")
            .ifBlank { jsonLd.publisher }
            .ifBlank { host }
        val canonicalUrl = Regex(
            "<link\\b[^>]*rel=[\"']canonical[\"'][^>]*href=[\"']([^\"']+)[\"'][^>]*>|<link\\b[^>]*href=[\"']([^\"']+)[\"'][^>]*rel=[\"']canonical[\"'][^>]*>",
            RegexOption.IGNORE_CASE
        ).find(rawHtml)?.let { m ->
            resolveHttpUrl(sourceUrl, m.groupValues[1].ifBlank { m.groupValues[2] })
        }.orEmpty().ifBlank { sourceUrl.trim() }

        val publishedDate = listOf(
            extractMetaContent(rawHtml, "article:published_time"),
            extractMetaContent(rawHtml, "pubdate"),
            jsonLd.datePublished,
            Regex("<time\\b[^>]*datetime=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE)
                .find(rawHtml)?.groupValues?.getOrNull(1).orEmpty()
        ).firstOrNull { it.isNotBlank() }.orEmpty().take(10)

        val ogImage = resolveHttpUrl(sourceUrl, extractMetaContent(rawHtml, "og:image").ifBlank { jsonLd.image })
        val collectedImages = linkedSetOf<String>().apply {
            if (ogImage.isNotBlank()) add(ogImage)
        }

        val cleanedWithoutChrome = rawHtml
            .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<noscript[\\s\\S]*?</noscript>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<svg[\\s\\S]*?</svg>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<nav[\\s\\S]*?</nav>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<footer[\\s\\S]*?</footer>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<aside[\\s\\S]*?</aside>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<form[\\s\\S]*?</form>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<!--[\\s\\S]*?-->"), " ")

        val articleOrMainScope = Regex("<article[^>]*>([\\s\\S]*?)</article>", RegexOption.IGNORE_CASE)
            .find(cleanedWithoutChrome)?.groupValues?.getOrNull(1)
            ?: Regex("<main[^>]*>([\\s\\S]*?)</main>", RegexOption.IGNORE_CASE)
                .find(cleanedWithoutChrome)?.groupValues?.getOrNull(1)

        val scopeRaw = articleOrMainScope
            ?: (Regex("<body[^>]*>([\\s\\S]*?)</body>", RegexOption.IGNORE_CASE)
                .find(cleanedWithoutChrome)?.groupValues?.getOrNull(1)
                ?: cleanedWithoutChrome)
                .replace(Regex("<header[\\s\\S]*?</header>", RegexOption.IGNORE_CASE), " ")

        // Tag <ol> list items with explicit ordinal indices so ordered lists retain numbering
        val scopeHtml = Regex("<ol\\b[^>]*>([\\s\\S]*?)</ol>", RegexOption.IGNORE_CASE)
            .replace(scopeRaw) { olMatch ->
                var itemIdx = 0
                Regex("<li\\b([^>]*)>([\\s\\S]*?)</li>", RegexOption.IGNORE_CASE)
                    .replace(olMatch.groupValues[1]) { liMatch ->
                        itemIdx++
                        "<li data-ol-index=\"$itemIdx\"${liMatch.groupValues[1]}>${liMatch.groupValues[2]}</li>"
                    }
            }

        val markdownLines = mutableListOf<String>()
        val blockPattern = Regex(
            "<(h[1-4]|p|li|blockquote|figcaption|table)([^>]*)>([\\s\\S]*?)</\\1>|<img\\b([^>]*)/?>",
            RegexOption.IGNORE_CASE
        )
        blockPattern.findAll(scopeHtml).forEach { match ->
            val tag = match.groupValues[1].lowercase(Locale.US)
            if (tag.isBlank()) {
                val attrs = match.groupValues[4]
                val rawSrc = Regex("(?:data-src|src)=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                    .find(attrs)?.groupValues?.getOrNull(1).orEmpty()
                val resolvedImg = resolveHttpUrl(sourceUrl, rawSrc)
                if (resolvedImg.isNotBlank() && !isNoiseImageUrl(resolvedImg)) {
                    collectedImages.add(resolvedImg)
                    val alt = Regex("alt=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                        .find(attrs)?.groupValues?.getOrNull(1)?.let { cleanInlineText(it) }.orEmpty()
                    markdownLines.add("![${alt.ifBlank { "Article figure" }}]($resolvedImg)")
                }
            } else if (tag == "table") {
                val mdTable = extractTableAsMarkdown(match.groupValues[3], sourceUrl)
                if (mdTable.isNotBlank()) {
                    markdownLines.add(mdTable)
                }
            } else {
                val attrs = match.groupValues[2]
                val innerRaw = match.groupValues[3]
                // Extract any nested inline images cleanly
                Regex("<img\\b([^>]*)/?>", RegexOption.IGNORE_CASE).findAll(innerRaw).forEach { imgM ->
                    val rawSrc = Regex("(?:data-src|src)=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                        .find(imgM.groupValues[1])?.groupValues?.getOrNull(1).orEmpty()
                    val resolvedImg = resolveHttpUrl(sourceUrl, rawSrc)
                    if (resolvedImg.isNotBlank() && !isNoiseImageUrl(resolvedImg)) {
                        collectedImages.add(resolvedImg)
                        val alt = Regex("alt=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                            .find(imgM.groupValues[1])?.groupValues?.getOrNull(1)?.let { cleanInlineText(it) }.orEmpty()
                        markdownLines.add("![${alt.ifBlank { "Article figure" }}]($resolvedImg)")
                    }
                }
                val textWithFormatting = cleanInlineTextPreservingFormatting(innerRaw, sourceUrl)
                if (textWithFormatting.length >= 2) {
                    val formatted = when (tag) {
                        "h1" -> if (textWithFormatting.equals(resolvedTitle, ignoreCase = true) && markdownLines.isEmpty()) "" else "# $textWithFormatting"
                        "h2" -> if (textWithFormatting.equals(resolvedTitle, ignoreCase = true) && markdownLines.isEmpty()) "" else "## $textWithFormatting"
                        "h3" -> "### $textWithFormatting"
                        "h4" -> "#### $textWithFormatting"
                        "blockquote" -> "> $textWithFormatting"
                        "figcaption" -> "_${textWithFormatting}_"
                        "li" -> {
                            val ord = Regex("data-ol-index=\"(\\d+)\"").find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull()
                            if (ord != null) "$ord. $textWithFormatting" else "• $textWithFormatting"
                        }
                        else -> textWithFormatting
                    }
                    if (formatted.isNotBlank()) {
                        markdownLines.add(formatted)
                    }
                }
            }
        }

        val textLineCount = markdownLines.count { !it.startsWith("![") }
        val jsonLdBody = formatPlainBodyToMarkdown(jsonLd.articleBody)
        var usedSummaryOnlyFallback = false
        val finalMarkdown = if (textLineCount >= 2) {
            markdownLines.joinToString("\n").trim()
        } else {
            val inlineFallback = markdownLines.joinToString("\n").trim()
                .takeIf { it.isNotBlank() && jsonLdBody.length <= it.length }
                ?: jsonLdBody.ifBlank {
                    cleanInlineTextPreservingFormatting(scopeHtml, sourceUrl)
                        .split(Regex("(?<=\\.)\\s{2,}|\\n+"))
                        .filter { it.trim().length > 12 }
                        .joinToString("\n")
                }
            if (inlineFallback.isBlank() && summary.isNotBlank()) {
                usedSummaryOnlyFallback = true
                summary
            } else {
                inlineFallback
            }
        }

        val lowerHtml = rawHtml.lowercase(Locale.US)
        val looksLikeSpaShell = (lowerHtml.contains("id=\"root\"") ||
            lowerHtml.contains("id='root'") ||
            lowerHtml.contains("id=\"__next\"") ||
            lowerHtml.contains("<app-root") ||
            lowerHtml.contains("enable javascript")) &&
            finalMarkdown.length < 180
        val looksBlocked = lowerHtml.contains("cf-browser-verification") ||
            lowerHtml.contains("just a moment") ||
            lowerHtml.contains("access denied") ||
            lowerHtml.contains("subscribe to continue reading")
        val extractionWarning = when {
            finalMarkdown.isBlank() ->
                "Unable to extract readable article body from URL (page may be empty or inaccessible)."
            looksBlocked && finalMarkdown.length < 300 ->
                "Source page appears protected by a paywall or bot check; only limited preview was extracted."
            looksLikeSpaShell ->
                "Source page appears to be a client-rendered JavaScript app (SPA); full body text was not available in static HTML."
            usedSummaryOnlyFallback || (textLineCount < 2 && finalMarkdown.length < 140) ->
                "Partial extraction: only a short summary snippet was extracted from the URL rather than a complete article."
            else -> ""
        }
        val isPartial = extractionWarning.isNotBlank()

        val finalSummary = summary.ifBlank {
            finalMarkdown.lines()
                .firstOrNull { line ->
                    val t = line.trim()
                    t.length > 20 && !t.startsWith("#") && !t.startsWith("![") && !t.startsWith("|")
                }?.take(280).orEmpty()
        }

        val hash = computeContentHash(resolvedTitle, finalSummary, finalMarkdown)
        return ExtractedUrlArticleSnapshot(
            normalizedUrl = normUrl,
            sourceUrl = canonicalUrl,
            title = resolvedTitle,
            summary = finalSummary,
            markdownContent = finalMarkdown,
            imageUrls = collectedImages.toList().take(12),
            authorName = author,
            sourceWebsiteName = siteName,
            publishedDate = publishedDate,
            contentHash = hash,
            fetchedAt = System.currentTimeMillis(),
            isPartialExtraction = isPartial,
            extractionWarning = extractionWarning
        )
    }

    private fun extractTableAsMarkdown(tableHtml: String, baseUrl: String): String {
        val rowRegex = Regex("<tr\\b[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
        val cellRegex = Regex("<(th|td)\\b[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)
        val rows = rowRegex.findAll(tableHtml).mapNotNull { rowMatch ->
            val cells = cellRegex.findAll(rowMatch.groupValues[1]).map { cellMatch ->
                cleanInlineTextPreservingFormatting(cellMatch.groupValues[2], baseUrl)
                    .replace("|", "\\|")
                    .ifBlank { "-" }
            }.toList()
            cells.takeIf { it.isNotEmpty() }
        }.toList()
        if (rows.isEmpty()) return ""
        val colCount = rows.maxOf { it.size }.coerceAtLeast(1)
        val normalizedRows = rows.map { row ->
            if (row.size == colCount) row else row + List(colCount - row.size) { "-" }
        }
        val header = "| ${normalizedRows.first().joinToString(" | ")} |"
        val separator = "| ${List(colCount) { "---" }.joinToString(" | ")} |"
        val body = normalizedRows.drop(1).joinToString("\n") { "| ${it.joinToString(" | ")} |" }
        return if (body.isBlank()) "$header\n$separator" else "$header\n$separator\n$body"
    }

    private data class JsonLdArticleMetadata(
        val headline: String = "",
        val description: String = "",
        val articleBody: String = "",
        val author: String = "",
        val publisher: String = "",
        val datePublished: String = "",
        val image: String = ""
    )

    private fun extractJsonLdMetadata(html: String): JsonLdArticleMetadata {
        val scriptRegex = Regex(
            "<script\\b[^>]*type=[\"']application/ld\\+json[\"'][^>]*>([\\s\\S]*?)</script>",
            RegexOption.IGNORE_CASE
        )
        var headline = ""
        var description = ""
        var articleBody = ""
        var author = ""
        var publisher = ""
        var datePublished = ""
        var image = ""

        fun inspectElement(elem: com.google.gson.JsonElement?) {
            if (elem == null || elem.isJsonNull) return
            if (elem.isJsonArray) {
                elem.asJsonArray.forEach { inspectElement(it) }
                return
            }
            if (!elem.isJsonObject) return
            val obj = elem.asJsonObject
            if (obj.has("@graph")) {
                inspectElement(obj.get("@graph"))
            }
            if (headline.isBlank()) {
                headline = obj.get("headline")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    .ifBlank { obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty() }
            }
            if (description.isBlank()) {
                description = obj.get("description")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            }
            if (articleBody.isBlank()) {
                articleBody = obj.get("articleBody")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            }
            if (datePublished.isBlank()) {
                datePublished = obj.get("datePublished")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
            }
            if (author.isBlank()) {
                val authorEl = obj.get("author")
                author = when {
                    authorEl == null || authorEl.isJsonNull -> ""
                    authorEl.isJsonPrimitive -> authorEl.asString.trim()
                    authorEl.isJsonObject -> authorEl.asJsonObject.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    authorEl.isJsonArray -> authorEl.asJsonArray.firstOrNull()?.let { first ->
                        if (first.isJsonObject) first.asJsonObject.get("name")?.asString?.trim().orEmpty()
                        else if (first.isJsonPrimitive) first.asString.trim() else ""
                    }.orEmpty()
                    else -> ""
                }
            }
            if (publisher.isBlank()) {
                val pubEl = obj.get("publisher")
                if (pubEl != null && pubEl.isJsonObject) {
                    publisher = pubEl.asJsonObject.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                }
            }
            if (image.isBlank()) {
                val imgEl = obj.get("image")
                image = when {
                    imgEl == null || imgEl.isJsonNull -> ""
                    imgEl.isJsonPrimitive -> imgEl.asString.trim()
                    imgEl.isJsonObject -> imgEl.asJsonObject.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                    imgEl.isJsonArray -> imgEl.asJsonArray.firstOrNull()?.let { first ->
                        if (first.isJsonPrimitive) first.asString.trim()
                        else if (first.isJsonObject) first.asJsonObject.get("url")?.asString?.trim().orEmpty() else ""
                    }.orEmpty()
                    else -> ""
                }
            }
        }

        scriptRegex.findAll(html).forEach { match ->
            val jsonRaw = match.groupValues[1].trim()
            if (jsonRaw.isNotBlank()) {
                runCatching {
                    com.google.gson.JsonParser.parseString(jsonRaw)
                }.getOrNull()?.let { inspectElement(it) }
            }
        }

        return JsonLdArticleMetadata(
            headline = decodeHtmlEntities(headline),
            description = decodeHtmlEntities(description),
            articleBody = decodeHtmlEntities(articleBody),
            author = decodeHtmlEntities(author),
            publisher = decodeHtmlEntities(publisher),
            datePublished = datePublished,
            image = image
        )
    }

    private fun formatPlainBodyToMarkdown(rawBody: String): String {
        val cleaned = rawBody.replace("\r\n", "\n").trim()
        if (cleaned.isBlank()) return ""
        val paragraphs = cleaned.split(Regex("\\n+"))
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
        if (paragraphs.size >= 2) {
            return paragraphs.joinToString("\n")
        }
        return cleaned.split(Regex("(?<=[.!?])\\s+(?=[A-Z0-9])"))
            .chunked(2)
            .joinToString("\n") { it.joinToString(" ").trim() }
            .trim()
    }

    private fun extractMetaContent(html: String, nameOrProp: String): String {
        val pattern = Regex(
            "<meta\\b[^>]*(?:property|name)=[\"']${Regex.escape(nameOrProp)}[\"'][^>]*content=[\"']([^\"']*)[\"'][^>]*>|" +
                "<meta\\b[^>]*content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']${Regex.escape(nameOrProp)}[\"'][^>]*>",
            RegexOption.IGNORE_CASE
        )
        val m = pattern.find(html) ?: return ""
        val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
        return decodeHtmlEntities(raw).trim()
    }

    private fun cleanInlineTextPreservingFormatting(raw: String, baseUrl: String): String {
        val withLinks = Regex("<a\\b[^>]*href=[\"']([^\"']*)[\"'][^>]*>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
            .replace(raw) { m ->
                val resolvedHref = resolveHttpUrl(baseUrl, m.groupValues[1])
                val label = cleanInlineText(m.groupValues[2])
                when {
                    label.isBlank() -> ""
                    resolvedHref.isNotBlank() -> "[$label]($resolvedHref)"
                    else -> label
                }
            }
        val boldNormalized = withLinks
            .replace(Regex("<(?:strong|b)[^>]*>([\\s\\S]*?)</(?:strong|b)>", RegexOption.IGNORE_CASE), "**$1**")
        return cleanInlineText(boldNormalized)
    }

    private fun cleanInlineText(raw: String): String {
        val noTags = raw
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
        return decodeHtmlEntities(noTags)
            .replace(Regex("[ \\t\\r\\n]+"), " ")
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&ndash;", "-")
            .replace("&mdash;", "—")
            .replace("&lsquo;", "'")
            .replace("&rsquo;", "'")
            .replace("&ldquo;", "\"")
            .replace("&rdquo;", "\"")
        out = Regex("&#(\\d+);").replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 32..65535) code.toChar().toString() else ""
        }
        out = Regex("&#x([0-9A-Fa-f]+);").replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 32..65535) code.toChar().toString() else ""
        }
        return out
    }

    private fun resolveHttpUrl(baseUrl: String, candidate: String): String {
        val trimmed = candidate.trim()
        if (trimmed.isBlank() || trimmed.startsWith("data:", ignoreCase = true)) return ""
        val resolved = runCatching {
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else {
                URI(baseUrl.trim()).resolve(trimmed).toString()
            }
        }.getOrDefault("")
        return if (ExternalArticleUtils.isValidHttpUrl(resolved)) resolved else ""
    }

    private fun isNoiseImageUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return lower.contains("favicon") ||
            lower.contains("pixel") ||
            lower.contains("1x1") ||
            lower.contains("doubleclick") ||
            lower.contains("gravatar.com/avatar")
    }

    // =========================================================================
    // PERSISTENT URL FETCH & TRANSLATION CACHE
    // =========================================================================

    fun getCachedFetchedArticle(context: Context?, url: String): ExtractedUrlArticleSnapshot? {
        val key = ExternalArticleUtils.normalizeExternalArticleUrl(url)
            .ifBlank { url.trim().lowercase(Locale.US) }
        if (key.isBlank()) return null
        memoryFetchCache[key]?.let { return it }
        val json = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.getString("$KEY_FETCH_PREFIX$key", null)
            ?: return null
        return runCatching {
            gson.fromJson(json, ExtractedUrlArticleSnapshot::class.java)?.also {
                memoryFetchCache[key] = it
            }
        }.getOrNull()
    }

    private fun cacheFetchedArticle(context: Context?, snapshot: ExtractedUrlArticleSnapshot) {
        if (snapshot.normalizedUrl.isBlank()) return
        memoryFetchCache[snapshot.normalizedUrl] = snapshot
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putString("$KEY_FETCH_PREFIX${snapshot.normalizedUrl}", gson.toJson(snapshot))
            ?.apply()
    }

    private fun buildTranslationCacheKey(contentHash: String, normalizedUrl: String, langCode: String): String {
        val basis = contentHash.ifBlank { normalizedUrl }
        return "${basis}_${normalizeTranslationLanguageCode(langCode)}"
    }

    private fun getCachedTranslation(
        context: Context?,
        contentHash: String,
        normalizedUrl: String,
        langCode: String
    ): CachedTranslatedArticleSegment? {
        val key = buildTranslationCacheKey(contentHash, normalizedUrl, langCode)
        memoryTranslationCache[key]?.let { return it }
        val json = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.getString("$KEY_TRANS_PREFIX$key", null)
            ?: return null
        return runCatching {
            gson.fromJson(json, CachedTranslatedArticleSegment::class.java)?.also {
                memoryTranslationCache[key] = it
            }
        }.getOrNull()
    }

    private fun putCachedTranslation(
        context: Context?,
        segment: CachedTranslatedArticleSegment
    ) {
        if (segment.cacheKey.isBlank()) return
        memoryTranslationCache[segment.cacheKey] = segment
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putString("$KEY_TRANS_PREFIX${segment.cacheKey}", gson.toJson(segment))
            ?.apply()
    }

    suspend fun fetchOriginalArticleIfNeeded(
        context: Context?,
        rawUrl: String,
        existingContent: String = "",
        existingTitle: String = "",
        existingSummary: String = "",
        existingImages: List<String> = emptyList(),
        existingHash: String = "",
        forceRefresh: Boolean = false
    ): Result<ExtractedUrlArticleSnapshot> {
        val normUrl = ExternalArticleUtils.normalizeExternalArticleUrl(rawUrl)
        if (!forceRefresh && existingContent.isNotBlank()) {
            val hash = existingHash.ifBlank { computeContentHash(existingTitle, existingSummary, existingContent) }
            val snap = ExtractedUrlArticleSnapshot(
                normalizedUrl = normUrl.ifBlank { rawUrl.trim() },
                sourceUrl = rawUrl.trim(),
                title = existingTitle,
                summary = existingSummary,
                markdownContent = existingContent,
                imageUrls = existingImages,
                contentHash = hash
            )
            return Result.success(snap)
        }
        if (!forceRefresh) {
            getCachedFetchedArticle(context, rawUrl)?.let { cached ->
                if (cached.markdownContent.isNotBlank()) {
                    return Result.success(cached)
                }
            }
        }
        val htmlRes = fetchHtmlSafely(rawUrl)
        if (htmlRes.isFailure) {
            return Result.failure(htmlRes.exceptionOrNull() ?: IllegalStateException("Failed to load URL"))
        }
        val extracted = extractArticleFromHtml(htmlRes.getOrThrow(), rawUrl)
        cacheFetchedArticle(context, extracted)
        return Result.success(extracted)
    }

    // =========================================================================
    // 2-LANGUAGE FETCH + AUTO-PREPARE PIPELINE (CURRENT AFFAIRS & SYLLABUS URLS)
    // =========================================================================

    suspend fun fetchAndPrepareTranslationsForCurrentAffair(
        context: Context?,
        article: CurrentAffair,
        targetLanguageCodes: List<String>,
        forceRefresh: Boolean = false,
        persistToStore: Boolean = true
    ): Pair<CurrentAffair, UrlArticlePrepareResult> {
        val rawUrl = article.externalUrl.ifBlank { article.sourceUrl.orEmpty() }
        var fetchErr: String? = null
        val snap = if ((article.isExternalArticle || article.content.isBlank()) && ExternalArticleUtils.isValidHttpUrl(rawUrl)) {
            val res = fetchOriginalArticleIfNeeded(
                context = context,
                rawUrl = rawUrl,
                existingContent = article.content,
                existingTitle = article.title,
                existingSummary = article.summary,
                existingImages = (article.articleImages as List<String>?).orEmpty(),
                existingHash = (article.sourceContentHash as String?).orEmpty(),
                forceRefresh = forceRefresh
            )
            if (res.isFailure) {
                fetchErr = res.exceptionOrNull()?.message
                null
            } else {
                res.getOrNull()
            }
        } else {
            null
        }

        val effectiveTitle = article.title.ifBlank { snap?.title.orEmpty() }
        val effectiveSummary = article.summary.ifBlank { snap?.summary.orEmpty() }
        val effectiveContent = when {
            snap != null && (forceRefresh || article.content.isBlank()) && snap.markdownContent.isNotBlank() -> snap.markdownContent
            article.content.isNotBlank() -> article.content
            else -> snap?.markdownContent.orEmpty()
        }
        val newHash = computeContentHash(effectiveTitle, effectiveSummary, effectiveContent)
        val sourceChanged = !article.sourceContentHash.isNullOrBlank() &&
            newHash.isNotBlank() &&
            article.sourceContentHash != newHash

        val titles = (article.localizedTitles as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val summaries = (article.localizedSummaries as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val contents = (article.localizedContents as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val approvals = (article.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (article.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (article.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (article.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()

        titles["en"] = effectiveTitle
        if (effectiveSummary.isNotBlank()) summaries["en"] = effectiveSummary
        if (effectiveContent.isNotBlank()) contents["en"] = effectiveContent
        approvals["en"] = true
        statuses["en"] = TranslationWorkflowStatus.APPROVED.code

        val normUrl = ExternalArticleUtils.normalizeExternalArticleUrl(rawUrl)
        val nonEnglishTargets = targetLanguageCodes
            .filterNot { LanguagePolicyEngine.isRemovedLegacyLanguage(it) }
            .map { normalizeTranslationLanguageCode(it) }
            .filter { it.isNotBlank() && it != "en" }
            .distinct()

        val prepared = mutableListOf<String>()
        val failed = mutableMapOf<String, String>()
        var cacheHits = 0

        for (lang in nonEnglishTargets) {
            val alreadyValidSameHash = !forceRefresh && !sourceChanged &&
                article.hasLocalizedText(lang) &&
                (effectiveTitle.isBlank() || !titles[lang].isNullOrBlank()) &&
                (effectiveContent.isBlank() || !contents[lang].isNullOrBlank()) &&
                article.resolvedTranslationStatus(lang) != TranslationWorkflowStatus.FAILED
            if (alreadyValidSameHash) {
                prepared.add(lang)
                cacheHits++
                continue
            }

            val cachedSeg = if (!forceRefresh) getCachedTranslation(context, newHash, normUrl, lang) else null
            if (cachedSeg != null && cachedSeg.statusCode != TranslationWorkflowStatus.FAILED.code &&
                (effectiveContent.isBlank() || cachedSeg.content.isNotBlank())
            ) {
                if (cachedSeg.title.isNotBlank()) titles[lang] = cachedSeg.title
                if (cachedSeg.summary.isNotBlank()) summaries[lang] = cachedSeg.summary
                if (cachedSeg.content.isNotBlank()) contents[lang] = cachedSeg.content
                statuses[lang] = TranslationWorkflowStatus.PENDING.code
                approvals[lang] = false
                errors.remove(lang)
                prepared.add(lang)
                cacheHits++
                continue
            }

            val outcome = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
                title = effectiveTitle,
                summary = effectiveSummary,
                content = effectiveContent,
                targetLanguageCode = lang
            )
            if (outcome.isSuccess) {
                if (outcome.title.isNotBlank()) titles[lang] = outcome.title
                if (outcome.summary.isNotBlank()) summaries[lang] = outcome.summary
                if (outcome.content.isNotBlank()) contents[lang] = outcome.content
                statuses[lang] = TranslationWorkflowStatus.PENDING.code
                approvals[lang] = false
                errors.remove(lang)
                rejections.remove(lang)
                prepared.add(lang)
                putCachedTranslation(
                    context,
                    CachedTranslatedArticleSegment(
                        cacheKey = buildTranslationCacheKey(newHash, normUrl, lang),
                        languageCode = lang,
                        title = outcome.title,
                        summary = outcome.summary,
                        content = outcome.content,
                        statusCode = TranslationWorkflowStatus.PENDING.code
                    )
                )
            } else {
                val msg = outcome.errorMessage.ifBlank { "Translation failed for $lang" }
                statuses[lang] = TranslationWorkflowStatus.FAILED.code
                approvals[lang] = false
                errors[lang] = msg
                failed[lang] = msg
            }
        }

        val mergedImages = ((article.articleImages as List<String>?).orEmpty() + snap?.imageUrls.orEmpty())
            .filter { ExternalArticleUtils.isValidHttpUrl(it) }
            .distinct()
        val effectiveWarning = when {
            snap?.extractionWarning?.isNotBlank() == true -> snap.extractionWarning
            !fetchErr.isNullOrBlank() && effectiveContent.isBlank() -> fetchErr
            else -> article.extractionWarning
        }.orEmpty()
        val effectivePartial = (snap?.isPartialExtraction == true) ||
            (!fetchErr.isNullOrBlank() && effectiveContent.isBlank()) ||
            article.isPartialExtraction

        val updated = article.copy(
            title = effectiveTitle,
            summary = effectiveSummary,
            content = effectiveContent,
            imageUrl = article.imageUrl?.takeIf { it.isNotBlank() } ?: mergedImages.firstOrNull(),
            articleImages = mergedImages,
            localizedTitles = titles,
            localizedSummaries = summaries,
            localizedContents = contents,
            approvedLanguages = approvals,
            translationStatuses = statuses,
            translationErrors = errors,
            translationRejectionNotes = rejections,
            sourceContentHash = newHash,
            fetchedAt = snap?.fetchedAt ?: article.fetchedAt,
            updatedAt = System.currentTimeMillis(),
            isPartialExtraction = effectivePartial,
            extractionWarning = effectiveWarning
        )
        if (persistToStore) {
            persistCurrentAffair(updated)
        }
        return updated to UrlArticlePrepareResult(
            preparedLanguages = prepared,
            failedLanguages = failed,
            reusedFromCacheCount = cacheHits,
            fetchError = fetchErr,
            isPartialExtraction = effectivePartial,
            extractionWarning = effectiveWarning
        )
    }

    suspend fun fetchAndPrepareTranslationsForWebUrl(
        context: Context?,
        urlModel: WebUrlContentModel,
        targetLanguageCodes: List<String>,
        isUniversalCa: Boolean = false,
        forceRefresh: Boolean = false,
        persistToStore: Boolean = true
    ): Pair<WebUrlContentModel, UrlArticlePrepareResult> {
        val rawUrl = urlModel.normalizedUrl.ifBlank { urlModel.url }
        var fetchErr: String? = null
        val snapRes = fetchOriginalArticleIfNeeded(
            context = context,
            rawUrl = rawUrl,
            existingContent = (urlModel.content as String?).orEmpty(),
            existingTitle = urlModel.title,
            existingSummary = (urlModel.summary as String?).orEmpty(),
            existingImages = (urlModel.articleImages as List<String>?).orEmpty(),
            existingHash = (urlModel.sourceContentHash as String?).orEmpty(),
            forceRefresh = forceRefresh
        )
        val snap = if (snapRes.isSuccess) snapRes.getOrNull() else {
            fetchErr = snapRes.exceptionOrNull()?.message
            null
        }

        val effectiveTitle = urlModel.title.ifBlank { snap?.title.orEmpty() }
        val effectiveSummary = (urlModel.summary as String?).orEmpty().ifBlank { snap?.summary.orEmpty() }
        val baseContent = (urlModel.content as String?).orEmpty()
        val effectiveContent = when {
            snap != null && (forceRefresh || baseContent.isBlank()) && snap.markdownContent.isNotBlank() -> snap.markdownContent
            baseContent.isNotBlank() -> baseContent
            else -> snap?.markdownContent.orEmpty()
        }
        val newHash = computeContentHash(effectiveTitle, effectiveSummary, effectiveContent)
        val oldHash = (urlModel.sourceContentHash as String?).orEmpty()
        val sourceChanged = oldHash.isNotBlank() && newHash.isNotBlank() && oldHash != newHash

        val titles = (urlModel.localizedTitles as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val summaries = (urlModel.localizedSummaries as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val contents = (urlModel.localizedContents as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val approvals = (urlModel.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (urlModel.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (urlModel.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (urlModel.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()

        titles["en"] = effectiveTitle
        if (effectiveSummary.isNotBlank()) summaries["en"] = effectiveSummary
        if (effectiveContent.isNotBlank()) contents["en"] = effectiveContent
        approvals["en"] = true
        statuses["en"] = TranslationWorkflowStatus.APPROVED.code

        val normUrl = ExternalArticleUtils.normalizeExternalArticleUrl(rawUrl)
        val nonEnglishTargets = targetLanguageCodes
            .filterNot { LanguagePolicyEngine.isRemovedLegacyLanguage(it) }
            .map { normalizeTranslationLanguageCode(it) }
            .filter { it.isNotBlank() && it != "en" }
            .distinct()

        val prepared = mutableListOf<String>()
        val failed = mutableMapOf<String, String>()
        var cacheHits = 0

        for (lang in nonEnglishTargets) {
            val alreadyValidSameHash = !forceRefresh && !sourceChanged &&
                urlModel.hasLocalizedText(lang) &&
                (effectiveTitle.isBlank() || !titles[lang].isNullOrBlank()) &&
                (effectiveContent.isBlank() || !contents[lang].isNullOrBlank()) &&
                urlModel.resolvedTranslationStatus(lang) != TranslationWorkflowStatus.FAILED
            if (alreadyValidSameHash) {
                prepared.add(lang)
                cacheHits++
                continue
            }

            val cachedSeg = if (!forceRefresh) getCachedTranslation(context, newHash, normUrl, lang) else null
            if (cachedSeg != null && cachedSeg.statusCode != TranslationWorkflowStatus.FAILED.code &&
                (effectiveContent.isBlank() || cachedSeg.content.isNotBlank())
            ) {
                if (cachedSeg.title.isNotBlank()) titles[lang] = cachedSeg.title
                if (cachedSeg.summary.isNotBlank()) summaries[lang] = cachedSeg.summary
                if (cachedSeg.content.isNotBlank()) contents[lang] = cachedSeg.content
                statuses[lang] = TranslationWorkflowStatus.PENDING.code
                approvals[lang] = false
                errors.remove(lang)
                prepared.add(lang)
                cacheHits++
                continue
            }

            val outcome = EducationalTranslationEngine.translateArticleIntoLanguageAsync(
                title = effectiveTitle,
                summary = effectiveSummary,
                content = effectiveContent,
                targetLanguageCode = lang
            )
            if (outcome.isSuccess) {
                if (outcome.title.isNotBlank()) titles[lang] = outcome.title
                if (outcome.summary.isNotBlank()) summaries[lang] = outcome.summary
                if (outcome.content.isNotBlank()) contents[lang] = outcome.content
                statuses[lang] = TranslationWorkflowStatus.PENDING.code
                approvals[lang] = false
                errors.remove(lang)
                rejections.remove(lang)
                prepared.add(lang)
                putCachedTranslation(
                    context,
                    CachedTranslatedArticleSegment(
                        cacheKey = buildTranslationCacheKey(newHash, normUrl, lang),
                        languageCode = lang,
                        title = outcome.title,
                        summary = outcome.summary,
                        content = outcome.content,
                        statusCode = TranslationWorkflowStatus.PENDING.code
                    )
                )
            } else {
                val msg = outcome.errorMessage.ifBlank { "Translation failed for $lang" }
                statuses[lang] = TranslationWorkflowStatus.FAILED.code
                approvals[lang] = false
                errors[lang] = msg
                failed[lang] = msg
            }
        }

        val mergedImages = ((urlModel.articleImages as List<String>?).orEmpty() + snap?.imageUrls.orEmpty())
            .filter { ExternalArticleUtils.isValidHttpUrl(it) }
            .distinct()
        val effectiveWarning = when {
            snap?.extractionWarning?.isNotBlank() == true -> snap.extractionWarning
            !fetchErr.isNullOrBlank() && effectiveContent.isBlank() -> fetchErr
            else -> urlModel.extractionWarning
        }.orEmpty()
        val effectivePartial = (snap?.isPartialExtraction == true) ||
            (!fetchErr.isNullOrBlank() && effectiveContent.isBlank()) ||
            urlModel.isPartialExtraction

        val updated = urlModel.copy(
            title = effectiveTitle,
            summary = effectiveSummary,
            content = effectiveContent,
            articleImages = mergedImages,
            authorName = urlModel.authorName.ifBlank { snap?.authorName.orEmpty() },
            publishedDate = urlModel.publishedDate.ifBlank { snap?.publishedDate.orEmpty() },
            sourceWebsiteName = urlModel.sourceWebsiteName.ifBlank { snap?.sourceWebsiteName ?: urlModel.sourceHost },
            localizedTitles = titles,
            localizedSummaries = summaries,
            localizedContents = contents,
            approvedLanguages = approvals,
            translationStatuses = statuses,
            translationErrors = errors,
            translationRejectionNotes = rejections,
            sourceContentHash = newHash,
            fetchedAt = snap?.fetchedAt ?: urlModel.fetchedAt,
            updatedAt = System.currentTimeMillis(),
            isPartialExtraction = effectivePartial,
            extractionWarning = effectiveWarning
        )
        val persisted = if (persistToStore && !urlModel.id.startsWith("linked_article_")) {
            persistWebUrl(context, updated, isUniversalCa)
        } else {
            updated
        }
        return persisted to UrlArticlePrepareResult(
            preparedLanguages = prepared,
            failedLanguages = failed,
            reusedFromCacheCount = cacheHits,
            fetchError = fetchErr,
            isPartialExtraction = effectivePartial,
            extractionWarning = effectiveWarning
        )
    }

    // =========================================================================
    // ADMIN VERIFY / EDIT / APPROVE / REJECT / VISIBILITY CONTROLS
    // =========================================================================

    fun saveManualTranslationEditForCurrentAffair(
        article: CurrentAffair,
        languageCode: String,
        title: String,
        summary: String,
        content: String
    ): CurrentAffair {
        val norm = normalizeTranslationLanguageCode(languageCode)
        val titles = (article.localizedTitles as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val summaries = (article.localizedSummaries as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val contents = (article.localizedContents as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val approvals = (article.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (article.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (article.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (article.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()

        titles[norm] = title.trim()
        summaries[norm] = summary.trim()
        contents[norm] = content.trim()
        if (norm == "en") {
            approvals["en"] = true
            statuses["en"] = TranslationWorkflowStatus.APPROVED.code
        } else {
            // Edited non-English translations require explicit Admin approval before publishing to students.
            approvals[norm] = false
            statuses[norm] = TranslationWorkflowStatus.PENDING.code
            errors.remove(norm)
            rejections.remove(norm)
        }
        val updated = article.copy(
            title = if (norm == "en" && title.isNotBlank()) title.trim() else article.title,
            summary = if (norm == "en") summary.trim() else article.summary,
            content = if (norm == "en") content.trim() else article.content,
            localizedTitles = titles,
            localizedSummaries = summaries,
            localizedContents = contents,
            approvedLanguages = approvals,
            translationStatuses = statuses,
            translationErrors = errors,
            translationRejectionNotes = rejections,
            updatedAt = System.currentTimeMillis()
        )
        persistCurrentAffair(updated)
        if (norm != "en") {
            TranslationHistoryManager.recordVersion(
                contentId = updated.id,
                contentType = TranslationContentType.CA_ARTICLE,
                examAppId = updated.appId,
                targetLang = norm,
                titleOrQuestion = title.trim(),
                explanationOrSummary = summary.trim(),
                bodyContent = content.trim(),
                translationStatus = TranslationWorkflowStatus.PENDING_VERIFICATION,
                approvalStatus = "PENDING",
                verifiedBy = "Admin",
                changeSummary = "Manual CA article translation edit saved"
            )
        }
        return updated
    }

    fun verifyAndApproveCurrentAffairTranslation(
        article: CurrentAffair,
        languageCode: String,
        editedTitle: String? = null,
        editedSummary: String? = null,
        editedContent: String? = null
    ): Pair<CurrentAffair, TranslationValidationResult> {
        val norm = normalizeTranslationLanguageCode(languageCode)
        val titles = (article.localizedTitles as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val summaries = (article.localizedSummaries as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val contents = (article.localizedContents as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val approvals = (article.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (article.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (article.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (article.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val publishedMap = (article.publishedTranslationsAt as Map<String, Long>?)?.toMutableMap() ?: mutableMapOf()

        val finalTitle = (editedTitle ?: article.resolveLocalizedTitle(norm, enforceApproval = false)).trim()
        val finalSummary = (editedSummary ?: article.resolveLocalizedSummary(norm, enforceApproval = false)).trim()
        val finalContent = (editedContent ?: article.resolveLocalizedContent(norm, enforceApproval = false)).trim()

        if (norm != "en") {
            val check = validateArticleTranslationAccuracy(
                targetLanguageCode = norm,
                translatedTitle = finalTitle,
                translatedSummary = finalSummary,
                translatedContent = finalContent,
                englishTitle = article.resolveLocalizedTitle("en"),
                englishSummary = article.resolveLocalizedSummary("en"),
                englishContent = article.resolveLocalizedContent("en")
            )
            if (!check.isValid) {
                titles[norm] = finalTitle
                summaries[norm] = finalSummary
                contents[norm] = finalContent
                approvals[norm] = false
                statuses[norm] = TranslationWorkflowStatus.FAILED.code
                errors[norm] = check.errorMessage
                val failedDoc = article.copy(
                    localizedTitles = titles,
                    localizedSummaries = summaries,
                    localizedContents = contents,
                    approvedLanguages = approvals,
                    translationStatuses = statuses,
                    translationErrors = errors,
                    updatedAt = System.currentTimeMillis()
                )
                persistCurrentAffair(failedDoc)
                return failedDoc to check
            }
        }

        titles[norm] = finalTitle
        summaries[norm] = finalSummary
        contents[norm] = finalContent
        approvals[norm] = true
        statuses[norm] = TranslationWorkflowStatus.APPROVED.code
        errors.remove(norm)
        rejections.remove(norm)
        publishedMap[norm] = System.currentTimeMillis()

        val updated = article.copy(
            title = if (norm == "en" && finalTitle.isNotBlank()) finalTitle else article.title,
            summary = if (norm == "en") finalSummary else article.summary,
            content = if (norm == "en") finalContent else article.content,
            localizedTitles = titles,
            localizedSummaries = summaries,
            localizedContents = contents,
            approvedLanguages = approvals,
            translationStatuses = statuses,
            translationErrors = errors,
            translationRejectionNotes = rejections,
            publishedTranslationsAt = publishedMap,
            updatedAt = System.currentTimeMillis()
        )
        persistCurrentAffair(updated)
        if (norm != "en") {
            TranslationMemoryAndGlossaryManager.recordMemory(
                article.resolveLocalizedTitle("en"),
                finalTitle,
                norm,
                "${article.appId}:${article.category}",
                isAdminApproved = true
            )
            TranslationHistoryManager.recordVersion(
                contentId = updated.id,
                contentType = TranslationContentType.CA_ARTICLE,
                examAppId = updated.appId,
                targetLang = norm,
                titleOrQuestion = finalTitle,
                explanationOrSummary = finalSummary,
                bodyContent = finalContent,
                translationStatus = TranslationWorkflowStatus.APPROVED,
                approvalStatus = "APPROVED",
                verifiedBy = "Admin",
                changeSummary = "Approved CA article translation"
            )
        }
        return updated to TranslationValidationResult(true)
    }

    fun rejectCurrentAffairTranslation(
        article: CurrentAffair,
        languageCode: String,
        rejectionNote: String
    ): CurrentAffair {
        val norm = normalizeTranslationLanguageCode(languageCode)
        if (norm == "en") return article
        val approvals = (article.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (article.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (article.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (article.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()

        approvals[norm] = false
        statuses[norm] = TranslationWorkflowStatus.REJECTED.code
        rejections[norm] = rejectionNote.trim().ifBlank { "Rejected during Admin review" }
        errors.remove(norm)
        val updated = article.copy(
            approvedLanguages = approvals,
            translationStatuses = statuses,
            translationRejectionNotes = rejections,
            translationErrors = errors,
            updatedAt = System.currentTimeMillis()
        )
        persistCurrentAffair(updated)
        TranslationHistoryManager.recordVersion(
            contentId = updated.id,
            contentType = TranslationContentType.CA_ARTICLE,
            examAppId = updated.appId,
            targetLang = norm,
            titleOrQuestion = updated.resolveLocalizedTitle(norm, enforceApproval = false),
            explanationOrSummary = updated.resolveLocalizedSummary(norm, enforceApproval = false),
            bodyContent = updated.resolveLocalizedContent(norm, enforceApproval = false),
            translationStatus = TranslationWorkflowStatus.REJECTED,
            approvalStatus = "REJECTED",
            verifiedBy = "Admin",
            changeSummary = rejections[norm].orEmpty()
        )
        return updated
    }

    fun setCurrentAffairTranslationVisibility(
        article: CurrentAffair,
        translationHidden: Boolean,
        hiddenAppIds: List<String> = (article.hiddenAppIdsForTranslation as List<String>?).orEmpty()
    ): CurrentAffair {
        val updated = article.copy(
            translationHidden = translationHidden,
            hiddenAppIdsForTranslation = hiddenAppIds.map { it.trim().lowercase(Locale.US) }.filter { it.isNotBlank() }.distinct(),
            updatedAt = System.currentTimeMillis()
        )
        persistCurrentAffair(updated)
        if (norm != "en") {
            TranslationHistoryManager.recordVersion(
                contentId = updated.id,
                contentType = TranslationContentType.CA_ARTICLE,
                examAppId = updated.appId.ifBlank { SampleData.currentActiveAppId.value },
                targetLang = norm,
                titleOrQuestion = title.trim(),
                explanationOrSummary = summary.trim(),
                bodyContent = content.trim(),
                translationStatus = TranslationWorkflowStatus.PENDING_VERIFICATION,
                approvalStatus = "PENDING",
                verifiedBy = "Admin",
                changeSummary = "Manual CA article translation edit (pending verification)"
            )
        }
        return updated
    }

    fun saveManualTranslationEditForWebUrl(
        context: Context?,
        urlModel: WebUrlContentModel,
        languageCode: String,
        title: String,
        summary: String,
        content: String,
        isUniversalCa: Boolean = false
    ): WebUrlContentModel {
        val norm = normalizeTranslationLanguageCode(languageCode)
        val titles = (urlModel.localizedTitles as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val summaries = (urlModel.localizedSummaries as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val contents = (urlModel.localizedContents as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val approvals = (urlModel.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (urlModel.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (urlModel.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (urlModel.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()

        titles[norm] = title.trim()
        summaries[norm] = summary.trim()
        contents[norm] = content.trim()
        if (norm == "en") {
            approvals["en"] = true
            statuses["en"] = TranslationWorkflowStatus.APPROVED.code
        } else {
            approvals[norm] = false
            statuses[norm] = TranslationWorkflowStatus.PENDING.code
            errors.remove(norm)
            rejections.remove(norm)
        }
        val updated = urlModel.copy(
            title = if (norm == "en" && title.isNotBlank()) title.trim() else urlModel.title,
            summary = if (norm == "en") summary.trim() else urlModel.summary,
            content = if (norm == "en") content.trim() else urlModel.content,
            localizedTitles = titles,
            localizedSummaries = summaries,
            localizedContents = contents,
            approvedLanguages = approvals,
            translationStatuses = statuses,
            translationErrors = errors,
            translationRejectionNotes = rejections,
            updatedAt = System.currentTimeMillis()
        )
        val savedManual = persistWebUrl(context, updated, isUniversalCa)
        if (norm != "en") {
            TranslationHistoryManager.recordVersion(
                contentId = savedManual.id,
                contentType = TranslationContentType.URL_ARTICLE,
                examAppId = savedManual.appId,
                targetLang = norm,
                titleOrQuestion = title.trim(),
                explanationOrSummary = summary.trim(),
                bodyContent = content.trim(),
                translationStatus = TranslationWorkflowStatus.PENDING_VERIFICATION,
                approvalStatus = "PENDING",
                verifiedBy = "Admin",
                changeSummary = "Manual URL article edit saved"
            )
        }
        return savedManual
    }

    fun verifyAndApproveWebUrlTranslation(
        context: Context?,
        urlModel: WebUrlContentModel,
        languageCode: String,
        editedTitle: String? = null,
        editedSummary: String? = null,
        editedContent: String? = null,
        isUniversalCa: Boolean = false
    ): Pair<WebUrlContentModel, TranslationValidationResult> {
        val norm = normalizeTranslationLanguageCode(languageCode)
        val titles = (urlModel.localizedTitles as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val summaries = (urlModel.localizedSummaries as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val contents = (urlModel.localizedContents as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val approvals = (urlModel.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (urlModel.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (urlModel.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (urlModel.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val publishedMap = (urlModel.publishedTranslationsAt as Map<String, Long>?)?.toMutableMap() ?: mutableMapOf()

        val finalTitle = (editedTitle ?: urlModel.resolveLocalizedTitle(norm, enforceApproval = false)).trim()
        val finalSummary = (editedSummary ?: urlModel.resolveLocalizedSummary(norm, enforceApproval = false)).trim()
        val finalContent = (editedContent ?: urlModel.resolveLocalizedContent(norm, enforceApproval = false)).trim()

        if (norm != "en") {
            val check = validateArticleTranslationAccuracy(
                targetLanguageCode = norm,
                translatedTitle = finalTitle,
                translatedSummary = finalSummary,
                translatedContent = finalContent,
                englishTitle = urlModel.resolveLocalizedTitle("en"),
                englishSummary = urlModel.resolveLocalizedSummary("en"),
                englishContent = urlModel.resolveLocalizedContent("en")
            )
            if (!check.isValid) {
                titles[norm] = finalTitle
                summaries[norm] = finalSummary
                contents[norm] = finalContent
                approvals[norm] = false
                statuses[norm] = TranslationWorkflowStatus.FAILED.code
                errors[norm] = check.errorMessage
                val failed = persistWebUrl(
                    context,
                    urlModel.copy(
                        localizedTitles = titles,
                        localizedSummaries = summaries,
                        localizedContents = contents,
                        approvedLanguages = approvals,
                        translationStatuses = statuses,
                        translationErrors = errors,
                        updatedAt = System.currentTimeMillis()
                    ),
                    isUniversalCa
                )
                return failed to check
            }
        }

        titles[norm] = finalTitle
        summaries[norm] = finalSummary
        contents[norm] = finalContent
        approvals[norm] = true
        statuses[norm] = TranslationWorkflowStatus.APPROVED.code
        errors.remove(norm)
        rejections.remove(norm)
        publishedMap[norm] = System.currentTimeMillis()

        val saved = persistWebUrl(
            context,
            urlModel.copy(
                title = if (norm == "en" && finalTitle.isNotBlank()) finalTitle else urlModel.title,
                summary = if (norm == "en") finalSummary else urlModel.summary,
                content = if (norm == "en") finalContent else urlModel.content,
                localizedTitles = titles,
                localizedSummaries = summaries,
                localizedContents = contents,
                approvedLanguages = approvals,
                translationStatuses = statuses,
                translationErrors = errors,
                translationRejectionNotes = rejections,
                publishedTranslationsAt = publishedMap,
                updatedAt = System.currentTimeMillis()
            ),
            isUniversalCa
        )
        if (norm != "en") {
            TranslationMemoryAndGlossaryManager.recordMemory(
                urlModel.resolveLocalizedTitle("en"),
                finalTitle,
                norm,
                urlModel.appId,
                isAdminApproved = true
            )
            TranslationHistoryManager.recordVersion(
                contentId = saved.id,
                contentType = TranslationContentType.URL_ARTICLE,
                examAppId = saved.appId,
                targetLang = norm,
                titleOrQuestion = finalTitle,
                explanationOrSummary = finalSummary,
                bodyContent = finalContent,
                translationStatus = TranslationWorkflowStatus.APPROVED,
                approvalStatus = "APPROVED",
                verifiedBy = "Admin",
                changeSummary = "Approved URL article translation"
            )
        }
        return saved to TranslationValidationResult(true)
    }

    fun rejectWebUrlTranslation(
        context: Context?,
        urlModel: WebUrlContentModel,
        languageCode: String,
        rejectionNote: String,
        isUniversalCa: Boolean = false
    ): WebUrlContentModel {
        val norm = normalizeTranslationLanguageCode(languageCode)
        if (norm == "en") return urlModel
        val approvals = (urlModel.approvedLanguages as Map<String, Boolean>?)?.toMutableMap() ?: mutableMapOf("en" to true)
        val statuses = (urlModel.translationStatuses as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val rejections = (urlModel.translationRejectionNotes as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        val errors = (urlModel.translationErrors as Map<String, String>?)?.toMutableMap() ?: mutableMapOf()
        approvals[norm] = false
        statuses[norm] = TranslationWorkflowStatus.REJECTED.code
        rejections[norm] = rejectionNote.trim().ifBlank { "Rejected during Admin review" }
        errors.remove(norm)
        val saved = persistWebUrl(
            context,
            urlModel.copy(
                approvedLanguages = approvals,
                translationStatuses = statuses,
                translationRejectionNotes = rejections,
                translationErrors = errors,
                updatedAt = System.currentTimeMillis()
            ),
            isUniversalCa
        )
        TranslationHistoryManager.recordVersion(
            contentId = saved.id,
            contentType = TranslationContentType.URL_ARTICLE,
            examAppId = saved.appId,
            targetLang = norm,
            titleOrQuestion = saved.resolveLocalizedTitle(norm, enforceApproval = false),
            explanationOrSummary = saved.resolveLocalizedSummary(norm, enforceApproval = false),
            bodyContent = saved.resolveLocalizedContent(norm, enforceApproval = false),
            translationStatus = TranslationWorkflowStatus.REJECTED,
            approvalStatus = "REJECTED",
            verifiedBy = "Admin",
            changeSummary = rejections[norm].orEmpty()
        )
        return saved
    }

    fun setWebUrlTranslationVisibility(
        context: Context?,
        urlModel: WebUrlContentModel,
        translationHidden: Boolean,
        hiddenAppIds: List<String> = (urlModel.hiddenAppIdsForTranslation as List<String>?).orEmpty(),
        isUniversalCa: Boolean = false
    ): WebUrlContentModel {
        return persistWebUrl(
            context,
            urlModel.copy(
                translationHidden = translationHidden,
                hiddenAppIdsForTranslation = hiddenAppIds.map { it.trim().lowercase(Locale.US) }.filter { it.isNotBlank() }.distinct(),
                updatedAt = System.currentTimeMillis()
            ),
            isUniversalCa
        )
    }

    fun validateArticleTranslationAccuracy(
        targetLanguageCode: String,
        translatedTitle: String,
        translatedSummary: String,
        translatedContent: String,
        englishTitle: String,
        englishSummary: String,
        englishContent: String
    ): TranslationValidationResult {
        val norm = normalizeTranslationLanguageCode(targetLanguageCode)
        if (norm == "en") return TranslationValidationResult(true)
        if (translatedTitle.isBlank() && translatedSummary.isBlank() && translatedContent.isBlank()) {
            return TranslationValidationResult(false, "Translation content is empty.")
        }
        if (translatedTitle.isNotBlank()) {
            val titleCheck = EducationalTranslationEngine.validateTranslationOutput(
                targetLanguageCode = norm,
                translatedText = translatedTitle,
                sourceText = englishTitle
            )
            if (!titleCheck.isValid) {
                return TranslationValidationResult(false, "Title: ${titleCheck.errorMessage}")
            }
        }
        if (translatedSummary.isNotBlank()) {
            val sumCheck = EducationalTranslationEngine.validateTranslationOutput(
                targetLanguageCode = norm,
                translatedText = translatedSummary,
                sourceText = englishSummary
            )
            if (!sumCheck.isValid) {
                return TranslationValidationResult(false, "Summary: ${sumCheck.errorMessage}")
            }
        }
        if (translatedContent.isNotBlank()) {
            val mdLinkRegex = Regex("\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\)")
            val cleanBody = translatedContent.lines()
                .filterNot { it.trim().startsWith("![") }
                .joinToString("\n") { line -> mdLinkRegex.replace(line, "$1") }
                .trim()
            val cleanSource = englishContent.lines()
                .filterNot { it.trim().startsWith("![") }
                .joinToString("\n") { line -> mdLinkRegex.replace(line, "$1") }
                .trim()
            if (cleanBody.isNotBlank()) {
                val bodyCheck = EducationalTranslationEngine.validateTranslationOutput(
                    targetLanguageCode = norm,
                    translatedText = cleanBody,
                    sourceText = cleanSource
                )
                if (!bodyCheck.isValid) {
                    return TranslationValidationResult(false, "Body: ${bodyCheck.errorMessage}")
                }
            }
        }
        return TranslationValidationResult(true)
    }

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun persistCurrentAffair(updated: CurrentAffair) {
        SampleData.upsertCurrentAffairLocalOnly(updated)
        syncScope.launch {
            runCatching {
                FirebaseSyncManager.syncCurrentAffairsArticleToFirestoreAndAwait(updated)
            }
        }
    }

    private fun persistWebUrl(
        context: Context?,
        updated: WebUrlContentModel,
        isUniversalCa: Boolean
    ): WebUrlContentModel {
        return if (isUniversalCa) {
            UniversalCurrentAffairsManager.upsertCurrentAffairsWebsiteUrl(context, updated, syncToCloud = true)
        } else {
            SampleData.updateWebUrlContentInPlace(updated, syncToCloud = true)
        }
    }
}
