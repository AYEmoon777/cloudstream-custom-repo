package com.cloudstream.custom.kankanyaprovider

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Auto-generated CloudStream 3 MainAPI Provider (Multi-Stage Resilient Resolver)
 * Target: https://kankanya.pro
 * CMS Fingerprint: MacCMS / 苹果CMS
 * Strategy: HTML 源码 DOM 选择器提取
 * Author: AYEmoon777
 */
class KankanyaProvider : MainAPI() {
    override var mainUrl = "https://kankanya.pro"
    override var name = "蛋蛋鸭"
    override var lang = "zh"
    override val hasMainPage = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
        "Referer" to "$mainUrl/"
    )

    private val ajaxHeaders = defaultHeaders + mapOf(
        "X-Requested-With" to "XMLHttpRequest",
        "Accept" to "application/json, text/javascript, */*; q=0.01"
    )

    private val cardFallbackSelectors = listOf(
        ".module-item",
        ".module-card-item",
        ".module-item",
        ".stui-vodlist__media li",
        ".stui-vodlist__box",
        ".myui-vodlist__media li",
        ".myui-vodlist__box",
        ".vodlist_item",
        ".fed-list-item",
        ".search-item",
        ".result-item",
        ".search-list li",
        "article.item",
        ".ml-item",
        ".flw-item",
        ".video-item",
        ".movie-card"
    ).distinct()

    private val searchCardSelectors = listOf(
        ".module-card-item",
        ".search-item",
        ".result-item",
        ".search-list li",
        ".search-result",
        ".stui-vodlist__media li",
        ".myui-vodlist__media li",
        ".fed-list-item",
        ".vodlist_item",
        "article.item",
        ".ml-item",
        ".flw-item",
        ".module-item",
        ".module-item",
        ".stui-vodlist__box",
        ".myui-vodlist__box",
        ".video-item",
        ".movie-card"
    ).distinct()

    private val episodeFallbackSelectors = listOf(
        ".module-play-list-link, .stui-content__playlist a, .myui-content__list a",
        ".module-play-list-link",
        ".stui-content__playlist a",
        ".myui-content__list a",
        ".episodios a",
        ".episode-list a",
        ".ep-list a",
        ".play-list a",
        "a[href*=\"/play/\"]",
        "a[href*=\"/watch/\"]"
    ).distinct()

    override val mainPage = mainPageOf(
        "/type/1.html" to "电影",
        "/type/2.html" to "剧集",
        "/type/3.html" to "综艺",
        "/type/4.html" to "动漫",
        "/label/hot.html" to "热榜RANKING"
    )

    private fun extractCardsFromDocument(
        document: Document,
        preferSearchSelectors: Boolean = false
    ): List<SearchResponse> {
        val selectors = if (preferSearchSelectors) searchCardSelectors else cardFallbackSelectors
        for (selector in selectors) {
            if (selector.isBlank()) continue
            val elements = try {
                document.select(selector)
            } catch (_: Throwable) {
                continue
            }
            if (elements.isEmpty()) continue
            val mapped = elements.mapNotNull { it.toSearchResult() }
            if (mapped.isNotEmpty()) {
                return mapped.distinctBy { it.url.trimEnd('/') }
            }
        }
        return emptyList()
    }

    private fun extractVideoLinksFallback(document: Document): List<SearchResponse> {
        val detailPathRegex = Regex("""/(?:voddetail|vod/detail|detail|vodplay|play|watch|movie|film|tv|series|drama|anime|bangumi|video)/""", RegexOption.IGNORE_CASE)
        val noisePathRegex = Regex("""/(?:login|signin|signup|register|logout|history|download|app|search|vodsearch|vodtype|vodshow|category|cat|genre|tag|user|member|about|contact|privacy|terms)(?:/|\?|\.|$)""", RegexOption.IGNORE_CASE)
        val results = mutableListOf<SearchResponse>()
        val seen = mutableSetOf<String>()

        for (el in document.select("a[href]")) {
            if (results.size >= 30) break
            if (el.closest("header, nav, footer") != null) continue
            val rawHref = el.attr("href").trim()
            if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", ignoreCase = true)) continue
            if (!detailPathRegex.containsMatchIn(rawHref) || noisePathRegex.containsMatchIn(rawHref)) continue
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
                .firstOrNull { it.length in 2..120 }
                ?: continue
            seen.add(normKey)
            val posterUrl = fixUrlNull(
                imgEl?.attr("data-original")
                    ?.ifBlank { imgEl.attr("data-src") }
                    ?.ifBlank { imgEl.attr("data-lazy-src") }
                    ?.ifBlank { imgEl.attr("src") }
            )
            results.add(
                newMovieSearchResponse(title, fullUrl, TvType.Movie) {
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
        if (tokens.size >= 2 && tokens.all { tLower.contains(it) }) return true
        return false
    }

    private fun rankSearchResults(items: List<SearchResponse>, rawQuery: String): List<SearchResponse> {
        val deduped = items.distinctBy { it.url.trimEnd('/') }
        val (matched, others) = deduped.partition { matchesQuery(it.name, rawQuery) }
        return matched + others
    }

    private fun buildMacCmsDetailUrl(vodId: String): String {
        return "$mainUrl/index.php/vod/detail/id/$vodId.html"
    }

    private fun inferTvTypeFromHint(hint: String): TvType {
        val lower = hint.lowercase()
        return when {
            lower.contains("动漫") || lower.contains("番") || lower.contains("anime") -> TvType.Anime
            lower.contains("纪录") || lower.contains("documentary") -> TvType.Documentary
            lower.contains("少儿") || lower.contains("卡通") || lower.contains("cartoon") -> TvType.Cartoon
            lower.contains("剧") || lower.contains("综艺") || lower.contains("series") || lower.contains("tv") -> TvType.TvSeries
            else -> TvType.Movie
        }
    }

    private fun parseJsonObjectToSearchResponse(obj: JSONObject): SearchResponse? {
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
            obj.optString("detailUrl", "")
        )
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("javascript:", ignoreCase = true) }

        val finalUrl = when {
            !rawUrl.isNullOrBlank() -> fixUrl(rawUrl)
            vodId.isNotBlank() -> buildMacCmsDetailUrl(vodId)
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

        val typeHint = obj.optString("type_name", "").ifBlank { obj.optString("@type", "") }
        val tvType = inferTvTypeFromHint(typeHint)
        return newMovieSearchResponse(rawTitle, finalUrl, tvType) {
            this.posterUrl = fixUrlNull(posterRaw)
        }
    }

    private fun parseJsonSearchResults(rawText: String): List<SearchResponse> {
        val trimmed = rawText.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return emptyList()
        val results = mutableListOf<SearchResponse>()
        fun collectFromArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length().coerceAtMost(40)) {
                val obj = arr.optJSONObject(i) ?: continue
                parseJsonObjectToSearchResponse(obj)?.let { results.add(it) }
            }
        }
        return try {
            if (trimmed.startsWith("[")) {
                collectFromArray(JSONArray(trimmed))
            } else {
                val root = JSONObject(trimmed)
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

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val baseUrl = when {
            request.data.startsWith("http") -> request.data
            request.data.startsWith("/") -> "$mainUrl${request.data}"
            else -> "$mainUrl/${request.data}"
        }
        val url = if (page <= 1) {
            baseUrl
        } else {
            val sep = if (baseUrl.contains("?")) "&" else "?"
            "$baseUrl${sep}page=$page"
        }
        val items = try {
            val response = app.get(url, headers = defaultHeaders)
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
        val linkEl = selectFirst("a[href*=\"/voddetail/\"], a[href*=\"/vod/detail/\"], a[href*=\"/detail/\"], a[href*=\"/vodplay/\"], a[href*=\"/play/\"], a[href*=\"/watch/\"], a[href*=\"/movie/\"], a[href*=\"/video/\"]")
            ?: if (tagName().equals("a", ignoreCase = true) && hasAttr("href")) {
                this
            } else {
                selectFirst("a[href]") ?: selectFirst("a[href]")
            }
            ?: return null

        val rawHref = linkEl.attr("href").trim()
        if (rawHref.isBlank() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", ignoreCase = true)) {
            return null
        }
        val href = fixUrl(rawHref)

        val title = sequenceOf(
            selectFirst(".module-poster-item-title, .module-card-item-title, a[title]")?.attr("title"),
            selectFirst(".module-poster-item-title, .module-card-item-title, a[title]")?.text(),
            linkEl.attr("title"),
            selectFirst("img")?.attr("alt"),
            selectFirst("h1, h2, h3, h4, .title, .name, .module-card-item-title")?.text(),
            linkEl.text()
        )
            .mapNotNull { it?.replace(Regex("""\s+"""), " ")?.trim() }
            .firstOrNull { it.isNotEmpty() && it.length <= 120 }
            ?: return null

        val posterEl = selectFirst("img") ?: selectFirst("img")
        val posterUrl = fixUrlNull(posterEl?.attr("data-original")?.ifBlank { posterEl.attr("data-src") }?.ifBlank { posterEl.attr("data-lazy-src") }?.ifBlank { posterEl.attr("src") })

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = posterUrl
        }
    }

    private suspend fun trySearchMacCmsSuggest(encodedQuery: String): List<SearchResponse> {
        val url = "$mainUrl/index.php/ajax/suggest?mid=1&wd=$encodedQuery&limit=20"
        return try {
            val text = app.get(url, headers = ajaxHeaders).text.trim()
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
        val apiUrl = when {
            apiBase.startsWith("http") -> "$apiBase?ac=videolist&wd=$encodedQuery"
            apiBase.startsWith("/") -> "$mainUrl$apiBase?ac=videolist&wd=$encodedQuery"
            else -> "$mainUrl/$apiBase?ac=videolist&wd=$encodedQuery"
        }
        return try {
            val text = app.get(apiUrl, headers = ajaxHeaders).text.trim()
            parseJsonSearchResults(text)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private suspend fun trySearchWordPressJson(encodedQuery: String): List<SearchResponse> {
        val urls = listOf(
            "$mainUrl/wp-json/wp/v2/posts?search=$encodedQuery&per_page=20&_embed=1",
            "$mainUrl/wp-json/wp/v2/search?search=$encodedQuery&per_page=20"
        )
        for (apiUrl in urls) {
            try {
                val text = app.get(apiUrl, headers = ajaxHeaders).text.trim()
                val hits = parseJsonSearchResults(text)
                if (hits.isNotEmpty()) return hits
            } catch (_: Throwable) {
                // continue
            }
        }
        return emptyList()
    }

    private suspend fun tryPostSearch(rawQuery: String): List<SearchResponse> {
        val postEndpoints = listOf(
            "$mainUrl/index.php/vod/search.html",
            "$mainUrl/search.php",
            "$mainUrl/search"
        )
        for (endpoint in postEndpoints) {
            try {
                val response = app.post(
                    endpoint,
                    headers = defaultHeaders,
                    data = mapOf(
                        "wd" to rawQuery,
                        "searchword" to rawQuery,
                        "keyword" to rawQuery,
                        "q" to rawQuery
                    )
                )
                val rawText = response.text.trim()
                val items = if (rawText.startsWith("{") || rawText.startsWith("[")) {
                    parseJsonSearchResults(rawText)
                } else {
                    extractCardsFromDocument(response.document, true)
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

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        var fallbackResults: List<SearchResponse> = emptyList()

        // Stage 0: For MacCMS / JSON API sources, prefer fast structured JSON search first
        val primaryJsonHits = trySearchMacCmsJson(encoded)
        if (primaryJsonHits.isNotEmpty()) {
            val ranked = rankSearchResults(primaryJsonHits, trimmed)
            if (ranked.any { matchesQuery(it.name, trimmed) }) return ranked
            fallbackResults = ranked
        }
        val primarySuggestHits = trySearchMacCmsSuggest(encoded)
        if (primarySuggestHits.isNotEmpty()) {
            val ranked = rankSearchResults(primarySuggestHits, trimmed)
            if (ranked.any { matchesQuery(it.name, trimmed) }) return ranked
            if (fallbackResults.isEmpty()) fallbackResults = ranked
        }

        // Stage 1: Try primary extracted search URL template + common Chinese/English CMS search endpoints
        val candidateTemplates = listOf(
            "/search/-------------.html?wd={query}",
            "/index.php/vod/search.html?wd={query}",
            "/vodsearch/{query}-------------.html",
            "/vodsearch/-------------.html?wd={query}",
            "/index.php/vod/search/wd/{query}.html",
            "/search.php?searchword={query}",
            "/search?q={query}",
            "/search?keyword={query}",
            "/search?wd={query}",
            "/search/{query}",
            "/?s={query}"
        )
            .filterNot { it.contains("api.php/provide/vod") }
            .distinct()

        for (template in candidateTemplates) {
            val searchUrl = buildSearchUrl(template, trimmed)
            try {
                val response = app.get(searchUrl, headers = defaultHeaders)
                val rawText = response.text.trim()
                val items = if (rawText.startsWith("{") || rawText.startsWith("[")) {
                    parseJsonSearchResults(rawText)
                } else {
                    val doc = response.document
                    extractCardsFromDocument(doc, true)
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

        // Stage 2: MacCMS Suggest + JSON API fallback (catches sites where HTML search is blocked or JS-only)
        // Already probed MacCMS JSON/Suggest in Stage 0.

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

        return fallbackResults
    }

    private suspend fun tryLoadFromMacCmsApi(url: String): LoadResponse? {
        val vodId = Regex("""/(?:vod/detail/id|voddetail)/(\d+)""").find(url)?.groupValues?.getOrNull(1)
            ?: return null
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
            val text = app.get(apiUrl, headers = ajaxHeaders).text.trim()
            if (!text.startsWith("{")) return null
            val item = JSONObject(text).optJSONArray("list")?.optJSONObject(0) ?: return null
            val title = item.optString("vod_name", "").trim().ifBlank { return null }
            val poster = fixUrlNull(item.optString("vod_pic", "").trim().ifBlank { null })
            val plot = item.optString("vod_content", "").replace(Regex("<[^>]+>"), "").trim().ifBlank { null }
            val playUrlRaw = item.optString("vod_play_url", "")
            val episodes = mutableListOf<Episode>()
            playUrlRaw.split("\u0024\u0024\u0024").forEach { group ->
                if (episodes.isNotEmpty()) return@forEach
                group.split("#").forEachIndexed { idx, part ->
                    val seg = part.split('$')
                    val epName = if (seg.size >= 2) seg[0].trim() else "第 ${idx + 1} 集"
                    val epUrl = (if (seg.size >= 2) seg[1] else seg[0]).trim()
                    if (epUrl.startsWith("http")) {
                        episodes.add(
                            newEpisode(epUrl) {
                                this.name = epName.ifBlank { "第 ${idx + 1} 集" }
                                this.episode = idx + 1
                            }
                        )
                    }
                }
            }
            if (episodes.size > 1) {
                newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                    this.posterUrl = poster
                    this.plot = plot
                }
            } else if (episodes.size == 1) {
                newMovieLoadResponse(title, url, TvType.Movie, episodes[0].data) {
                    this.posterUrl = poster
                    this.plot = plot
                }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.contains(".m3u8", ignoreCase = true) || url.contains(".mp4", ignoreCase = true)) {
            return newMovieLoadResponse(name, url, TvType.Movie, url)
        }
        val document = try {
            app.get(url, headers = defaultHeaders).document
        } catch (_: Throwable) {
            return tryLoadFromMacCmsApi(url)
        }
        val title = document.selectFirst("h1, .module-info-heading h1, .stui-content__detail h1, title")
            ?.text()?.trim()?.ifBlank { null }
            ?: return tryLoadFromMacCmsApi(url)
        val poster = fixUrlNull(
            document.selectFirst("meta[property=og:image]")?.attr("content")
                ?.ifBlank { document.selectFirst(".module-info-poster img, .stui-content__thumb img")?.attr("data-original") }
                ?.ifBlank { document.selectFirst(".module-info-poster img, .stui-content__thumb img")?.attr("src") }
        )
        val plot = document.selectFirst("meta[name=description]")?.attr("content")?.trim()

        var episodeElements = emptyList<Element>()
        for (sel in episodeFallbackSelectors) {
            if (sel.isBlank()) continue
            val found = try {
                document.select(sel).filter { el ->
                    val href = el.attr("href").trim()
                    href.isNotBlank() && !href.startsWith("#") && !href.startsWith("javascript:", ignoreCase = true)
                }
            } catch (_: Throwable) {
                emptyList()
            }
            if (found.isNotEmpty()) {
                episodeElements = found
                break
            }
        }

        if (episodeElements.isNotEmpty()) {
            val episodes = episodeElements.distinctBy { it.attr("href").trim() }.mapIndexed { index, el ->
                newEpisode(fixUrl(el.attr("href").trim())) {
                    this.name = el.text().trim().ifBlank { "第 ${index + 1} 集" }
                    this.episode = index + 1
                }
            }
            return newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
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

    private suspend fun emitStream(
        streamUrl: String,
        refererUrl: String,
        label: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val cleaned = streamUrl.replace("\\/", "/").trim()
        if (!cleaned.startsWith("http")) return
        val type = when {
            cleaned.contains(".m3u8", ignoreCase = true) -> ExtractorLinkType.M3U8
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
                this.referer = refererUrl
                this.headers = defaultHeaders
            }
        )
    }

    private fun tryDecodePlayerAaaa(html: String): String? {
        val match = Regex("""player_aaaa\s*=\s*(\{[^;]+\})""").find(html) ?: return null
        return try {
            val json = JSONObject(match.groupValues[1])
            val rawUrl = json.optString("url", "")
            val encrypt = json.optInt("encrypt", 0)
            when (encrypt) {
                1 -> URLDecoder.decode(rawUrl, "UTF-8")
                2 -> String(Base64.decode(rawUrl, Base64.DEFAULT), Charsets.UTF_8)
                        .let { URLDecoder.decode(it, "UTF-8") }
                else -> rawUrl
            }.takeIf { it.startsWith("http") }
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val response = app.get(data, headers = defaultHeaders)
        val html = response.text

        // Stage 1: MacCMS player_aaaa JSON (auto URL-decode & Base64-decode)
        tryDecodePlayerAaaa(html)?.let { decoded ->
            emitStream(decoded, data, "Auto", callback)
            found = true
        }

        // Stage 2: Direct HLS (.m3u8) / MP4 URL regex scan & HTML5 <video> tags
        if (!found) {
            val videoSrc = response.document.selectFirst("video source[src], video[src]")?.attr("src")
            if (!videoSrc.isNullOrBlank()) {
                emitStream(fixUrl(videoSrc), data, "Video", callback)
                found = true
            }
        }
        if (!found) {
            val mediaRegex = Regex("""https?:(?:\/|/){2}[^"'\s<>]+\.(?:m3u8|mp4|mpd)(?:\?[^"'\s<>]*)?""")
            mediaRegex.findAll(html).take(3).forEach { m ->
                emitStream(m.value, data, "Direct", callback)
                found = true
            }
        }

        // Stage 3: Common JSON player config fields (playUrl / streamUrl / hls / file)
        if (!found) {
            val keyRegex = Regex("""["'](?:playUrl|streamUrl|hls|file|videoUrl)["']\s*:\s*["'](https?:[^"']+)["']""")
            keyRegex.find(html)?.groupValues?.getOrNull(1)?.let { jsonUrl ->
                emitStream(jsonUrl, data, "Config", callback)
                found = true
            }
        }

        // Stage 4: Nested iframe + built-in CloudStream extractors
        if (!found) {
            val iframeUrl = response.document
                .selectFirst("iframe[src], video source[src]")
                ?.attr("src")
                ?.takeIf { it.isNotBlank() }
            if (iframeUrl != null) {
                found = loadExtractor(fixUrl(iframeUrl), data, subtitleCallback, callback) || found
            }
        }

        // Stage 5: Headless Android WebView sniffer (handles JS encryption, tokens & SPA players)
        if (!found) {
            val webViewResolver = WebViewResolver(
                interceptUrl = Regex("""https?://.*\.(?:m3u8|mp4|mpd)(?:\?.*)?"""),
                additionalUrls = listOf(Regex("""https?://.*playlist.*"""))
            )
            val resolved = app.get(data, headers = defaultHeaders, interceptor = webViewResolver).url
            if (resolved != data && resolved.startsWith("http")) {
                emitStream(resolved, data, "WebView", callback)
                found = true
            }
        }

        return found
    }
}
