package tv.krishna

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import org.jsoup.nodes.Element
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder

class KrishnaProvider : MainAPI() {
    override var name = "KrishnaTV"
    override var mainUrl = "https://bhoomtv.org"
    override var lang = "ml"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Live)
    override val mainPage = mainPageOf("malayalam" to "Malayalam", "hindi" to "Hindi", "tamil" to "Tamil", "international" to "English")

    private val movies = mapOf(
        "malayalam" to listOf("movies", "cinema", "kairali we", "movie"),
        "hindi" to listOf("zee cinema", "sony max", "star gold", "colors cineplex", "and pictures", "&pictures", "b4u movies"),
        "tamil" to listOf("ktv", "jaya movie", "j movies", "star vijay super", "colors tamil movies"),
        "international" to listOf("hbo", "movies now", "sony pix", "star movies", "mnx", "romedy now")
    )
    private fun matches(language: String, title: String) =
        movies[language].orEmpty().any { title.contains(it, ignoreCase = true) }

    private fun label(e: Element) = e.selectFirst(".title")?.text() ?: e.text()
    private fun image(e: Element): String? {
        val img = e.selectFirst("img") ?: return null
        return listOf("data-src","data-lazy-src","src").map { img.absUrl(it) }.firstOrNull { it.startsWith("http") }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val base = "$mainUrl/channel/${request.data}/"
        val doc = app.get(if (page == 1) base else "${base}page/$page/").document
        val items = mutableListOf<SearchResponse>()
        for ((url, anchors) in doc.select("a[href*=/live/]").groupBy { it.absUrl("href") }) {
            val title = anchors.map { it.selectFirst("img")?.attr("alt").orEmpty().ifBlank { it.text() } }.firstOrNull { it.isNotBlank() } ?: continue
            val art = anchors.firstNotNullOfOrNull { image(it) }
            if (Regex("mollywood|bollywood|kollywood|hollywood",RegexOption.IGNORE_CASE).containsMatchIn(url)) {
                val detail = app.get(url).document
                for (option in detail.select(".dooplay_player_option, li[data-post][data-nume]")) {
                    val child = label(option)
                    if (matches(request.data, child)) items += newLiveSearchResponse(child, url + "#" + URLEncoder.encode(child,"UTF-8")) { posterUrl = art }
                }
            } else if (matches(request.data,title)) items += newLiveSearchResponse(title,url) { posterUrl = art }
        }
        return newHomePageResponse(listOf(HomePageList(request.name,items.distinctBy { it.url })),hasNext = doc.select("a[href]").any { it.absUrl("href").trimEnd('/') == "${base}page/${page+1}" })
    }

    override suspend fun load(url: String): LoadResponse {
        val page = url.substringBefore('#')
        val doc = app.get(page).document
        val title = URI(url).rawFragment?.let { java.net.URLDecoder.decode(it,"UTF-8") } ?: doc.selectFirst("h1")?.text() ?: name
        return newLiveStreamLoadResponse(title,url,url) { posterUrl = doc.selectFirst("meta[property=og:image]")?.attr("content") }
    }

    override suspend fun loadLinks(data: String,isCasting: Boolean,subtitleCallback: (SubtitleFile)->Unit,callback: (ExtractorLink)->Unit): Boolean {
        val page = data.substringBefore('#')
        val doc = app.get(page).document
        val target = URI(data).rawFragment?.let { java.net.URLDecoder.decode(it,"UTF-8") }
        val links = mutableSetOf<String>()
        val options = doc.select("li[data-post][data-nume]").toList().filter { target == null || label(it) == target }
        for (option in options) {
            val response = app.post("$mainUrl/wp-admin/admin-ajax.php",referer = page,data = mapOf("action" to "doo_player_ajax","post" to option.attr("data-post"),"nume" to option.attr("data-nume"),"type" to option.attr("data-type")))
            val embed = runCatching { JSONObject(response.text).optString("embed_url") }.getOrDefault("")
            if (embed.startsWith("<")) org.jsoup.Jsoup.parse(embed,page).select("iframe[src]").forEach { links += it.absUrl("src") }
            else if (embed.isNotBlank()) links += URI(page).resolve(embed).toString()
        }
        if (target == null) doc.select("#playeroptions iframe[src], .player_sist iframe[src], video source[src], video[src]").forEach { links += it.absUrl("src") }
        var found = false
        for (url in links.filter { it.startsWith("https://") || it.startsWith("http://") }) {
            val path = URI(url).path.orEmpty()
            if (path.endsWith(".m3u8") || path.endsWith(".mpd")) {
                callback(newExtractorLink(name,target ?: name,url,if(path.endsWith(".mpd")) ExtractorLinkType.DASH else ExtractorLinkType.M3U8) { referer = page })
                found = true
            } else if (loadExtractor(url,page,subtitleCallback,callback)) found = true
        }
        return found
    }
}
