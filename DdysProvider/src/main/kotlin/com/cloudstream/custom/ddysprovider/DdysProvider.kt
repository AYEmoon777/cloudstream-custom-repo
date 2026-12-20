package com.cloudstream.custom.ddysprovider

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
 * Auto-generated CloudStream 3 MainAPI Provider (Verified Search + 6-Stage Playback Resolver)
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
            val response = app.get(url, headers = defaultHeaders, timeout = 12L)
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
                else if (Regex("""/(?:vodplay|play|watch|movie|video|tv|series|anime)/""", RegexOption.IGNORE_CASE).containsMatchIn(h)) s += 3
                val t = a.attr("title").trim()
                if (t.isNotBlank() && !actionTitleNoiseRegex.matches(t)) s += 2
                if (a.selectFirst("img") != null) s += 1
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

        val posterEl = selectFirst(".lazyload, img") ?: selectFirst("img")
        val posterUrl = fixUrlNull(posterEl?.attr("data-original")?.ifBlank { posterEl.attr("data-src") }?.ifBlank { posterEl.attr("data-lazy-src") }?.ifBlank { posterEl.attr("src") })
        val badgeText = selectFirst(".module-item-note, .pic-text, .pic-tag, .quality, .badge, .remarks")?.text().orEmpty()
        val tvType = inferTvTypeFromHint("$title $badgeText")

        return newMovieSearchResponse(title, href, tvType) {
            this.posterUrl = posterUrl
        }
    }

    private suspend fun trySearchMacCmsSuggest(encodedQuery: String): List<SearchResponse> {
        val url = "$mainUrl/index.php/ajax/suggest?mid=1&wd=$encodedQuery&limit=20"
        return try {
            val text = app.get(url, headers = ajaxHeaders, timeout = 7L).text.trim()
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
                val text = app.get(apiUrl, headers = ajaxHeaders, timeout = 7L).text.trim()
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
                val text = app.get(apiUrl, headers = ajaxHeaders, timeout = 7L).text.trim()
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
            """(?:/(?:index\.php/)?verify/index\.html|mac_verify|verify_img|search_verify|请输入验证码|搜索验证码|输入验证码|图形验证码|安全验证|人机验证|滑块验证|cf-turnstile|g-recaptcha|h-captcha|geetest)""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(rawText)
    }

    private suspend fun tryPostSearch(rawQuery: String, customEndpoint: String? = null): List<SearchResponse> {
        val postEndpoints = listOfNotNull(
            customEndpoint?.takeIf { it.isNotBlank() }?.let { fixUrl(it.substringBefore("?")) },
            "$mainUrl/search/-------------.html",
            "$mainUrl/index.php/vod/search.html",
            "$mainUrl/search.php",
            "$mainUrl/search"
        ).distinct()
        for (endpoint in postEndpoints) {
            try {
                val response = app.post(
                    endpoint,
                    headers = defaultHeaders,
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
        for (entry in mainPage.take(3)) {
            val url = if (entry.data.startsWith("http")) entry.data else "$mainUrl${entry.data}"
            try {
                val response = app.get(url, headers = defaultHeaders, timeout = 6L)
                val cards = extractCardsFromDocument(response.document, false)
                    .ifEmpty { extractEmbeddedJsonSearchResults(response.document) }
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

    override suspend fun quickSearch(query: String): List<SearchResponse> = search(query)

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        var fallbackResults: List<SearchResponse> = emptyList()

        // Stage 0: Fast CAPTCHA-free JSON APIs first for MacCMS / JSON-verified sites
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

        // Priority 0b: Extraction detected a POST search form
        val primaryPostHits = tryPostSearch(trimmed, "/search/-------------.html?wd={query}")
        if (primaryPostHits.isNotEmpty()) {
            if (primaryPostHits.any { matchesQuery(it.name, trimmed) }) return primaryPostHits
            if (fallbackResults.isEmpty()) fallbackResults = primaryPostHits
        }

        // Stage 1: Compact, CMS-prioritized GET HTML/JSON search endpoints (strict 8s timeout)
        val candidateTemplates = listOf(
            "/search/-------------.html?wd={query}",
            "/search/{query}-------------.html",
            "/vodsearch/{query}-------------.html",
            "/index.php/vod/search.html?wd={query}",
            "/index.php/vod/search/wd/{query}.html",
            "/vodsearch/-------------.html?wd={query}",
            "/search?wd={query}"
        ).distinct()

        for (template in candidateTemplates) {
            val searchUrl = buildSearchUrl(template, trimmed)
            try {
                val response = app.get(searchUrl, headers = defaultHeaders, timeout = 8L)
                val rawText = response.text.trim()
                if (isSearchCaptchaHtml(rawText)) continue
                val items = if (rawText.startsWith("{") || rawText.startsWith("[")) {
                    parseJsonSearchResults(rawText)
                } else {
                    val doc = response.document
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
        // POST search already attempted in Priority 0b.

        // Stage 5: Catalog-scan fallback when site enforces server-side search CAPTCHA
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

    override suspend fun load(url: String): LoadResponse? {
        if (isDirectMediaUrl(url)) {
            return newMovieLoadResponse(name, url, TvType.Movie, url)
        }
        val document = try {
            app.get(url, headers = defaultHeaders, timeout = 12L).document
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

        val poster = fixUrlNull(
            document.selectFirst("meta[property=\"og:image\"]")?.attr("content")
                ?.ifBlank { document.selectFirst(".module-info-poster img, .stui-content__thumb img, .hl-item-thumb, .detail-pic img")?.attr("data-original") }
                ?.ifBlank { document.selectFirst(".module-info-poster img, .stui-content__thumb img, .hl-item-thumb, .detail-pic img")?.attr("data-src") }
                ?.ifBlank { document.selectFirst(".module-info-poster img, .stui-content__thumb img, .detail-pic img")?.attr("src") }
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
                this.referer = refererUrl
                this.headers = mapOf(
                    "User-Agent" to (defaultHeaders["User-Agent"] ?: ""),
                    "Referer" to refererUrl
                )
            }
        )
    }

    private fun tryDecodePlayerAaaa(html: String): String? {
        val match = Regex("""player_aaaa\s*=\s*(\{[\s\S]*?\})\s*(?:;|</script>)""")
            .find(html)
            ?: Regex("""player_aaaa\s*=\s*(\{[^\n]+\})""").find(html)
            ?: return null
        return try {
            val json = JSONObject(match.groupValues[1])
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
            val iframeResp = app.get(
                embedUrl,
                headers = defaultHeaders + mapOf("Referer" to refererUrl),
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
        // Stage 0: Short-circuit if data is already a direct .m3u8 / .mp4 / .mpd stream URL
        if (isDirectMediaUrl(data)) {
            emitStream(data, "$mainUrl/", "Direct", callback)
            return true
        }

        var found = false
        val embedUrls = mutableListOf<String>()

        try {
            val response = app.get(data, headers = defaultHeaders, timeout = 12L)
            val html = response.text
            val doc = response.document

            // Stages 1-3: player_aaaa, legacy vars, <video>, direct regex, JSON config
            val (pageFound, playerEmbed) = extractStreamsFromHtml(html, doc, data, "", callback)
            found = pageFound
            if (!playerEmbed.isNullOrBlank()) {
                embedUrls.add(fixUrl(playerEmbed))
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
                        headers = defaultHeaders + mapOf("Referer" to data),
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
