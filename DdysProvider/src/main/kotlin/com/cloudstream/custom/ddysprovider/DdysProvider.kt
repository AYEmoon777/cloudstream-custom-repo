package com.cloudstream.custom.ddysprovider

import android.annotation.SuppressLint
import android.icu.text.Transliterator
import android.os.Build
import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Auto-generated CloudStream 3 MainAPI Provider (Zero-CAPTCHA Search + 7-Stage Playback Resolver)
 * Target: https://ddys.run
 * CMS Fingerprint: MacCMS / 苹果CMS
 * Strategy: HTML 源码 DOM 选择器提取
 * Author: AYEmoon777
 */
class DdysProvider : MainAPI() {
    override var mainUrl = "https://ddys.run"
    override var name = "低端影视"
    override var lang = "zh"
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.Cartoon, TvType.AsianDrama)

    private data class PageResult(
        val url: String,
        val text: String,
        val document: Document
    )

    @Volatile
    private var gateCookie: String = ""

    @Volatile
    private var cachedPlayerList: JSONObject? = null

    @Volatile
    private var cachedProxyHomeJson: String? = null

    @Volatile
    private var cachedProxyOfficialSources: Set<String>? = null

    @Volatile
    private var cachedProxyDirectSources: List<String>? = null

    @Volatile
    private var proxyHumanGateAtMs: Long = 0L

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
        "Referer" to "$mainUrl/"
    )

    private val ajaxHeaders = defaultHeaders + mapOf(
        "X-Requested-With" to "XMLHttpRequest",
        "Accept" to "application/json, text/javascript, */*; q=0.01"
    )

    private fun mergeCookiePairs(existing: String, incoming: Iterable<String>): String {
        val map = LinkedHashMap<String, String>()
        fun addPart(raw: String) {
            for (seg in raw.split(";")) {
                val trimmed = seg.trim()
                val eq = trimmed.indexOf('=')
                if (eq > 0) {
                    val k = trimmed.substring(0, eq).trim()
                    val v = trimmed.substring(eq + 1).trim()
                    if (k.isNotBlank() && !k.equals("path", true) && !k.equals("expires", true) &&
                        !k.equals("max-age", true) && !k.equals("domain", true) && !k.equals("samesite", true)
                    ) {
                        map[k] = v
                    }
                }
            }
        }
        if (existing.isNotBlank()) addPart(existing)
        for (item in incoming) {
            val firstSeg = item.substringBefore(";").trim()
            if (firstSeg.contains("=")) addPart(firstSeg)
        }
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun buildRequestHeaders(extra: Map<String, String> = emptyMap()): Map<String, String> {
        val merged = LinkedHashMap<String, String>(defaultHeaders)
        merged.putAll(extra)
        val cookie = gateCookie.trim()
        if (cookie.isNotBlank()) {
            merged["Cookie"] = if (merged["Cookie"].isNullOrBlank()) cookie else mergeCookiePairs(merged["Cookie"] ?: "", listOf(cookie))
        }
        return merged
    }

    private fun extractJsCookieGate(rawHtml: String): String? {
        val html = rawHtml.trim()
        if (html.isEmpty() || html.length > 25000 || html.startsWith("{") || html.startsWith("[")) return null
        if (!Regex("""(?:请输入密码访问|password-container|checkPassword|访问密码|密码验证|accessPassword)""", RegexOption.IGNORE_CASE).containsMatchIn(html)) {
            return null
        }
        Regex("""setCookie\s*\(\s*["']([A-Za-z0-9_.-]{1,40})["']\s*,\s*["']([A-Za-z0-9_.-]{1,80})["']""", RegexOption.IGNORE_CASE)
            .find(html)?.let { m ->
                return "${m.groupValues[1]}=${m.groupValues[2]}"
            }
        Regex("""document\.cookie\s*=\s*["']([A-Za-z0-9_.-]{1,40}=[A-Za-z0-9_.-]{1,80})(?:[;\s"']|$)""", RegexOption.IGNORE_CASE)
            .find(html)?.let { m ->
                return m.groupValues[1]
            }
        return null
    }

    private suspend fun safeGetText(
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
        timeout: Long = 10L
    ): String {
        var resp = app.get(url, headers = buildRequestHeaders(extraHeaders), timeout = timeout)
        if (resp.cookies.isNotEmpty()) {
            gateCookie = mergeCookiePairs(gateCookie, resp.cookies.entries.map { "${it.key}=${it.value}" })
        }
        var txt = resp.text
        val discovered = extractJsCookieGate(txt)
        if (discovered != null && !gateCookie.contains(discovered)) {
            gateCookie = mergeCookiePairs(gateCookie, listOf(discovered))
            resp = app.get(url, headers = buildRequestHeaders(extraHeaders), timeout = timeout)
            txt = resp.text
        }
        return txt
    }

    private suspend fun safeGet(
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
        timeout: Long = 10L
    ): PageResult {
        var resp = app.get(url, headers = buildRequestHeaders(extraHeaders), timeout = timeout)
        if (resp.cookies.isNotEmpty()) {
            gateCookie = mergeCookiePairs(gateCookie, resp.cookies.entries.map { "${it.key}=${it.value}" })
        }
        var txt = resp.text
        val discovered = extractJsCookieGate(txt)
        if (discovered != null && !gateCookie.contains(discovered)) {
            gateCookie = mergeCookiePairs(gateCookie, listOf(discovered))
            resp = app.get(url, headers = buildRequestHeaders(extraHeaders), timeout = timeout)
            txt = resp.text
        }
        return PageResult(resp.url, txt, resp.document)
    }

    private fun solveSimpleMathCaptcha(question: String): Int? {
        val clean = question.replace("（", "(").replace("）", ")").trim()
        val m = Regex("""(-?\d+)\s*([+\-×xX*÷/])\s*(-?\d+)""").find(clean) ?: return null
        val a = m.groupValues[1].toIntOrNull() ?: return null
        val op = m.groupValues[2]
        val b = m.groupValues[3].toIntOrNull() ?: return null
        return when (op) {
            "+" -> a + b
            "-" -> a - b
            "*", "×", "x", "X" -> a * b
            "/", "÷" -> if (b != 0) a / b else null
            else -> null
        }
    }

    /**
     * Solves LocalHumanGate v2 SHA-256 PoW at /turnstile_gate.php (used by tv.lxyy.club and similar
     * SPA aggregator sites) to acquire mv_res_human & mv_search_pass cookies in <100ms.
     */
    private suspend fun ensureProxyHumanGateCookie(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && proxyHumanGateAtMs > 0L && (now - proxyHumanGateAtMs) < 240_000L && gateCookie.contains("mv_search_pass=")) {
            return
        }
        withContext(Dispatchers.IO) {
            try {
                val gateUrl = fixUrl("/turnstile_gate.php")
                val getConn = (URL(gateUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                    for ((k, v) in buildRequestHeaders(mapOf("Accept" to "application/json", "Accept-Encoding" to "identity"))) {
                        setRequestProperty(k, v)
                    }
                }
                val getCode = getConn.responseCode
                val getCookies = getConn.headerFields
                    .filterKeys { it != null && it.equals("set-cookie", ignoreCase = true) }
                    .values.flatten()
                if (getCookies.isNotEmpty()) {
                    gateCookie = mergeCookiePairs(gateCookie, getCookies)
                }
                val body = (if (getCode in 200..299) getConn.inputStream else getConn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.trim().orEmpty()
                getConn.disconnect()
                if (!body.startsWith("{")) return@withContext
                val root = JSONObject(body)
                if (root.optBoolean("verified", false)) {
                    proxyHumanGateAtMs = System.currentTimeMillis()
                    return@withContext
                }
                if (root.optString("mode", "") != "pow") return@withContext
                val ch = root.optJSONObject("challenge") ?: return@withContext
                val salt = ch.optString("salt", "").trim()
                val chId = ch.optString("id", "").trim()
                val sig = ch.optString("sig", "").trim()
                if (salt.isBlank() || chId.isBlank() || sig.isBlank()) return@withContext
                val bits = ch.optInt("bits", 14).coerceIn(12, 22)
                val shift = 32 - bits
                val digest = MessageDigest.getInstance("SHA-256")
                val started = System.currentTimeMillis()
                var nonce = 0
                var solved = false
                while (nonce < 350_000) {
                    val hash = digest.digest("$salt:$nonce".toByteArray(Charsets.UTF_8))
                    val w0 = ((hash[0].toInt() and 0xFF) shl 24) or
                        ((hash[1].toInt() and 0xFF) shl 16) or
                        ((hash[2].toInt() and 0xFF) shl 8) or
                        (hash[3].toInt() and 0xFF)
                    if ((w0 ushr shift) == 0) {
                        solved = true
                        break
                    }
                    nonce++
                }
                if (!solved) return@withContext
                val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                val payload = JSONObject()
                    .put("mode", "pow")
                    .put("id", chId)
                    .put("sig", sig)
                    .put("nonce", nonce)
                    .put("elapsed_ms", elapsed)
                    .toString()
                    .toByteArray(Charsets.UTF_8)

                val postConn = (URL(gateUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 6000
                    readTimeout = 6000
                    for ((k, v) in buildRequestHeaders(
                        mapOf(
                            "Accept" to "application/json",
                            "Accept-Encoding" to "identity",
                            "Content-Type" to "application/json"
                        )
                    )) {
                        setRequestProperty(k, v)
                    }
                    outputStream.use { it.write(payload) }
                }
                val postCode = postConn.responseCode
                val postCookies = postConn.headerFields
                    .filterKeys { it != null && it.equals("set-cookie", ignoreCase = true) }
                    .values.flatten()
                if (postCookies.isNotEmpty()) {
                    gateCookie = mergeCookiePairs(gateCookie, postCookies)
                }
                val postBody = (if (postCode in 200..299) postConn.inputStream else postConn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.trim().orEmpty()
                postConn.disconnect()
                if (postBody.startsWith("{") && JSONObject(postBody).optBoolean("verified", false)) {
                    proxyHumanGateAtMs = System.currentTimeMillis()
                }
            } catch (_: Throwable) {
                // Site may not use LocalHumanGate; continue normally
            }
        }
    }

    private val cardFallbackSelectors = listOf(
        ".stui-vodlist__box, .myui-vodlist__box, .vodlist_item, .fed-list-item",
        ".module-item",
        ".module-card-item",
        ".hl-list-item",
        ".public-list-box",
        ".pack-ykpack",
        ".stui-vodlist__box",
        ".stui-vodlist__media li",
        ".myui-vodlist__box",
        ".myui-vodlist__media li",
        ".vodlist_item",
        ".fed-list-item",
        "article.item",
        ".TPost",
        ".TPostMv",
        ".ml-item",
        ".flw-item",
        ".video-item",
        ".movie-card"
    ).filter { it.isNotBlank() }.distinct()

    private val searchCardSelectors = listOf(
        "",
        ".module-search-item",
        ".module-card-item",
        ".search-item",
        ".result-item",
        ".search-page .result-item",
        ".searchlist_item",
        ".search-list li",
        ".search-result",
        ".search-result-item",
        ".hl-list-item",
        ".public-list-box",
        ".fed-deta-info",
        ".fed-list-deta",
        ".fed-list-item",
        ".stui-vodlist__media li",
        ".myui-vodlist__media li",
        ".pack-ykpack",
        ".vodlist_item",
        ".pic-text-list li",
        ".list-vod li",
        "article.item",
        ".TPost",
        ".TPostMv",
        ".ml-item",
        ".flw-item",
        ".stui-vodlist__box, .myui-vodlist__box, .vodlist_item, .fed-list-item",
        ".module-item",
        ".stui-vodlist__box",
        ".myui-vodlist__box",
        ".video-item",
        ".movie-card"
    ).filter { it.isNotBlank() }.distinct()

    private val playlistContainerSelectors = listOf(
        ".module-play-list-content",
        ".hl-plays-list",
        ".anthology-list-play",
        ".stui-content__playlist",
        ".myui-content__list",
        ".fed-play-item",
        ".episodios",
        ".episode-list",
        ".ep-list",
        ".play-list"
    )

    private val episodeFallbackSelectors = listOf(
        ".module-play-list-link, .stui-content__playlist a, .myui-content__list a",
        ".module-play-list-link",
        ".hl-plays-list a",
        ".anthology-list-play a",
        ".stui-content__playlist a",
        ".myui-content__list a",
        ".fed-play-item a",
        ".episodios a",
        ".episode-list a",
        ".ep-list a",
        ".play-list a",
        "a[href*=\"/vodplay/\"]",
        "a[href*=\"/vod/play/\"]",
        "a[href*=\"/player/\"]",
        "a[href*=\"/play/\"]",
        "a[href*=\"/watch/\"]"
    ).filter { it.isNotBlank() }.distinct()

    private val actionTitleNoiseRegex = Regex(
        """^(?:立即播放|在线播放|马上观看|开始播放|播放|正片|详情|查看详情|影片详情|更多|下载|收藏|watch\s*now|play\s*now|play|watch|details?|more)$""",
        RegexOption.IGNORE_CASE
    )

    private val nonDetailLinkRegex = Regex(
        """/(?:vodtype|vodshow|vodsearch|type|show|cat|category|categories|genre|genres|tag|tags|actor|actors|director|directors|area|region|year|lang|login|signin|signup|register|logout|user|member|account|history|download|app|about|contact|privacy|terms|feedback|gbook|comment|search)(?:/|\?|[-_.]|$)""",
        RegexOption.IGNORE_CASE
    )

    override val mainPage = mainPageOf(
        "/category/dianying.html" to "电影",
        "/category/juji.html" to "剧集",
        "/category/dongman.html" to "动漫",
        "/list/dongman-----------.html" to "最新专题"
    )

    private fun extractCardsFromDocument(
        document: Document,
        preferSearchSelectors: Boolean = false,
        queryHint: String? = null
    ): List<SearchResponse> {
        val selectors = if (preferSearchSelectors) searchCardSelectors else cardFallbackSelectors
        var bestItems: List<SearchResponse> = emptyList()
        var bestMatches = -1

        for (selector in selectors) {
            if (selector.isBlank()) continue
            val elements = try {
                document.select(selector)
            } catch (_: Throwable) {
                continue
            }
            if (elements.isEmpty()) continue
            val mapped = elements
                .filter { it.closest("header, nav, footer") == null }
                .mapNotNull { it.toSearchResult() }
                .distinctBy { it.url.trimEnd('/') }
            if (mapped.isEmpty()) continue

            if (queryHint.isNullOrBlank()) {
                return mapped
            }

            val hits = mapped.count { matchesQuery(it.name, queryHint) }
            if (hits > bestMatches) {
                bestMatches = hits
                bestItems = mapped
                if (hits > 0 && selectors.indexOf(selector) < 22) {
                    return mapped
                }
            }
        }
        return bestItems
    }

    private fun extractVideoLinksFallback(document: Document): List<SearchResponse> {
        val detailPathRegex = Regex("""/(?:voddetail|vod/detail|detail|vodplay|play|watch|movie|film|tv|series|drama|anime|bangumi|video)/""", RegexOption.IGNORE_CASE)
        val results = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()

        for (el in document.select("a[href]")) {
            if (results.size >= 30) break
            if (el.closest("header, nav, footer") != null) continue
            val rawHref = el.attr("href").trim()
            if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", ignoreCase = true)) continue
            if (!detailPathRegex.containsMatchIn(rawHref) || nonDetailLinkRegex.containsMatchIn(rawHref)) continue
            val fullUrl = fixUrl(rawHref)
            val normKey = fullUrl.trimEnd('/')
            if (normKey in seen) continue
            val imgEl = el.selectFirst("img") ?: el.parent()?.selectFirst("img")
            val title = sequenceOf(
                el.attr("title"),
                imgEl?.attr("alt"),
                el.selectFirst("h1, h2, h3, h4, .title, .name")?.text(),
                el.text()
            )
                .mapNotNull { it?.replace(Regex("""\s+"""), " ")?.trim() }
                .firstOrNull { it.length in 2..120 && !actionTitleNoiseRegex.matches(it) }
                ?: continue
            seen.add(normKey)
            val posterUrl = fixUrlNull(
                imgEl?.attr("data-original")
                    ?.ifBlank { imgEl.attr("data-src") }
                    ?.ifBlank { imgEl.attr("data-lazy-src") }
                    ?.ifBlank { imgEl.attr("src") }
            )
            val tvType = inferTvTypeFromHint(title)
            results.add(
                newMovieSearchResponse(title, fullUrl, tvType) {
                    this.posterUrl = posterUrl
                }
            )
        }
        return results
    }

    private fun buildSearchUrl(template: String, rawQuery: String): String {
        val encodedQuery = URLEncoder.encode(rawQuery, "UTF-8")
        val encodedPath = encodedQuery.replace("+", "%20")
        val qIdx = template.indexOf('?')
        val replaced = if (qIdx >= 0) {
            val pathPart = template.substring(0, qIdx).replace("{query}", encodedPath)
            val queryPart = template.substring(qIdx).replace("{query}", encodedQuery)
            pathPart + queryPart
        } else {
            template.replace("{query}", encodedPath)
        }
        return when {
            replaced.startsWith("http") -> replaced
            replaced.startsWith("/") -> "$mainUrl$replaced"
            else -> "$mainUrl/$replaced"
        }
    }

    private fun isRootOnlyUrl(url: String): Boolean {
        val withoutScheme = url.substringAfter("://", url)
        val pathOnly = withoutScheme.substringAfter("/", "").substringBefore("?").trim('/')
        return pathOnly.isEmpty() || pathOnly.equals("index.php", ignoreCase = true) || pathOnly.equals("index.html", ignoreCase = true)
    }

    private fun normalizeSearchText(text: String): String {
        return text.lowercase().replace(Regex("""[\s\p{Punct}：:，,。！!？?·•—–_\-()（）【】\[\]'"]+"""), "")
    }

    private fun matchesQuery(title: String, rawQuery: String): Boolean {
        val tLower = title.lowercase()
        val qLower = rawQuery.lowercase().trim()
        if (qLower.isEmpty()) return false
        if (tLower.contains(qLower)) return true
        val tNorm = normalizeSearchText(title)
        val qNorm = normalizeSearchText(rawQuery)
        if (qNorm.isNotEmpty() && tNorm.contains(qNorm)) return true
        val tokens = qLower.split(Regex("""\s+""")).filter { it.length >= 2 }
        if (tokens.size >= 2 && tokens.all { tok -> tLower.contains(tok) || tNorm.contains(normalizeSearchText(tok)) }) return true
        val cjk = qNorm.filter { it in '\u4e00'..'\u9fff' }
        if (cjk.length >= 4 && tNorm.contains(cjk.substring(0, 3))) return true
        return false
    }

    private fun rankSearchResults(items: List<SearchResponse>, rawQuery: String): List<SearchResponse> {
        val deduped = items.distinctBy { it.url.trimEnd('/') }
        val (matched, others) = deduped.partition { matchesQuery(it.name, rawQuery) }
        return matched + others
    }

    private fun buildDetailUrlFromPattern(vodId: String, patternOverride: String? = null): String {
        val pattern = patternOverride?.takeIf { it.isNotBlank() } ?: "/index.php/vod/detail/id/{id}.html"
        val replaced = when {
            pattern.contains("{id}") -> pattern.replace("{id}", vodId)
            Regex("""/id(?:\.html?)?$""", RegexOption.IGNORE_CASE).containsMatchIn(pattern) ->
                Regex("""/id(\.html?)?$""", RegexOption.IGNORE_CASE).replace(pattern) { m -> "/$vodId${m.groupValues[1]}" }
            else -> "/index.php/vod/detail/id/$vodId.html"
        }
        return fixUrl(replaced)
    }

    private fun inferTvTypeFromHint(hint: String): TvType {
        val lower = hint.lowercase()
        return when {
            lower.contains("动漫") || lower.contains("番剧") || lower.contains("国漫") || lower.contains("日漫") || lower.contains("anime") -> TvType.Anime
            lower.contains("纪录") || lower.contains("documentary") -> TvType.Documentary
            lower.contains("少儿") || lower.contains("卡通") || lower.contains("cartoon") -> TvType.Cartoon
            Regex("""(第\d+[集期季]|更新至|全\d+集|完结|连载|电视剧|连续剧|国产剧|美剧|韩剧|日剧|泰剧|短剧|综艺|s\d{1,2}e\d{1,2}|season\s*\d+|series|tv\s*show)""").containsMatchIn(lower) -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    private fun parseJsonObjectToSearchResponse(
        obj: JSONObject,
        rootUrlPattern: String? = null
    ): SearchResponse? {
        val vodId = obj.optString("vod_id", "").ifBlank { obj.optString("id", "") }.trim()
        val titleObj = obj.optJSONObject("title")
        val rawTitle = sequenceOf(
            obj.optString("vod_name", ""),
            titleObj?.optString("rendered", ""),
            obj.optString("title", ""),
            obj.optString("name", ""),
            obj.optString("videoName", "")
        )
            .mapNotNull { it?.replace(Regex("<[^>]+>"), "")?.replace(Regex("""\s+"""), " ")?.trim() }
            .firstOrNull { it.isNotEmpty() && it.length <= 120 }
            ?: return null

        val rawUrl = sequenceOf(
            obj.optString("url", ""),
            obj.optString("link", ""),
            obj.optString("href", ""),
            obj.optString("detailUrl", ""),
            obj.optString("detail_url", "")
        )
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("javascript:", ignoreCase = true) }

        val finalUrl = when {
            !rawUrl.isNullOrBlank() -> fixUrl(rawUrl)
            vodId.isNotBlank() -> buildDetailUrlFromPattern(vodId, rootUrlPattern)
            else -> return null
        }

        val embeddedPic = obj.optJSONObject("_embedded")
            ?.optJSONArray("wp:featuredmedia")
            ?.optJSONObject(0)
            ?.optString("source_url", "")
        val posterRaw = sequenceOf(
            obj.optString("vod_pic", ""),
            obj.optString("pic", ""),
            obj.optString("poster", ""),
            obj.optString("cover", ""),
            obj.optString("image", ""),
            obj.optString("thumb", ""),
            embeddedPic ?: ""
        ).firstOrNull { it.isNotBlank() }

        val typeHint = listOf(
            obj.optString("type_name", ""),
            obj.optString("vod_remarks", ""),
            obj.optString("@type", ""),
            rawTitle
        ).joinToString(" ")
        val tvType = inferTvTypeFromHint(typeHint)
        return newMovieSearchResponse(rawTitle, finalUrl, tvType) {
            this.posterUrl = fixUrlNull(posterRaw)
        }
    }

    private fun parseJsonSearchResults(rawText: String): List<SearchResponse> {
        val trimmed = rawText.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return emptyList()
        val results = mutableListOf<SearchResponse>()
        var rootUrlPattern: String? = null
        fun collectFromArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length().coerceAtMost(40)) {
                val obj = arr.optJSONObject(i) ?: continue
                parseJsonObjectToSearchResponse(obj, rootUrlPattern)?.let { results.add(it) }
            }
        }
        return try {
            if (trimmed.startsWith("[")) {
                collectFromArray(JSONArray(trimmed))
            } else {
                val root = JSONObject(trimmed)
                val rawRootUrl = root.optString("url", "").trim()
                if (rawRootUrl.isNotBlank() && rawRootUrl.contains("id", ignoreCase = true)) {
                    rootUrlPattern = rawRootUrl
                }
                collectFromArray(root.optJSONArray("list"))
                collectFromArray(root.optJSONArray("data"))
                collectFromArray(root.optJSONArray("results"))
                collectFromArray(root.optJSONArray("items"))
                root.optJSONObject("data")?.let { nested ->
                    collectFromArray(nested.optJSONArray("list"))
                    collectFromArray(nested.optJSONArray("items"))
                    collectFromArray(nested.optJSONArray("results"))
                }
            }
            results.distinctBy { it.url.trimEnd('/') }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun extractEmbeddedJsonSearchResults(document: Document): List<SearchResponse> {
        val found = mutableListOf<SearchResponse>()
        for (script in document.select("script[type=\"application/ld+json\"]")) {
            val txt = script.data().trim()
            if (txt.isEmpty()) continue
            try {
                val root = if (txt.startsWith("{")) JSONObject(txt) else null
                val list = root?.optJSONArray("itemListElement")
                if (list != null) {
                    for (i in 0 until list.length().coerceAtMost(40)) {
                        val entry = list.optJSONObject(i) ?: continue
                        val obj = entry.optJSONObject("item") ?: entry
                        parseJsonObjectToSearchResponse(obj)?.let { found.add(it) }
                    }
                }
            } catch (_: Throwable) {
                // ignore malformed JSON-LD
            }
        }
        val nextData = document.selectFirst("script#__NEXT_DATA__")?.data()?.trim().orEmpty()
        if (nextData.startsWith("{")) {
            found.addAll(collectSearchItemsRecursively(nextData))
        }
        return found.distinctBy { it.url.trimEnd('/') }
    }

    private fun collectSearchItemsRecursively(jsonText: String): List<SearchResponse> {
        val results = mutableListOf<SearchResponse>()
        var visited = 0
        fun walk(node: Any?) {
            if (node == null || visited > 250 || results.size >= 30) return
            visited++
            when (node) {
                is JSONObject -> {
                    val hasTitle = node.has("vod_name") || node.has("videoName") || (node.has("title") && (node.has("url") || node.has("href") || node.has("id") || node.has("vod_id")))
                    if (hasTitle) {
                        parseJsonObjectToSearchResponse(node)?.let { results.add(it) }
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val child = node.opt(k)
                        if (child is JSONObject || child is JSONArray) walk(child)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length().coerceAtMost(35)) {
                        val child = node.opt(i)
                        if (child is JSONObject || child is JSONArray) walk(child)
                    }
                }
            }
        }
        return try {
            walk(JSONObject(jsonText))
            results.distinctBy { it.url.trimEnd('/') }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun extractQueryParam(url: String, key: String): String? {
        val raw = Regex("""[?&]$key=([^&#]+)""").find(url)?.groupValues?.getOrNull(1) ?: return null
        return try {
            URLDecoder.decode(raw, "UTF-8").trim()
        } catch (_: Throwable) {
            raw.trim()
        }
    }

    private suspend fun ensureProxyConfigLoaded() {
        if (cachedProxyOfficialSources != null && cachedProxyDirectSources != null) return
        val official = mutableSetOf("qilin", "fy", "official")
        val directPairs = mutableListOf<Pair<Int, String>>()
        try {
            val cfgUrl = fixUrl("/api/proxy.php?action=config")
            val text = safeGetText(cfgUrl, extraHeaders = ajaxHeaders, timeout = 8L).trim()
            if (text.startsWith("{")) {
                val root = JSONObject(text)
                root.optString("official_source", "").trim().takeIf { it.isNotBlank() }?.let { official.add(it) }
                val sourcesObj = root.optJSONObject("sources")
                if (sourcesObj != null) {
                    val keys = sourcesObj.keys()
                    while (keys.hasNext()) {
                        val srcKey = keys.next()
                        val item = sourcesObj.optJSONObject(srcKey) ?: continue
                        val srcName = item.optString("name", "")
                        val fmt = item.optString("format", "").lowercase()
                        val order = item.optInt("order", 99)
                        val isOff = srcKey in official || srcName.contains("官采") || srcName.contains("官方源")
                        if (isOff && fmt != "xml") {
                            official.add(srcKey)
                        } else {
                            // Prefer 4k/360/dytt/ik/md before jl which can return 403 on some networks
                            val penalty = if (srcKey.equals("jl", ignoreCase = true)) 50 else 0
                            directPairs.add((order + penalty) to srcKey)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall back to default source classification
        }
        cachedProxyOfficialSources = official
        cachedProxyDirectSources = directPairs.sortedBy { it.first }.map { it.second }.distinct()
            .ifEmpty { listOf("mj", "360zy", "dytt", "ik", "md", "jl") }
    }

    private fun parseProxyHomeCategory(
        rawJson: String,
        categoryName: String,
        homeSource: String
    ): List<SearchResponse> {
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{")) return emptyList()
        return try {
            val root = JSONObject(trimmed)
            val categories = root.optJSONObject("categories") ?: return emptyList()
            var arr = categories.optJSONArray(categoryName)
            if (arr == null) {
                val keys = categories.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k.equals(categoryName, ignoreCase = true) || k.contains(categoryName)) {
                        arr = categories.optJSONArray(k)
                        break
                    }
                }
            }
            val list = mutableListOf<SearchResponse>()
            fun collect(itemsArr: JSONArray?) {
                if (itemsArr == null) return
                for (i in 0 until itemsArr.length().coerceAtMost(40)) {
                    val obj = itemsArr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").ifBlank { obj.optString("vod_id", "") }.trim()
                    val title = obj.optString("name", "").ifBlank { obj.optString("vod_name", "") }.trim()
                    if (id.isBlank() || title.isBlank()) continue
                    val src = obj.optString("source", "").trim().ifBlank { homeSource }
                    val detailUrl = fixUrl(
                        "/api/proxy.php?action=detail&source=${URLEncoder.encode(src, "UTF-8")}&id=${URLEncoder.encode(id, "UTF-8")}&title=${URLEncoder.encode(title, "UTF-8")}"
                    )
                    val pic = obj.optString("pic", "").ifBlank { obj.optString("vod_pic", "") }.trim()
                    val hint = listOf(categoryName, obj.optString("type", ""), obj.optString("remarks", ""), title).joinToString(" ")
                    list.add(
                        newMovieSearchResponse(title, detailUrl, inferTvTypeFromHint(hint)) {
                            this.posterUrl = fixUrlNull(pic.ifBlank { null })
                        }
                    )
                }
            }
            if (arr != null) {
                collect(arr)
            } else {
                val keys = categories.keys()
                while (keys.hasNext() && list.size < 30) {
                    collect(categories.optJSONArray(keys.next()))
                }
            }
            list.distinctBy { it.url }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val baseUrl = when {
            request.data.startsWith("http") -> request.data
            request.data.startsWith("/") -> "$mainUrl${request.data}"
            else -> "$mainUrl/${request.data}"
        }
        if (baseUrl.contains("proxy.php", ignoreCase = true) && baseUrl.contains("action=home", ignoreCase = true)) {
            if (page > 1) return newHomePageResponse(request.name, emptyList(), hasNext = false)
            val homeSource = extractQueryParam(baseUrl, "source")?.ifBlank { "qilin" } ?: "qilin"
            val catName = extractQueryParam(baseUrl, "cat")?.ifBlank { request.name } ?: request.name
            val rawJson = cachedProxyHomeJson ?: try {
                val fetched = safeGetText(baseUrl, extraHeaders = ajaxHeaders, timeout = 15L).trim()
                if (fetched.startsWith("{")) {
                    cachedProxyHomeJson = fetched
                }
                fetched
            } catch (_: Throwable) {
                ""
            }
            val items = parseProxyHomeCategory(rawJson, catName, homeSource)
            return newHomePageResponse(request.name, items, hasNext = false)
        }
        val url = if (page <= 1) {
            baseUrl
        } else {
            val sep = if (baseUrl.contains("?")) "&" else "?"
            "$baseUrl${sep}page=$page"
        }
        val items = try {
            val response = safeGet(url, timeout = 12L)
            val rawText = response.text.trim()
            if (rawText.startsWith("{") || rawText.startsWith("[")) {
                parseJsonSearchResults(rawText)
            } else {
                extractCardsFromDocument(response.document, false)
                    .ifEmpty { extractEmbeddedJsonSearchResults(response.document) }
            }
        } catch (_: Throwable) {
            emptyList()
        }
        return newHomePageResponse(request.name, items)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val anchors = if (tagName().equals("a", ignoreCase = true) && hasAttr("href")) {
            listOf(this)
        } else {
            select("a[href]")
        }

        val linkEl = anchors
            .filter { a ->
                val h = a.attr("href").trim()
                h.isNotBlank() &&
                    !h.startsWith("#") &&
                    !h.startsWith("javascript:", ignoreCase = true) &&
                    !nonDetailLinkRegex.containsMatchIn(h)
            }
            .maxByOrNull { a ->
                val h = a.attr("href")
                var s = 1
                if (Regex("""/(?:voddetail|vod/detail|detail)/""", RegexOption.IGNORE_CASE).containsMatchIn(h)) s += 6
                else if (Regex("""/(?:vodplay|player|play|watch|movie|video|tv|series|anime)/""", RegexOption.IGNORE_CASE).containsMatchIn(h)) s += 3
                val t = a.attr("title").trim()
                if (t.isNotBlank() && !actionTitleNoiseRegex.matches(t)) s += 2
                if (a.selectFirst("img") != null || a.hasAttr("data-original")) s += 1
                s
            }
            ?: selectFirst("a[href]")
            ?: return null

        val rawHref = linkEl.attr("href").trim()
        if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", ignoreCase = true)) {
            return null
        }
        val href = fixUrl(rawHref)

        val title = sequenceOf(
            selectFirst(".module-card-item-title, .module-poster-item-title, .hl-item-title, .public-list-subtitle, .Title")?.attr("title"),
            selectFirst(".module-card-item-title, .module-poster-item-title, .hl-item-title, .public-list-subtitle, .Title")?.text(),
            selectFirst(".title a, .stui-vodlist__title a, .myui-vodlist__title a, a[title]")?.attr("title"),
            selectFirst(".title a, .stui-vodlist__title a, .myui-vodlist__title a, a[title]")?.text(),
            linkEl.attr("title"),
            selectFirst("img")?.attr("alt"),
            selectFirst("h1, h2, h3, h4, .title, .name")?.text(),
            linkEl.text()
        )
            .mapNotNull { it?.replace(Regex("""\s+"""), " ")?.trim() }
            .firstOrNull { it.isNotEmpty() && it.length <= 120 && !actionTitleNoiseRegex.matches(it) }
            ?: return null

        val posterEl = selectFirst(".lazyload, img")
            ?: selectFirst(".stui-vodlist__thumb, a.lazyload, img, [data-original]")
        val posterRaw = (posterEl?.attr("data-original")?.ifBlank { posterEl.attr("data-src") }?.ifBlank { posterEl.attr("data-lazy-src") }?.ifBlank { posterEl.attr("src") })
            ?.ifBlank { selectFirst(".stui-vodlist__thumb, a.lazyload, [data-original]")?.attr("data-original") }
            ?.ifBlank { linkEl.attr("data-original") }
        val posterUrl = fixUrlNull(posterRaw)
        val badgeText = selectFirst(".module-item-note, .pic-text, .pic-tag, .quality, .badge, .remarks")?.text().orEmpty()
        val tvType = inferTvTypeFromHint("$title $badgeText")

        return newMovieSearchResponse(title, href, tvType) {
            this.posterUrl = posterUrl
        }
    }

    private suspend fun trySearchMacCmsSuggest(encodedQuery: String): List<SearchResponse> {
        val url = "$mainUrl/index.php/ajax/suggest?mid=1&wd=$encodedQuery&limit=20"
        return try {
            val text = safeGet(url, extraHeaders = ajaxHeaders, timeout = 7L).text.trim()
            parseJsonSearchResults(text)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun trySearchMacCmsJson(encodedQuery: String): List<SearchResponse> {
        val configuredApi = ""
        val apiBase = if (configuredApi.contains("api.php/provide/vod")) {
            configuredApi.substringBefore("?")
        } else {
            "/api.php/provide/vod/"
        }
        val baseFull = when {
            apiBase.startsWith("http") -> apiBase
            apiBase.startsWith("/") -> "$mainUrl$apiBase"
            else -> "$mainUrl/$apiBase"
        }
        val variants = listOf(
            "$baseFull?ac=detail&wd=$encodedQuery",
            "$baseFull?ac=videolist&wd=$encodedQuery"
        )
        for (apiUrl in variants) {
            try {
                val text = safeGet(apiUrl, extraHeaders = ajaxHeaders, timeout = 7L).text.trim()
                val hits = parseJsonSearchResults(text)
                if (hits.isNotEmpty()) return hits
            } catch (_: Throwable) {
                // try next MacCMS JSON variant
            }
        }
        return emptyList()
    }

    private suspend fun trySearchWordPressJson(encodedQuery: String): List<SearchResponse> {
        val urls = listOf(
            "$mainUrl/wp-json/wp/v2/posts?search=$encodedQuery&per_page=20&_embed=1",
            "$mainUrl/wp-json/wp/v2/search?search=$encodedQuery&per_page=20"
        )
        for (apiUrl in urls) {
            try {
                val text = safeGet(apiUrl, extraHeaders = ajaxHeaders, timeout = 7L).text.trim()
                val hits = parseJsonSearchResults(text)
                if (hits.isNotEmpty()) return hits
            } catch (_: Throwable) {
                // continue
            }
        }
        return emptyList()
    }

    private fun isSearchCaptchaHtml(rawText: String): Boolean {
        if (rawText.startsWith("{") || rawText.startsWith("[")) return false
        return Regex(
            """(?:/(?:index\.php/)?verify/index\.html|mac_verify|verify_img|search_verify|请输入验证码|搜索验证码|输入验证码|图形验证码|安全验证|系统安全验证|人机验证|滑块验证|cf-turnstile|g-recaptcha|h-captcha|geetest)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(rawText)
    }

    @SuppressLint("NewApi")
    private fun toPinyinSlugs(rawQuery: String): List<String> {
        val trimmed = rawQuery.trim()
        if (trimmed.isBlank()) return emptyList()
        val slugs = mutableListOf<String>()
        fun push(s: String) {
            val clean = s.lowercase()
                .replace(Regex("""^[-_]+|[-_]+$"""), "")
                .replace(Regex("""-{2,}"""), "-")
            if (clean.length in 2..64 && Regex("""^[a-z0-9][a-z0-9_-]+$""").matches(clean) && clean !in slugs) {
                slugs.add(clean)
            }
        }
        val cnMap = mapOf(
            '一' to "1", '二' to "2", '三' to "3", '四' to "4", '五' to "5",
            '六' to "6", '七' to "7", '八' to "8", '九' to "9", '十' to "10"
        )
        val hasCjk = trimmed.any { it in '\u4e00'..'\u9fff' }
        if (hasCjk) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
            val transliterator = try {
                Transliterator.getInstance("Han-Latin; NFD; [:Nonspacing Mark:] Remove; NFC")
            } catch (_: Throwable) {
                return emptyList()
            }
            fun hanToSlug(input: String): String {
                return transliterator.transliterate(input)
                    .lowercase()
                    .replace(Regex("""[^a-z0-9]+"""), "")
            }
            val normSeason = Regex("""第([一二三四五六七八九十])[季部辑]""").replace(trimmed) { m ->
                cnMap[m.groupValues[1].firstOrNull()] ?: m.groupValues[1]
            }.let { s ->
                Regex("""第(\d+)[季部辑]""").replace(s) { m -> m.groupValues[1] }
            }
            val primary = hanToSlug(normSeason)
            push(primary)
            if (normSeason != trimmed) {
                push(hanToSlug(trimmed))
            }
            val lastChar = trimmed.lastOrNull()
            if (trimmed.length >= 2 && lastChar != null && cnMap.containsKey(lastChar)) {
                push(hanToSlug(trimmed.dropLast(1)) + cnMap[lastChar])
            }
            if (primary.isNotBlank() && !primary.last().isDigit()) {
                push("${primary}2")
                push("${primary}1")
            }
        } else {
            val lower = trimmed.lowercase()
            val joined = lower.replace(Regex("""[^a-z0-9]+"""), "")
            val hyphen = lower.replace(Regex("""[^a-z0-9]+"""), "-").trim('-')
            push(joined)
            push(hyphen)
            if (joined.isNotBlank() && !joined.last().isDigit()) {
                push("${joined}2")
            }
        }
        return slugs.take(4)
    }

    private fun parseDetailPageAsSearchResponse(page: PageResult, fallbackUrl: String): SearchResponse? {
        val raw = page.text.trim()
        if (raw.length < 400 || isSearchCaptchaHtml(raw)) return null
        val doc = page.document
        val htmlTitle = doc.selectFirst("title")?.text()?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
        if (Regex("""^(?:404|error|not found|页面不存在|找不到页面|系统发生错误|出错了)""", RegexOption.IGNORE_CASE).containsMatchIn(htmlTitle)) {
            return null
        }
        val hasDetailSignals =
            doc.selectFirst("a[href*=\"/player/\"], a[href*=\"/vodplay/\"], a[href*=\"/play/\"], .stui-content__playlist, .module-play-list, .stui-content__detail, .module-info-heading") != null ||
                Regex("""(?:详情介绍|主演|导演|立即播放|选集|player_aaaa)""").containsMatchIn(raw)
        if (!hasDetailSignals) return null

        fun cleanTitle(s: String): String = s
            .replace(Regex("""\s+"""), " ")
            .replace(Regex("""(?:详情介绍|剧情介绍|在线观看|免费观看|高清完整版|全集|迅雷下载|百度云|完整版).*$"""), "")
            .replace(Regex("""\s*[-_|｜—–]\s*[^-_|｜—–]{1,30}$"""), "")
            .trim()

        val title = sequenceOf(
            doc.selectFirst(".stui-content__detail h1, .module-info-heading h1, .hl-dc-title, .detail-info h1, h1.title")?.text(),
            doc.selectFirst("meta[property=\"og:title\"]")?.attr("content"),
            doc.selectFirst("main h1, article h1, h1")?.text(),
            htmlTitle
        )
            .mapNotNull { it?.let(::cleanTitle) }
            .firstOrNull { it.length in 1..100 && !actionTitleNoiseRegex.matches(it) }
            ?: return null

        val posterEl = doc.selectFirst(".stui-content__thumb img, .stui-content__thumb a[data-original], .module-info-poster img, .hl-item-thumb, .detail-pic img, img.lazyload, [data-original]")
        val posterRaw = doc.selectFirst("meta[property=\"og:image\"]")?.attr("content")
            ?.ifBlank { posterEl?.attr("data-original") }
            ?.ifBlank { posterEl?.attr("data-src") }
            ?.ifBlank { posterEl?.attr("data-lazy-src") }
            ?.ifBlank { posterEl?.attr("src") }
        val finalUrl = page.url.ifBlank { fallbackUrl }
        val tvType = inferTvTypeFromHint(title)
        return newMovieSearchResponse(title, finalUrl, tvType) {
            this.posterUrl = fixUrlNull(posterRaw)
        }
    }

    private suspend fun tryDirectSlugSearch(rawQuery: String): List<SearchResponse> {
        val slugs = toPinyinSlugs(rawQuery)
        if (slugs.isEmpty()) return emptyList()
        val configuredPattern = "/video/{slug}.html"
        val pattern = if (configuredPattern.contains("{slug}")) configuredPattern else "/video/{slug}.html"
        val results = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        for (slug in slugs) {
            val targetUrl = fixUrl(pattern.replace("{slug}", slug))
            try {
                val page = safeGet(targetUrl, timeout = 6L)
                val item = parseDetailPageAsSearchResponse(page, targetUrl)
                if (item != null) {
                    val key = item.url.trimEnd('/')
                    if (key !in seen) {
                        seen.add(key)
                        results.add(item)
                    }
                }
            } catch (_: Throwable) {
                // slug does not exist on this site, try next variant
            }
        }
        return rankSearchResults(results, rawQuery)
    }

    private suspend fun tryRssSearch(rawQuery: String): List<SearchResponse> {
        val feeds = listOf("$mainUrl/rss.xml", "$mainUrl/index.php/rss/index/page/2.xml")
        val results = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        val itemRegex = Regex("""<item\b[^>]*>([\s\S]*?)</item>""", RegexOption.IGNORE_CASE)
        fun extractTag(block: String, tag: String): String {
            val raw = Regex("""<$tag[^>]*>([\s\S]*?)</$tag>""", RegexOption.IGNORE_CASE)
                .find(block)?.groupValues?.getOrNull(1).orEmpty()
            return raw
                .replace(Regex("""^<!\[CDATA\["""), "")
                .replace(Regex("""\]\]>$"""), "")
                .replace(Regex("<[^>]+>"), "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }
        for (feedUrl in feeds) {
            try {
                val page = safeGet(feedUrl, timeout = 6L)
                val xml = page.text.trim()
                if (xml.isEmpty() || isSearchCaptchaHtml(xml) || !xml.contains("<item", ignoreCase = true)) continue
                for (m in itemRegex.findAll(xml)) {
                    val block = m.groupValues[1]
                    val rawTitle = extractTag(block, "title")
                    val rawLink = extractTag(block, "link")
                    val rawAuthor = extractTag(block, "author")
                    if (rawTitle.isBlank() || rawLink.isBlank()) continue
                    if (!matchesQuery(rawTitle, rawQuery) && !matchesQuery(rawAuthor, rawQuery)) continue
                    // Rewrite foreign mirror host (e.g. www.ddys.vip) to active mainUrl origin
                    val pathOnly = Regex("""^https?://[^/]+""", RegexOption.IGNORE_CASE).replace(rawLink, "")
                    val fullUrl = fixUrl(pathOnly.ifBlank { rawLink })
                    val key = fullUrl.trimEnd('/')
                    if (key in seen) continue
                    seen.add(key)
                    val cleanTitle = rawTitle.replace(Regex("""\s+(?:更新至.*|全\d+集|完结|HD.*|TC.*|蓝光.*)$"""), "").trim().ifBlank { rawTitle }
                    results.add(
                        newMovieSearchResponse(cleanTitle, fullUrl, inferTvTypeFromHint(rawTitle))
                    )
                    if (results.size >= 20) break
                }
                if (results.size >= 8) break
            } catch (_: Throwable) {
                // continue to next RSS page
            }
        }
        return rankSearchResults(results, rawQuery)
    }

    private suspend fun tryPostSearch(rawQuery: String, customEndpoint: String? = null): List<SearchResponse> {
        val postEndpoints = listOfNotNull(
            customEndpoint?.takeIf { it.isNotBlank() && !it.contains("{slug}") }?.let { fixUrl(it.substringBefore("?")) },
            "$mainUrl/search/-------------.html",
            "$mainUrl/index.php/vod/search.html",
            "$mainUrl/search.php",
            "$mainUrl/search"
        ).distinct()
        for (endpoint in postEndpoints) {
            try {
                val response = app.post(
                    endpoint,
                    headers = buildRequestHeaders(),
                    timeout = 8L,
                    data = mapOf(
                        "wd" to rawQuery,
                        "wd" to rawQuery,
                        "searchword" to rawQuery,
                        "keyword" to rawQuery,
                        "q" to rawQuery
                    )
                )
                val rawText = response.text.trim()
                if (isSearchCaptchaHtml(rawText)) continue
                val items = if (rawText.startsWith("{") || rawText.startsWith("[")) {
                    parseJsonSearchResults(rawText)
                } else {
                    extractCardsFromDocument(response.document, true, rawQuery)
                        .ifEmpty { extractEmbeddedJsonSearchResults(response.document) }
                        .ifEmpty { extractVideoLinksFallback(response.document) }
                }
                if (items.isNotEmpty()) return rankSearchResults(items, rawQuery)
            } catch (_: Throwable) {
                // continue
            }
        }
        return emptyList()
    }

    private suspend fun tryCatalogFilterSearch(rawQuery: String): List<SearchResponse> {
        val matched = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()
        val scanUrls = (listOf("$mainUrl/") + mainPage.take(4).map { entry ->
            if (entry.data.startsWith("http")) entry.data else "$mainUrl${entry.data}"
        }).distinct()
        for (url in scanUrls) {
            try {
                if (url.contains("proxy.php", ignoreCase = true) && url.contains("action=home", ignoreCase = true)) {
                    val rawJson = cachedProxyHomeJson ?: safeGetText(url, extraHeaders = ajaxHeaders, timeout = 12L).trim()
                    if (rawJson.startsWith("{")) {
                        cachedProxyHomeJson = rawJson
                        val homeSource = extractQueryParam(url, "source")?.ifBlank { "qilin" } ?: "qilin"
                        val allHomeItems = parseProxyHomeCategory(rawJson, "", homeSource)
                        for (item in allHomeItems) {
                            val key = item.url.trimEnd('/')
                            if (key !in seen && matchesQuery(item.name, rawQuery)) {
                                seen.add(key)
                                matched.add(item)
                            }
                        }
                    }
                    continue
                }
                val page = safeGet(url, timeout = 6L)
                if (isSearchCaptchaHtml(page.text)) continue
                val cards = extractCardsFromDocument(page.document, false)
                    .ifEmpty { extractEmbeddedJsonSearchResults(page.document) }
                for (item in cards) {
                    val key = item.url.trimEnd('/')
                    if (key !in seen && matchesQuery(item.name, rawQuery)) {
                        seen.add(key)
                        matched.add(item)
                    }
                }
            } catch (_: Throwable) {
                // continue scanning next category
            }
        }
        return matched
    }

    private suspend fun fetchProxySearchJson(encodedQuery: String, cachedOnly: Boolean = false): JSONObject? {
        val basePath = "/api/proxy.php?action=search&wd=$encodedQuery&page=1" + if (cachedOnly) "&cached_only=1" else ""
        val searchUrl = fixUrl(basePath)
        val timeoutSec = if (cachedOnly) 10L else 22L
        var text = try {
            safeGetText(searchUrl, extraHeaders = ajaxHeaders, timeout = timeoutSec).trim()
        } catch (_: Throwable) {
            ""
        }
        if (!text.startsWith("{")) {
            // Re-run LocalHumanGate PoW once if non-JSON / challenge HTML returned
            ensureProxyHumanGateCookie(force = true)
            text = try {
                safeGetText(searchUrl, extraHeaders = ajaxHeaders, timeout = timeoutSec).trim()
            } catch (_: Throwable) {
                ""
            }
        }
        if (!text.startsWith("{")) return null
        val root = try {
            JSONObject(text)
        } catch (_: Throwable) {
            return null
        }
        if (root.optBoolean("need_captcha", false)) {
            try {
                val capUrl = fixUrl("/api/proxy.php?action=captcha")
                val capText = safeGetText(capUrl, extraHeaders = ajaxHeaders, timeout = 8L).trim()
                if (capText.startsWith("{")) {
                    val capObj = JSONObject(capText)
                    val token = capObj.optString("token", "").trim()
                    val question = capObj.optString("question", "").trim()
                    val answer = solveSimpleMathCaptcha(question)
                    if (token.isNotBlank() && answer != null) {
                        val retryUrl = fixUrl(
                            "$basePath&captcha=${URLEncoder.encode(token, "UTF-8")}&captcha_answer=$answer"
                        )
                        val retryText = safeGetText(retryUrl, extraHeaders = ajaxHeaders, timeout = timeoutSec).trim()
                        if (retryText.startsWith("{")) {
                            return JSONObject(retryText)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Return original JSON if captcha retry failed
            }
        }
        return root
    }

    private suspend fun trySearchProxyApi(rawQuery: String, encodedQuery: String): List<SearchResponse> {
        ensureProxyHumanGateCookie(force = false)
        val officialSet = cachedProxyOfficialSources ?: setOf("qilin", "fy", "official")
        return try {
            var root = fetchProxySearchJson(encodedQuery, cachedOnly = false)
            var arr = root?.optJSONArray("results")
            if (arr == null || arr.length() == 0) {
                root = fetchProxySearchJson(encodedQuery, cachedOnly = true)
                arr = root?.optJSONArray("results")
            }
            if (arr == null || arr.length() == 0) return emptyList()
            val scored = mutableListOf<Pair<Int, SearchResponse>>()
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length().coerceAtMost(80)) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val rawName = obj.optString("name", "").replace(Regex("""\s+"""), " ").trim()
                val src = obj.optString("source", "").trim().ifBlank { "qilin" }
                if (id.isBlank() || rawName.isBlank()) continue
                val dedupKey = "$src:$id"
                if (dedupKey in seen) continue
                seen.add(dedupKey)

                val srcName = obj.optString("source_name", "").trim()
                val picRaw = if (obj.isNull("pic")) "" else obj.optString("pic", "").trim()
                val pic = if (picRaw.equals("null", ignoreCase = true)) "" else picRaw
                val typeStr = obj.optString("type", "").trim()
                val remarks = obj.optString("remarks", "").trim()
                val displayName = if (srcName.isNotBlank() && !rawName.contains(srcName)) {
                    "$rawName [$srcName]"
                } else {
                    rawName
                }
                val detailUrl = fixUrl(
                    "/api/proxy.php?action=detail&source=${URLEncoder.encode(src, "UTF-8")}&id=${URLEncoder.encode(id, "UTF-8")}&title=${URLEncoder.encode(rawName, "UTF-8")}"
                )
                val tvType = inferTvTypeFromHint("$typeStr $remarks $rawName")
                val resp = newMovieSearchResponse(displayName, detailUrl, tvType) {
                    this.posterUrl = fixUrlNull(pic.ifBlank { null })
                }
                val isOfficial = src in officialSet || srcName.contains("官采") || srcName.contains("官方源")
                var score = 0
                if (matchesQuery(rawName, rawQuery)) score += 1000
                if (!isOfficial) {
                    score += if (src.equals("jl", ignoreCase = true)) 160 else 220
                }
                if (pic.isNotBlank()) score += 20
                scored.add(score to resp)
            }
            scored.sortedByDescending { it.first }.map { it.second }.take(35)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        var fallbackResults: List<SearchResponse> = emptyList()
        var captchaHit = false

        val primarySearchMode = "slug-direct"

        // Stage 0p: Multi-source Proxy Aggregator JSON API (e.g. /api/proxy.php?action=search&wd=...)
        if (primarySearchMode == "proxy-api" || "".contains("proxy.php", ignoreCase = true)) {
            val proxyHits = trySearchProxyApi(trimmed, encoded)
            if (proxyHits.isNotEmpty()) return proxyHits
        }

        // Stage 0a: If extraction verified zero-CAPTCHA direct pinyin/slug detail resolution, run it first!
        if (primarySearchMode == "slug-direct") {
            val slugHits = tryDirectSlugSearch(trimmed)
            val rssHits = tryRssSearch(trimmed)
            val combined = rankSearchResults(slugHits + rssHits, trimmed)
            if (combined.isNotEmpty()) return combined
        }

        // Stage 0b: Fast CAPTCHA-free JSON APIs first for MacCMS / JSON-verified sites
        val primarySuggestHits = trySearchMacCmsSuggest(encoded)
        if (primarySuggestHits.isNotEmpty()) {
            val ranked = rankSearchResults(primarySuggestHits, trimmed)
            if (ranked.any { matchesQuery(it.name, trimmed) }) return ranked
            fallbackResults = ranked
        }
        val primaryJsonHits = trySearchMacCmsJson(encoded)
        if (primaryJsonHits.isNotEmpty()) {
            val ranked = rankSearchResults(primaryJsonHits, trimmed)
            if (ranked.any { matchesQuery(it.name, trimmed) }) return ranked
            if (fallbackResults.isEmpty()) fallbackResults = ranked
        }

        

        // Stage 1: Compact, CMS-prioritized GET HTML/JSON search endpoints (strict 8s timeout)
        val candidateTemplates = listOf(
            "/search/{query}-------------.html",
            "/search/-------------.html",
            "/search/-------------.html?wd={query}",
            "/search/{query}-----.html",
            "/vodsearch/{query}-------------.html",
            "/index.php/vod/search.html?wd={query}",
            "/index.php/vod/search/wd/{query}.html"
        ).distinct()

        for (template in candidateTemplates) {
            val searchUrl = buildSearchUrl(template, trimmed)
            try {
                val page = safeGet(searchUrl, timeout = 8L)
                val rawText = page.text.trim()
                if (isSearchCaptchaHtml(rawText)) {
                    captchaHit = true
                    continue
                }
                val items = if (rawText.startsWith("{") || rawText.startsWith("[")) {
                    parseJsonSearchResults(rawText)
                } else {
                    val doc = page.document
                    extractCardsFromDocument(doc, true, trimmed)
                        .ifEmpty { extractEmbeddedJsonSearchResults(doc) }
                        .ifEmpty { extractVideoLinksFallback(doc) }
                }
                if (items.isNotEmpty()) {
                    val ranked = rankSearchResults(items, trimmed)
                    val hasDirectMatch = ranked.any { matchesQuery(it.name, trimmed) }
                    if (hasDirectMatch) {
                        return ranked
                    }
                    // Ignore root homepage responses when a site ignores ?s= / ?q= params
                    if (!isRootOnlyUrl(searchUrl) && fallbackResults.isEmpty()) {
                        fallbackResults = ranked
                    }
                }
            } catch (_: Throwable) {
                // Continue trying fallback search endpoints
            }
        }

        // Stage 2: MacCMS Suggest + JSON API fallback (if not already probed in Stage 0)
        // MacCMS JSON APIs already checked in Stage 0.

        // Stage 3: WordPress REST API search fallback
        val wpHits = trySearchWordPressJson(encoded)
        if (wpHits.isNotEmpty()) {
            val ranked = rankSearchResults(wpHits, trimmed)
            if (ranked.any { matchesQuery(it.name, trimmed) }) return ranked
            if (fallbackResults.isEmpty()) fallbackResults = ranked
        }

        // Stage 4: POST form search fallback
        val postHits = tryPostSearch(trimmed)
        if (postHits.isNotEmpty()) {
            if (postHits.any { matchesQuery(it.name, trimmed) }) return postHits
            if (fallbackResults.isEmpty()) fallbackResults = postHits
        }

        // Stage 5: Zero-CAPTCHA Direct Pinyin/Slug Detail Resolution + RSS Feed Search
        if (primarySearchMode != "slug-direct" && (fallbackResults.isEmpty() || captchaHit)) {
            val slugHits = tryDirectSlugSearch(trimmed)
            val rssHits = tryRssSearch(trimmed)
            val bypassCombined = rankSearchResults(slugHits + rssHits, trimmed)
            if (bypassCombined.isNotEmpty()) return bypassCombined
        }

        // Stage 6: Non-CAPTCHA homepage & category catalog scan fallback
        if (fallbackResults.isEmpty()) {
            val catalogHits = tryCatalogFilterSearch(trimmed)
            if (catalogHits.isNotEmpty()) return catalogHits
        }

        return fallbackResults
    }

    private fun extractNumericVodId(url: String): String? {
        return Regex("""/(?:vod/detail/id|voddetail|vodplay|vod/play/id|detail|video|movie)/(\d+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1)
            ?: Regex("""[?&]id=(\d+)""").find(url)?.groupValues?.getOrNull(1)
    }

    private suspend fun fetchMacCmsDirectStreams(vodId: String): List<Pair<String, String>> {
        val configuredApi = ""
        val apiBase = if (configuredApi.contains("api.php/provide/vod")) {
            configuredApi.substringBefore("?")
        } else {
            "/api.php/provide/vod/"
        }
        val apiUrl = when {
            apiBase.startsWith("http") -> "$apiBase?ac=detail&ids=$vodId"
            apiBase.startsWith("/") -> "$mainUrl$apiBase?ac=detail&ids=$vodId"
            else -> "$mainUrl/$apiBase?ac=detail&ids=$vodId"
        }
        return try {
            val text = app.get(apiUrl, headers = ajaxHeaders, timeout = 8L).text.trim()
            if (!text.startsWith("{")) return emptyList()
            val item = JSONObject(text).optJSONArray("list")?.optJSONObject(0) ?: return emptyList()
            val playUrlRaw = item.optString("vod_play_url", "")
            val groups = playUrlRaw.split("\u0024\u0024\u0024").map { group ->
                group.split("#").mapIndexedNotNull { idx, part ->
                    val seg = part.split('$')
                    val epName = (if (seg.size >= 2) seg[0] else "第 ${idx + 1} 集").trim().ifBlank { "第 ${idx + 1} 集" }
                    val epUrl = (if (seg.size >= 2) seg[1] else seg[0]).trim()
                    if (epUrl.startsWith("http")) epName to epUrl else null
                }
            }.filter { it.isNotEmpty() }
            // Prefer groups containing direct .m3u8 / .mp4 streams
            groups.firstOrNull { g -> g.any { isDirectMediaUrl(it.second) } }
                ?: groups.firstOrNull()
                ?: emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun tryLoadFromMacCmsApi(url: String): LoadResponse? {
        val vodId = extractNumericVodId(url) ?: return null
        val configuredApi = ""
        val apiBase = if (configuredApi.contains("api.php/provide/vod")) {
            configuredApi.substringBefore("?")
        } else {
            "/api.php/provide/vod/"
        }
        val apiUrl = when {
            apiBase.startsWith("http") -> "$apiBase?ac=detail&ids=$vodId"
            apiBase.startsWith("/") -> "$mainUrl$apiBase?ac=detail&ids=$vodId"
            else -> "$mainUrl/$apiBase?ac=detail&ids=$vodId"
        }
        return try {
            val text = app.get(apiUrl, headers = ajaxHeaders, timeout = 8L).text.trim()
            if (!text.startsWith("{")) return null
            val item = JSONObject(text).optJSONArray("list")?.optJSONObject(0) ?: return null
            val title = item.optString("vod_name", "").trim().ifBlank { return null }
            val poster = fixUrlNull(item.optString("vod_pic", "").trim().ifBlank { null })
            val plot = item.optString("vod_content", "").replace(Regex("<[^>]+>"), "").trim().ifBlank { null }
            val playUrlRaw = item.optString("vod_play_url", "")
            val groups = playUrlRaw.split("\u0024\u0024\u0024").map { group ->
                group.split("#").mapIndexedNotNull { idx, part ->
                    val seg = part.split('$')
                    val epName = (if (seg.size >= 2) seg[0] else "第 ${idx + 1} 集").trim().ifBlank { "第 ${idx + 1} 集" }
                    val epUrl = (if (seg.size >= 2) seg[1] else seg[0]).trim()
                    if (epUrl.startsWith("http")) epName to epUrl else null
                }
            }.filter { it.isNotEmpty() }
            val chosen = groups.firstOrNull { g -> g.any { isDirectMediaUrl(it.second) } }
                ?: groups.firstOrNull()
                ?: return null
            if (chosen.size > 1) {
                val episodes = chosen.mapIndexed { index, (epName, epUrl) ->
                    newEpisode(epUrl) {
                        this.name = epName
                        this.episode = index + 1
                    }
                }
                newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = poster
                    this.plot = plot
                }
            } else {
                newMovieLoadResponse(title, url, TvType.Movie, chosen[0].second) {
                    this.posterUrl = poster
                    this.plot = plot
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchProxyDetailInfo(
        source: String,
        id: String
    ): Triple<JSONObject?, List<Pair<String, String>>, Boolean> {
        val detailApi = fixUrl(
            "/api/proxy.php?action=detail&source=${URLEncoder.encode(source, "UTF-8")}&id=${URLEncoder.encode(id, "UTF-8")}"
        )
        return try {
            val text = safeGetText(detailApi, extraHeaders = ajaxHeaders, timeout = 15L).trim()
            if (!text.startsWith("{")) return Triple(null, emptyList(), false)
            val details = JSONObject(text).optJSONArray("details") ?: return Triple(null, emptyList(), false)
            val item = details.optJSONObject(0) ?: return Triple(null, emptyList(), false)
            val groupsArr = item.optJSONArray("episodes")
            val parsedGroups = mutableListOf<List<Pair<String, String>>>()
            if (groupsArr != null) {
                for (g in 0 until groupsArr.length()) {
                    val gObj = groupsArr.optJSONObject(g) ?: continue
                    val epsArr = gObj.optJSONArray("episodes") ?: continue
                    val eps = mutableListOf<Pair<String, String>>()
                    for (e in 0 until epsArr.length()) {
                        val epObj = epsArr.optJSONObject(e) ?: continue
                        val epName = epObj.optString("name", "").trim().ifBlank { "第 ${e + 1} 集" }
                        val epUrl = epObj.optString("url", "").trim()
                        if (epUrl.startsWith("http")) {
                            eps.add(epName to epUrl)
                        }
                    }
                    if (eps.isNotEmpty()) parsedGroups.add(eps)
                }
            }
            val directGroup = parsedGroups.firstOrNull { g -> g.any { isDirectMediaUrl(it.second) } }
            val chosen = directGroup ?: parsedGroups.firstOrNull() ?: emptyList()
            Triple(item, chosen, directGroup != null)
        } catch (_: Throwable) {
            Triple(null, emptyList(), false)
        }
    }

    private suspend fun tryLoadFromProxyApi(url: String): LoadResponse? {
        val src = extractQueryParam(url, "source")?.ifBlank { "qilin" } ?: "qilin"
        val id = extractQueryParam(url, "id")?.takeIf { it.isNotBlank() } ?: return null
        val hintTitle = extractQueryParam(url, "title").orEmpty()
            .replace(Regex("""\s*\[[^\]]+\]$"""), "")
            .trim()
        ensureProxyConfigLoaded()
        val officialSet = cachedProxyOfficialSources ?: setOf("qilin", "fy", "official")

        val (primaryObj, primaryEps, primaryHasDirect) = fetchProxyDetailInfo(src, id)
        val title = primaryObj?.optString("name", "")?.trim()?.ifBlank { hintTitle } ?: hintTitle
        if (title.isBlank()) return null
        var poster = primaryObj?.optString("pic", "")?.trim().orEmpty()
        var plot = primaryObj?.optString("content", "")?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()

        // Collect playable direct-m3u8 line(s): (sourceLabel, episodes)
        val directLinePacks = mutableListOf<Pair<String, List<Pair<String, String>>>>()
        if (primaryHasDirect && primaryEps.isNotEmpty()) {
            directLinePacks.add(src to primaryEps)
        }

        // If user clicked an official-link item (e.g. from Homepage qilin) or jl (which can 403),
        // automatically cross-search matching direct .m3u8 lines so playback succeeds immediately!
        if (!primaryHasDirect || src.equals("jl", ignoreCase = true)) {
            try {
                val encodedTitle = URLEncoder.encode(title, "UTF-8")
                val searchRoot = fetchProxySearchJson(encodedTitle, cachedOnly = false)
                    ?: fetchProxySearchJson(encodedTitle, cachedOnly = true)
                if (searchRoot != null) {
                    val arr = searchRoot.optJSONArray("results")
                    val altCandidates = mutableListOf<Triple<Int, String, Pair<String, String>>>()
                    val seenSrc = mutableSetOf(src)
                    if (arr != null) {
                        for (i in 0 until arr.length().coerceAtMost(50)) {
                            val cand = arr.optJSONObject(i) ?: continue
                            val cSrc = cand.optString("source", "").trim()
                            val cId = cand.optString("id", "").trim()
                            val cName = cand.optString("name", "").trim()
                            val cSrcName = cand.optString("source_name", "").trim().ifBlank { cSrc }
                            if (cSrc.isBlank() || cId.isBlank() || cSrc in seenSrc) continue
                            if (cSrc in officialSet || cSrcName.contains("官采") || cSrcName.contains("官方源")) continue
                            if (!matchesQuery(cName, title)) continue
                            seenSrc.add(cSrc)
                            val exactBonus = if (normalizeSearchText(cName) == normalizeSearchText(title)) 100 else 0
                            val lineBonus = if (cSrc.equals("jl", ignoreCase = true)) 10 else 50
                            altCandidates.add(Triple(exactBonus + lineBonus, cSrcName, cSrc to cId))
                        }
                    }
                    for ((_, label, pair) in altCandidates.sortedByDescending { it.first }.take(3)) {
                        val (altObj, altEps, altDirect) = fetchProxyDetailInfo(pair.first, pair.second)
                        if (altDirect && altEps.isNotEmpty()) {
                            // Prefer reliable direct lines (mj/360zy/dytt/ik/md) ahead of jl
                            if (src.equals("jl", ignoreCase = true) && !pair.first.equals("jl", ignoreCase = true)) {
                                directLinePacks.add(0, label to altEps)
                            } else {
                                directLinePacks.add(label to altEps)
                            }
                            if (poster.isBlank()) poster = altObj?.optString("pic", "")?.trim().orEmpty()
                            if (plot.isBlank()) plot = altObj?.optString("content", "")?.replace(Regex("<[^>]+>"), "")?.trim().orEmpty()
                            if (directLinePacks.size >= 3) break
                        }
                    }
                }
            } catch (_: Throwable) {
                // Keep whatever episodes we already fetched
            }
        }

        val finalPoster = fixUrlNull(poster.ifBlank { null })
        val finalPlot = plot.ifBlank { null }

        if (directLinePacks.isNotEmpty()) {
            val basePack = directLinePacks.first().second
            val packedEpisodes = basePack.mapIndexed { idx, (epName, epUrl) ->
                val sourcesArr = JSONArray()
                val seenEpUrls = mutableSetOf<String>()
                for ((lineLabel, lineEps) in directLinePacks) {
                    val matchEp = lineEps.getOrNull(idx) ?: if (basePack.size == 1) lineEps.firstOrNull() else null
                    val u = matchEp?.second ?: continue
                    if (u in seenEpUrls) continue
                    seenEpUrls.add(u)
                    sourcesArr.put(JSONObject().put("label", lineLabel).put("url", u))
                }
                val epData = if (sourcesArr.length() > 1) {
                    "proxyplay::" + sourcesArr.toString()
                } else {
                    epUrl
                }
                epName to epData
            }
            return if (packedEpisodes.size > 1) {
                val episodes = packedEpisodes.mapIndexed { index, (epName, epData) ->
                    newEpisode(epData) {
                        this.name = epName
                        this.episode = index + 1
                    }
                }
                newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = finalPoster
                    this.plot = finalPlot
                }
            } else {
                newMovieLoadResponse(title, url, TvType.Movie, packedEpisodes[0].second) {
                    this.posterUrl = finalPoster
                    this.plot = finalPlot
                }
            }
        }

        if (primaryEps.isNotEmpty()) {
            return if (primaryEps.size > 1) {
                val episodes = primaryEps.mapIndexed { index, (epName, epUrl) ->
                    newEpisode(epUrl) {
                        this.name = epName
                        this.episode = index + 1
                    }
                }
                newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = finalPoster
                    this.plot = finalPlot
                }
            } else {
                newMovieLoadResponse(title, url, TvType.Movie, primaryEps[0].second) {
                    this.posterUrl = finalPoster
                    this.plot = finalPlot
                }
            }
        }

        return null
    }

    override suspend fun load(url: String): LoadResponse? {
        if (isDirectMediaUrl(url)) {
            return newMovieLoadResponse(name, url, TvType.Movie, url)
        }
        if (url.contains("proxy.php", ignoreCase = true) && url.contains("action=detail", ignoreCase = true)) {
            tryLoadFromProxyApi(url)?.let { return it }
        }
        val document = try {
            safeGet(url, timeout = 12L).document
        } catch (_: Throwable) {
            return tryLoadFromMacCmsApi(url)
        }
        val title = sequenceOf(
            document.selectFirst(".module-info-heading h1, .stui-content__detail h1, .hl-dc-title, .detail-info h1, .vod-title, h1.title")?.text(),
            document.selectFirst("meta[property=\"og:title\"]")?.attr("content"),
            document.selectFirst("main h1, article h1, h1")?.text(),
            document.selectFirst("title")?.text()?.substringBefore(" - ")?.substringBefore("_")
        )
            .mapNotNull { it?.replace(Regex("""\s+"""), " ")?.trim() }
            .firstOrNull { it.isNotBlank() }
            ?: return tryLoadFromMacCmsApi(url)

        val thumbEl = document.selectFirst(".module-info-poster img, .stui-content__thumb img, .stui-content__thumb a[data-original], .hl-item-thumb, .detail-pic img, img.lazyload, [data-original]")
        val poster = fixUrlNull(
            document.selectFirst("meta[property=\"og:image\"]")?.attr("content")
                ?.ifBlank { thumbEl?.attr("data-original") }
                ?.ifBlank { thumbEl?.attr("data-src") }
                ?.ifBlank { thumbEl?.attr("data-lazy-src") }
                ?.ifBlank { thumbEl?.attr("src") }
        )
        val plot = document.selectFirst("meta[name=\"description\"]")?.attr("content")?.trim()

        // First try structured single-line playlist containers to avoid concatenating 5 duplicate mirror lines
        var episodeElements: List<Element> = emptyList()
        for (containerSel in playlistContainerSelectors) {
            val containers = try {
                document.select(containerSel)
            } catch (_: Throwable) {
                continue
            }
            val bestContainerLinks = containers
                .map { container ->
                    container.select("a[href]").filter { el ->
                        val href = el.attr("href").trim()
                        href.isNotBlank() &&
                            !href.startsWith("#") &&
                            !href.startsWith("javascript:", ignoreCase = true) &&
                            !nonDetailLinkRegex.containsMatchIn(href)
                    }
                }
                .firstOrNull { it.isNotEmpty() }
            if (!bestContainerLinks.isNullOrEmpty()) {
                episodeElements = bestContainerLinks
                break
            }
        }

        // Fallback to flat episode link selectors
        if (episodeElements.isEmpty()) {
            for (sel in episodeFallbackSelectors) {
                if (sel.isBlank()) continue
                val found = try {
                    document.select(sel).filter { el ->
                        val href = el.attr("href").trim()
                        href.isNotBlank() &&
                            !href.startsWith("#") &&
                            !href.startsWith("javascript:", ignoreCase = true) &&
                            !nonDetailLinkRegex.containsMatchIn(href)
                    }
                } catch (_: Throwable) {
                    emptyList()
                }
                if (found.isNotEmpty()) {
                    episodeElements = found
                    break
                }
            }
        }

        val uniqueEpisodes = episodeElements.distinctBy { it.attr("href").trim() }
        if (uniqueEpisodes.size > 1) {
            val episodes = uniqueEpisodes.mapIndexed { index, el ->
                newEpisode(fixUrl(el.attr("href").trim())) {
                    this.name = el.text().trim().ifBlank { "第 ${index + 1} 集" }
                    this.episode = index + 1
                }
            }
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.plot = plot
            }
        } else if (uniqueEpisodes.size == 1) {
            val playUrl = fixUrl(uniqueEpisodes[0].attr("href").trim())
            return newMovieLoadResponse(title, url, TvType.Movie, playUrl) {
                this.posterUrl = poster
                this.plot = plot
            }
        }

        // Fallback to MacCMS JSON detail API if HTML page had no episode links
        tryLoadFromMacCmsApi(url)?.let { return it }

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            this.posterUrl = poster
            this.plot = plot
        }
    }

    private fun isDirectMediaUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".m3u8") ||
            lower.contains(".mp4") ||
            lower.contains(".mpd") ||
            lower.contains(".flv") ||
            lower.contains("/hls/")
    }

    private suspend fun emitStream(
        streamUrl: String,
        refererUrl: String,
        label: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleaned = streamUrl
            .replace("\\/", "/")
            .replace("\\u002F", "/")
            .replace("\\u002f", "/")
            .trim()
        if (!cleaned.startsWith("http")) return
        val type = when {
            cleaned.contains(".m3u8", ignoreCase = true) || cleaned.contains("/hls/", ignoreCase = true) -> ExtractorLinkType.M3U8
            cleaned.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
            else -> ExtractorLinkType.VIDEO
        }
        callback.invoke(
            newExtractorLink(
                source = name,
                name = "$name $label",
                url = cleaned,
                type = type
            ) {
                val hdrs = LinkedHashMap<String, String>()
                hdrs["User-Agent"] = defaultHeaders["User-Agent"] ?: ""
                if (refererUrl.isNotBlank()) {
                    this.referer = refererUrl
                    hdrs["Referer"] = refererUrl
                }
                this.headers = hdrs
            }
        )
    }

    private fun extractPlayerAaaaJson(html: String): JSONObject? {
        val match = Regex("""player_aaaa\s*=\s*(\{[\s\S]*?\})\s*(?:;|</script>)""")
            .find(html)
            ?: Regex("""player_aaaa\s*=\s*(\{[^\n]+\})""").find(html)
            ?: return null
        return try {
            JSONObject(match.groupValues[1])
        } catch (_: Throwable) {
            null
        }
    }

    private fun tryDecodePlayerAaaa(html: String): String? {
        val json = extractPlayerAaaaJson(html) ?: return null
        return try {
            val rawUrl = json.optString("url", "").trim()
            if (rawUrl.isBlank()) return null
            val encrypt = json.optInt("encrypt", 0)
            val decoded = when (encrypt) {
                1 -> URLDecoder.decode(rawUrl, "UTF-8")
                2 -> {
                    val b64 = String(Base64.decode(rawUrl, Base64.DEFAULT), Charsets.UTF_8)
                    try {
                        URLDecoder.decode(b64, "UTF-8")
                    } catch (_: Throwable) {
                        b64
                    }
                }
                else -> rawUrl
            }.replace("\\/", "/").trim()
            decoded.takeIf { it.startsWith("http") }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Resolves MacCMS playerconfig.js custom parser URLs (e.g. ffm3u8 / zy1080_01
     * mapping to /ddcloud/index.php?url=...) so tokenized player_aaaa.url
     * streams resolve directly to .m3u8 without waiting for WebView.
     */
    private suspend fun resolveMacCmsPlayerConfigUrl(html: String, pageUrl: String): String? {
        val json = extractPlayerAaaaJson(html) ?: return null
        val rawUrl = json.optString("url", "").trim()
        val fromKey = json.optString("from", "").trim()
        if (rawUrl.isBlank() || fromKey.isBlank()) return null
        try {
            var playerList = cachedPlayerList
            if (playerList == null) {
                val cfgSrc = Regex("""<script[^>]+src=["']([^"']*playerconfig\.js[^"']*)["']""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.getOrNull(1)
                    ?: "/static/js/playerconfig.js"
                val cfgResp = safeGet(fixUrl(cfgSrc), extraHeaders = mapOf("Referer" to pageUrl), timeout = 8L)
                val listMatch = Regex("""player_list\s*=\s*(\{[\s\S]*?\})\s*;""").find(cfgResp.text)
                    ?: Regex("""player_list\s*=\s*(\{[^\n]+\})""").find(cfgResp.text)
                if (listMatch != null) {
                    playerList = JSONObject(listMatch.groupValues[1])
                    cachedPlayerList = playerList
                }
            }
            val parsePrefix = playerList?.optJSONObject(fromKey)?.optString("parse", "").orEmpty().trim()
                .replace("\\/", "/")
            if (parsePrefix.isNotBlank()) {
                val combined = parsePrefix + rawUrl
                return fixUrl(combined)
            }
        } catch (_: Throwable) {
            // Fall through to iframe / WebView resolver
        }
        return null
    }

    private suspend fun extractStreamsFromHtml(
        html: String,
        document: Document,
        pageUrl: String,
        labelPrefix: String,
        callback: (ExtractorLink) -> Unit
    ): Pair<Boolean, String?> {
        var found = false
        var embedCandidate: String? = null

        // Stage 1: MacCMS player_aaaa JSON (auto URL-decode & Base64-decode)
        tryDecodePlayerAaaa(html)?.let { decoded ->
            if (isDirectMediaUrl(decoded)) {
                emitStream(decoded, pageUrl, "$labelPrefix Auto", callback)
                found = true
            } else {
                embedCandidate = decoded
            }
        }

        // Stage 1b: Legacy CMS vars (var now="...", mac_url="...")
        if (!found) {
            val legacyRegex = Regex("""(?:var\s+now|var\s+vfed|mac_url)\s*=\s*["'](https?:[^"'\s<>]+)["']""")
            legacyRegex.find(html)?.groupValues?.getOrNull(1)?.let { u ->
                if (isDirectMediaUrl(u)) {
                    emitStream(u, pageUrl, "$labelPrefix CMS", callback)
                    found = true
                } else if (embedCandidate == null) {
                    embedCandidate = u
                }
            }
        }

        // Stage 2: HTML5 <video> / <source> tags
        if (!found) {
            val videoSrc = document.selectFirst("video source[src], video[src]")?.attr("src")?.trim()
            if (!videoSrc.isNullOrBlank()) {
                emitStream(fixUrl(videoSrc), pageUrl, "$labelPrefix Video", callback)
                found = true
            }
        }

        // Stage 2b: Direct HLS (.m3u8) / MP4 / MPD URL regex scan
        if (!found) {
            val mediaRegex = Regex("""https?:(?:\\/|/|\\u002[fF]){2}[^"'\s<>]+\.(?:m3u8|mp4|mpd)(?:\?[^"'\s<>]*)?""")
            val emitted = mutableSetOf<String>()
            mediaRegex.findAll(html).forEach { m ->
                if (emitted.size >= 3) return@forEach
                val clean = m.value.replace("\\/", "/").replace("\\u002F", "/").replace("\\u002f", "/")
                if (clean !in emitted && !clean.contains("preview", ignoreCase = true)) {
                    emitted.add(clean)
                    emitStream(clean, pageUrl, "$labelPrefix Direct", callback)
                    found = true
                }
            }
        }

        // Stage 3: Common JSON player config fields (playUrl / streamUrl / hls / file / url)
        if (!found) {
            val keyRegex = Regex("""["'](?:playUrl|play_url|streamUrl|stream_url|hls|hlsUrl|m3u8|file|videoUrl|video_url|source)["']\s*:\s*["'](https?:[^"']+)["']""")
            keyRegex.find(html)?.groupValues?.getOrNull(1)?.let { jsonUrl ->
                if (isDirectMediaUrl(jsonUrl)) {
                    emitStream(jsonUrl, pageUrl, "$labelPrefix Config", callback)
                    found = true
                } else if (embedCandidate == null) {
                    embedCandidate = jsonUrl
                }
            }
        }

        return found to embedCandidate
    }

    private suspend fun inspectEmbedUrl(
        embedUrl: String,
        refererUrl: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (isDirectMediaUrl(embedUrl)) {
            emitStream(embedUrl, refererUrl, "EmbedDirect", callback)
            return true
        }
        val builtInOk = try {
            loadExtractor(embedUrl, refererUrl, subtitleCallback, callback)
        } catch (_: Throwable) {
            false
        }
        if (builtInOk) return true

        // Fetch embed iframe HTML directly and scan for m3u8/mp4/player config
        return try {
            val iframeResp = safeGet(
                embedUrl,
                extraHeaders = mapOf("Referer" to refererUrl),
                timeout = 10L
            )
            val (ok, _) = extractStreamsFromHtml(iframeResp.text, iframeResp.document, embedUrl, "Iframe", callback)
            ok
        } catch (_: Throwable) {
            false
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        // Stage 0p: Multi-line Proxy Aggregator packed episode payload
        if (data.startsWith("proxyplay::")) {
            var emittedAny = false
            try {
                val arr = JSONArray(data.removePrefix("proxyplay::"))
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val epUrl = obj.optString("url", "").trim()
                    val label = obj.optString("label", "线路${i + 1}").trim().ifBlank { "线路${i + 1}" }
                    if (epUrl.startsWith("http") && isDirectMediaUrl(epUrl)) {
                        emitStream(epUrl, "", label, callback)
                        emittedAny = true
                    }
                }
                if (!emittedAny) {
                    for (i in 0 until arr.length().coerceAtMost(3)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val epUrl = obj.optString("url", "").trim()
                        if (epUrl.startsWith("http") && inspectEmbedUrl(epUrl, "$mainUrl/", subtitleCallback, callback)) {
                            emittedAny = true
                            break
                        }
                    }
                }
            } catch (_: Throwable) {
                // Fall through if payload malformed
            }
            if (emittedAny) return true
        }

        // Stage 0: Short-circuit if data is already a direct .m3u8 / .mp4 / .mpd stream URL
        if (isDirectMediaUrl(data)) {
            val isProxySite = "slug-direct" == "proxy-api"
            emitStream(data, if (isProxySite) "" else "$mainUrl/", "Direct", callback)
            return true
        }

        var found = false
        val embedUrls = mutableListOf<String>()

        try {
            val response = safeGet(data, timeout = 12L)
            val html = response.text
            val doc = response.document

            // Stages 1-3: player_aaaa, legacy vars, <video>, direct regex, JSON config
            val (pageFound, playerEmbed) = extractStreamsFromHtml(html, doc, data, "", callback)
            found = pageFound
            if (!playerEmbed.isNullOrBlank()) {
                embedUrls.add(fixUrl(playerEmbed))
            }

            // Stage 3b: MacCMS playerconfig.js parser proxy (e.g. /ddcloud/index.php?url=...)
            if (!found) {
                resolveMacCmsPlayerConfigUrl(html, data)?.let { parseUrl ->
                    if (parseUrl != data && parseUrl !in embedUrls) {
                        embedUrls.add(0, parseUrl)
                    }
                }
            }

            // Collect candidate player iframes (skipping ad/comment/analytics iframes)
            val iframeSkip = Regex("""(google|doubleclick|facebook|twitter|disqus|ads|analytics|beacon|recaptcha)""", RegexOption.IGNORE_CASE)
            val iframeEls = doc.select("iframe[src], video source[src], iframe[src], iframe[data-src]")
            for (iframe in iframeEls) {
                val src = iframe.attr("src").ifBlank { iframe.attr("data-src") }.trim()
                if (src.isBlank() || src.startsWith("about:") || src.startsWith("javascript:")) continue
                if (iframeSkip.containsMatchIn(src)) continue
                val fixed = fixUrl(src)
                if (fixed != data && fixed !in embedUrls) {
                    embedUrls.add(fixed)
                }
            }
        } catch (_: Throwable) {
            // Continue to API & WebView fallbacks
        }

        // Stage 4: Recursive iframe & embed URL inspection (built-in extractors + HTML stream scan)
        if (!found && embedUrls.isNotEmpty()) {
            for (embedUrl in embedUrls.take(3)) {
                if (inspectEmbedUrl(embedUrl, data, subtitleCallback, callback)) {
                    found = true
                    break
                }
            }
        }

        // Stage 5: MacCMS Detail API direct stream fallback
        if (!found) {
            val vodId = extractNumericVodId(data)
            if (vodId != null) {
                val streams = fetchMacCmsDirectStreams(vodId)
                val direct = streams.firstOrNull { isDirectMediaUrl(it.second) } ?: streams.firstOrNull()
                if (direct != null && isDirectMediaUrl(direct.second)) {
                    emitStream(direct.second, data, "API", callback)
                    found = true
                }
            }
        }

        // Stage 6: Headless Android WebView sniffer (handles JS encryption, dynamic tokens & SPA players)
        if (!found) {
            val sniffTargets = (embedUrls.take(1) + listOf(data)).distinct()
            val webViewResolver = WebViewResolver(
                interceptUrl = Regex("""https?://.*(?:\.(?:m3u8|mp4|mpd)(?:\?.*)?|/hls/.*|playlist\.m3u8.*)""", RegexOption.IGNORE_CASE),
                additionalUrls = listOf(
                    Regex("""https?://.*(?:playlist|index|master|chunklist).*\.m3u8.*""", RegexOption.IGNORE_CASE)
                )
            )
            for (target in sniffTargets) {
                try {
                    val resolved = app.get(
                        target,
                        headers = buildRequestHeaders(mapOf("Referer" to data)),
                        interceptor = webViewResolver,
                        timeout = 15L
                    ).url
                    if (resolved != target && resolved != data && resolved.startsWith("http")) {
                        emitStream(resolved, target, "WebView", callback)
                        found = true
                        break
                    }
                } catch (_: Throwable) {
                    // Try next sniff target
                }
            }
        }

        return found
    }
}
