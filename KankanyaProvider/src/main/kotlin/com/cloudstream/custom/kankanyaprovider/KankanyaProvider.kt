package com.cloudstream.custom.kankanyaprovider

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import org.jsoup.nodes.Element
import java.net.URLDecoder

/**
 * Auto-generated CloudStream 3 MainAPI Provider (Multi-Stage Resilient Resolver)
 * Target: https://www.kankanya.me
 * CMS Fingerprint: MacCMS / 苹果CMS
 * Strategy: HTML 源码 DOM 选择器提取
 * Author: AYEmoon777
 */
class KankanyaProvider : MainAPI() {
    override var mainUrl = "https://www.kankanya.me"
    override var name = "看看鸭"
    override var lang = "zh"
    override val hasMainPage = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
        "Referer" to "$mainUrl/"
    )

    override val mainPage = mainPageOf(
        "/type/dianying.html" to "电影",
        "/type/juji.html" to "剧集",
        "/type/zongyi.html" to "综艺",
        "/type/dongman.html" to "动漫"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page <= 1) "$mainUrl${request.data}" else "$mainUrl${request.data}?page=$page"
        val document = app.get(url, headers = defaultHeaders).document
        val items = document.select(".module-item").mapNotNull { it.toSearchResult() }
        return newHomePageResponse(request.name, items)
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val linkEl = selectFirst("a[href]") ?: return null
        val href = fixUrl(linkEl.attr("href"))
        val title = selectFirst(".module-poster-item-title, .module-card-item-title, a[title]")?.text()?.trim()
            ?.ifBlank { linkEl.attr("title").trim() }
            ?: return null
        val posterUrl = fixUrlNull(selectFirst("img")?.attr("data-original")?.ifBlank { selectFirst("img")?.attr("src") })

        return newMovieSearchResponse(title, href, TvType.Movie) {
            this.posterUrl = posterUrl
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val searchUrl = "$mainUrl/search/-------------.html?wd={query}".replace("{query}", query)
        val document = app.get(searchUrl, headers = defaultHeaders).document
        return document.select(".module-item").mapNotNull { it.toSearchResult() }
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url, headers = defaultHeaders).document
        val title = document.selectFirst("h1, .module-info-heading h1, title")?.text()?.trim() ?: return null
        val poster = fixUrlNull(document.selectFirst("meta[property=og:image]")?.attr("content"))
        val plot = document.selectFirst("meta[name=description]")?.attr("content")?.trim()

        val episodeElements = document.select(".module-play-list-link, .stui-content__playlist a, .myui-content__list a")
        if (episodeElements.isNotEmpty()) {
            val episodes = episodeElements.mapIndexed { index, el ->
                newEpisode(fixUrl(el.attr("href"))) {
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

        // Stage 2: Direct HLS (.m3u8) / MP4 URL regex scan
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
