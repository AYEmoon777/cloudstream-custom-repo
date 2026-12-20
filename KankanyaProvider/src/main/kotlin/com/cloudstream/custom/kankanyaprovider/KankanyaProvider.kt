package com.cloudstream.custom.kankanyaprovider

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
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
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.Documentary, TvType.Others, TvType.Live)

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
        "Referer" to "$mainUrl/"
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
        "article.item",
        ".ml-item",
        ".flw-item",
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
        "a[href*=/play/]",
        "a[href*=/watch/]"
    ).distinct()

    override val mainPage = mainPageOf(
        "/type/1.html" to "电影",
        "/type/2.html" to "剧集",
        "/type/3.html" to "综艺",
        "/type/4.html" to "动漫",
        "/label/new.html" to "今日更新",
        "/label/hot.html" to "热榜RANKING"
    )

    private fun extractCardsFromDocument(document: Document): List<SearchResponse> {
        for (selector in cardFallbackSelectors) {
            if (selector.isBlank()) continue
            val elements = try {
                document.select(selector)
            } catch (_: Throwable) {
                continue
            }
            if (elements.isEmpty()) continue
            val mapped = elements.mapNotNull { it.toSearchResult() }
            if (mapped.isNotEmpty()) {
                return mapped.distinctBy { it.url }
            }
        }
        return emptyList()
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
            val document = app.get(url, headers = defaultHeaders).document
            extractCardsFromDocument(document)
        } catch (_: Throwable) {
            emptyList()
        }
        return newHomePageResponse(request.name, items)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = if (tagName().equals("a", ignoreCase = true) && hasAttr("href")) {
            this
        } else {
            selectFirst("a[href]") ?: selectFirst("a[href]")
        } ?: return null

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
            selectFirst("h1, h2, h3, h4, .title, .name")?.text(),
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
            val text = app.get(apiUrl, headers = defaultHeaders).text.trim()
            if (!text.startsWith("{")) return emptyList()
            val list = JSONObject(text).optJSONArray("list") ?: return emptyList()
            val results = mutableListOf<SearchResponse>()
            for (i in 0 until list.length()) {
                val obj = list.optJSONObject(i) ?: continue
                val vodId = obj.optString("vod_id", "").trim()
                val vodName = obj.optString("vod_name", "").trim()
                if (vodId.isBlank() || vodName.isBlank()) continue
                val vodPic = obj.optString("vod_pic", "").trim().ifBlank { null }
                val detailUrl = "$mainUrl/index.php/vod/detail/id/$vodId.html"
                results.add(
                    newMovieSearchResponse(vodName, detailUrl, TvType.Movie) {
                        this.posterUrl = fixUrlNull(vodPic)
                    }
                )
            }
            results
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")

        // Stage 1: Try the primary extracted search URL template + common CMS search endpoints
        val candidateTemplates = listOf(
            "/search/-------------.html?wd={query}",
            "/index.php/vod/search.html?wd={query}",
            "/vodsearch/-------------.html?wd={query}",
            "/index.php/vod/search/wd/{query}.html",
            "/?s={query}",
            "/search?q={query}"
        ).distinct()

        for (template in candidateTemplates) {
            val path = template.replace("{query}", encoded)
            val searchUrl = when {
                path.startsWith("http") -> path
                path.startsWith("/") -> "$mainUrl$path"
                else -> "$mainUrl/$path"
            }
            try {
                val document = app.get(searchUrl, headers = defaultHeaders).document
                val items = extractCardsFromDocument(document)
                if (items.isNotEmpty()) {
                    return items
                }
            } catch (_: Throwable) {
                // Continue trying fallback search endpoints
            }
        }

        // Stage 2: MacCMS public JSON search API fallback
        return trySearchMacCmsJson(encoded)
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url, headers = defaultHeaders).document
        val title = document.selectFirst("h1, .module-info-heading h1, .stui-content__detail h1, title")
            ?.text()?.trim()?.ifBlank { null }
            ?: return null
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
