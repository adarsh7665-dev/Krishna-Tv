package tv.krishna

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
    override val mainPage = mainPageOf("malayalam" to "Malayalam", "hindi" to "Hindi", "tamil" to "Tamil", "english" to "English")

    private val manoramaHD = listOf(
        1080 to "https://fta.ektv.in/live/245/245_0_aac.m3u8",
        720 to "https://samitaorigin.tangotv.in/MAZHAVILMANORAMAINT/SAMITAORIGIN/tracks-v1a1/mono.m3u8",
        720 to "https://mumt07.tangotv.in/zHjX9OFlMAZHAVILMANORAMAHD/tracks-v1a1/mono.m3u8"
    )
    private data class Direct(val title:String,val url:String,val logo:String,val height:Int,val number:Int,val language:String)
    @Volatile private var directChannels = emptyList<Direct>()
    private suspend fun catalog(): List<Direct> {
        if(directChannels.isNotEmpty()) return directChannels
        val rows = try {
            org.json.JSONArray(app.get("https://raw.githubusercontent.com/adarsh7665-dev/Krishna-Tv/main/channels-v5.json",timeout=6).text)
        } catch(e: java.io.IOException) { return emptyList() } catch(e: org.json.JSONException) { return emptyList() }
        return (0 until rows.length()).map { i ->
            val o=rows.getJSONObject(i)
            Direct(o.getString("title"),o.getString("url"),o.optString("logo"),o.getInt("height"),o.getInt("number"),o.getString("language"))
        }.also { directChannels=it }
    }
    private val legacy = "asianet-movies-hd asianet-hd surya-hd surya-movies surya-comedy keralam-hd globeon-television wayanad-vision-plus wayanad-vision-movies cranganore-tv kerala-gtpl-tv janapriyam-tv flowers-tv-usa flowers-tv kairali-tv kairali-we kairali-arabia mazhavil-hd middle-east ntv-uae-hd amrita-tv raj-music-malayalam vibgyor-tv safari-tv kappa-tv dd-malayalam kerala-vision kaumudy-tv magnavision-tv jeevan-tv darshana-tv kasaragod-vision v9-news-vadakkencherry newstar media-plus south-vision tcn-trikaripur k7-keralam ccnet-cherupuzha kcn-kasaragod vtv-entertainment drisya-news-pala new-vision-mundakayam city-channel-kasargod city-vision-kannur network-payyanur utv-utsav drishya-tv ctv-mukkam drisya-tv kerala-today media-today thanima-tv gtv gtv-max periyar-vision powran-tv teak-vision-nilambur nattuvartha-tv cctv-pradeshikam cctv-kunnamkulam n-media-channel starnet-kerala nick-malayalam pravasi-channel-hd kannur-vision vcv-vadakkanchery c-malayalam-tv starnet-vadakkanchery garshom-tv divine-tv media-vision-tv wayanad-vision utv-palakkad harvest-usa pulari-tv n-vision n-vision-music koickal-news victers-channel metro-live malabar-channel malabar-plus swantham-channel kvtv kvtv-news word-to-world goodness-tv harvest-tv-keralam power-vision-tv shalom-tv shalom-global shekinah-tv".split(" ")
    private val pages = java.util.concurrent.ConcurrentHashMap<String, HomePageResponse>()
    private val titles = java.util.concurrent.ConcurrentHashMap<String,String>()
    private val artByUrl = java.util.concurrent.ConcurrentHashMap<String,String>()
    private suspend fun document(url: String, seconds: Long) = try {
        app.get(url,referer = mainUrl, timeout = seconds).document
    } catch (e: java.io.IOException) { null }

    private fun manifestType(url: String): ExtractorLinkType? {
        fun parse(value: String) = runCatching { URI(value) }.getOrNull()
        fun type(uri: URI?): ExtractorLinkType? {
            val path = uri?.path.orEmpty()
            return when {
                path.endsWith(".mpd", true) -> ExtractorLinkType.DASH
                path.endsWith(".m3u8", true) -> ExtractorLinkType.M3U8
                else -> null
            }
        }
        val outer = parse(url) ?: return null
        return type(outer) ?: outer.rawQuery.orEmpty().split('&').firstNotNullOfOrNull { part ->
            val value = part.substringAfter('=', "")
            val nested = runCatching { java.net.URLDecoder.decode(value,"UTF-8") }.getOrNull()
            type(nested?.let { parse(it) }?.takeIf { it.scheme in listOf("http","https") })
        }
    }

    private data class Feed(val logo: String?, val streams: List<String>)
    private val playlists = java.util.concurrent.ConcurrentHashMap<String, Map<String,Feed>>()
    private val playByUrl = java.util.concurrent.ConcurrentHashMap<String,Feed>()
    private fun normalized(value: String) = value.lowercase().replace(Regex("""\s*[-–:]?\s*(?:stream|server|source)\s*#?\d+\s*$"""), "").replace("mazhavil m ", "mazhavil manorama ").replace(Regex("\\b(hd|fhd|sd)\\b"), "").filter { it.isLetterOrDigit() }
    private suspend fun playlist(language: String): Map<String,Feed> {
        playlists[language]?.let { return it }
        val code = mapOf("malayalam" to "mal","tamil" to "tam","english" to "eng","hindi" to "hin")[language] ?: return emptyMap()
        val body = try { app.get("https://iptv-org.github.io/iptv/languages/$code.m3u",timeout = 5).text } catch(e: java.io.IOException) { return emptyMap() }
        val entries = mutableMapOf<String,Feed>()
        var title = ""
        var logo: String? = null
        for (line in body.lineSequence().map { it.trim() }) {
            if (line.startsWith("#EXTINF:")) {
                title = normalized(line.substringAfterLast(',').substringBefore(" (").substringBefore(" ["))
                logo = Regex("tvg-logo=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                if (title.isNotEmpty() && line.startsWith("https://") && manifestType(line) != null) {
                    val previous = entries[title]
                    entries[title] = Feed(previous?.logo ?: logo, (previous?.streams.orEmpty() + line).distinct().take(3))
                }
                title = ""
            }
        }
        if (entries.isNotEmpty()) playlists[language] = entries
        return entries
    }

    private fun label(e: Element) = e.selectFirst(".title")?.text() ?: e.text()
    private fun image(e: Element): String? {
        val img = e.selectFirst("img") ?: e.closest("article")?.selectFirst("img") ?: return null
        return listOf("data-src","data-lazy-src","data-original","src").map { img.absUrl(it) }.firstOrNull { it.startsWith("http") && !it.contains("placeholder",true) } ?: img.attr("srcset").substringBefore(' ').takeIf { it.startsWith("https://") }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val category = if (request.data == "english") "international-tv" else request.data
        val base = "$mainUrl/channel/$category/"
        val key = if (page == 1) base else "${base}page/$page/"
        val (doc,feeds) = coroutineScope {
            val directory = async { document(key,5) }
            val index = async { playlist(request.data) }
            directory.await() to index.await()
        }
        val items = mutableListOf<SearchResponse>()
        for ((url, anchors) in doc?.select("a[href*=/live/]")?.groupBy { it.absUrl("href") }.orEmpty()) {
            val title = anchors.map { it.selectFirst("img")?.attr("alt").orEmpty().ifBlank { it.text() } }.firstOrNull { it.isNotBlank() } ?: continue
            val art = anchors.firstNotNullOfOrNull { image(it) }
            if (Regex("mollywood|bollywood|kollywood|hollywood",RegexOption.IGNORE_CASE).containsMatchIn(url)) {
                val detail = document(url,2)
                val children = detail?.select(".dooplay_player_option, li[data-post][data-nume]").orEmpty()
                if (children.isEmpty()) items += newLiveSearchResponse(title,url) { posterUrl = art; posterHeaders = mapOf("Referer" to mainUrl) }
                for (option in children) {
                    val child = label(option)
                    if (child.isNotBlank()) items += newLiveSearchResponse(child, url + "#" + URLEncoder.encode(child,"UTF-8") + "~src~" + option.attr("data-nume")) { posterUrl = art; posterHeaders = mapOf("Referer" to mainUrl) }
                }
            } else items += newLiveSearchResponse(title,url) { posterUrl = art; posterHeaders = mapOf("Referer" to mainUrl) }
        }
        if (items.isEmpty()) pages[key]?.let { return it }
        if (items.isEmpty() && page == 1 && request.data == "malayalam") for (slug in legacy) {
            val url = "$mainUrl/live/$slug/"
            if (items.none { it.url == url }) items += newLiveSearchResponse(if(slug == "mazhavil-hd") "Mazhavil Manorama" else slug.replace('-',' '), url)
        }
        if (request.data == "malayalam") {
            val logo = items.firstOrNull { it.name.contains("Mazhavil", true) && it.posterUrl != null }?.posterUrl
            items.removeAll { it.name.contains("Mazhavil", true) }
            if (page == 1) manoramaHD.forEachIndexed { i, source ->
                items += newLiveSearchResponse("Mazhavil Manorama ${source.first}p · ${i+1}", "$mainUrl/live/mazhavil-hd/#verified-${i+1}") { posterUrl = logo ?: feeds["mazhavilmanorama"]?.logo }
            }
        }
        val direct = catalog().filter { it.language == request.data }
        val directNames = direct.map { normalized(it.title) }.toSet()
        val siteLogos = items.associate { normalized(it.name) to it.posterUrl }
        items.removeAll { normalized(it.name) in directNames }
        if (page == 1) for (entry in direct) {
            val label = entry.title + (if(entry.height > 0) " ${entry.height}p" else "") + " · ${entry.number}"
            items += newLiveSearchResponse(label, "$mainUrl/#direct-" + URLEncoder.encode(entry.url,"UTF-8")) {
                posterUrl = siteLogos[normalized(entry.title)] ?: entry.logo.takeIf { it.isNotBlank() }
            }
        }
        items.forEach { item ->
            titles[item.url] = item.name
            val feed = feeds[normalized(item.name)]
            if (feed != null) {
                playByUrl[item.url] = feed
                if (!feed.logo.isNullOrBlank()) item.posterUrl = feed.logo
            }
            item.posterUrl?.let { art -> artByUrl[item.url] = art }
        }
        return newHomePageResponse(listOf(HomePageList(request.name,items.distinctBy { it.url }.groupBy { normalized(it.name) }.values.flatMap { variants -> variants.sortedByDescending { playByUrl.containsKey(it.url) }.take(3) })),hasNext = doc?.select("a[href]")?.any { it.absUrl("href").trimEnd('/') == "${base}page/${page+1}" } == true).also { if(items.isNotEmpty()) pages[key] = it }
    }

    override suspend fun load(url: String): LoadResponse {
        val page = url.substringBefore('#')
        val title = titles[url] ?: URI(url).rawFragment?.let { java.net.URLDecoder.decode(it.substringBefore("~src~"),"UTF-8") } ?: page.trimEnd('/').substringAfterLast('/').replace('-',' ')
        return newLiveStreamLoadResponse(title,url,url) { posterUrl = artByUrl[url] }
    }

    override suspend fun loadLinks(data: String,isCasting: Boolean,subtitleCallback: (SubtitleFile)->Unit,callback: (ExtractorLink)->Unit): Boolean {
        if (data.startsWith("$mainUrl/#direct-")) {
            val url = java.net.URLDecoder.decode(data.substringAfter("#direct-"),"UTF-8")
            val type = manifestType(url) ?: return false
            callback(newExtractorLink(name,titles[data] ?: name,url,type) {})
            return true
        }
        if (data.startsWith("$mainUrl/live/mazhavil-hd/#verified-")) {
            val index = data.substringAfterLast('-').toIntOrNull() ?: return false
            val (height, stream) = manoramaHD.getOrNull(index-1) ?: return false
            callback(newExtractorLink(name,"Mazhavil Manorama ${height}p",stream,ExtractorLinkType.M3U8) { quality = height })
            return true
        }
        val channel = titles[data] ?: java.net.URLDecoder.decode(data.substringAfter('#',data.trimEnd('/').substringAfterLast('/')).substringBefore("~src~"),"UTF-8").replace('-',' ')
        val pinned = catalog().firstOrNull { normalized(it.title) == normalized(channel) }
        if (pinned != null) {
            val type = manifestType(pinned.url) ?: return false
            callback(newExtractorLink(name,channel,pinned.url,type) { quality = pinned.height })
            return true
        }
        val streams = playByUrl[data]?.streams.orEmpty().toMutableList()
        if (normalized(channel) == "zeetamil") streams.add(0,"https://da86m1sqpm3o0.cloudfront.net/28072023/smil:zeetamil1.smil/playlist.m3u8")
        if (streams.isNotEmpty()) {
            streams.distinct().take(3).forEachIndexed { index, stream ->
                callback(newExtractorLink(name,"$channel · ${index + 1}",stream,manifestType(stream) ?: return@forEachIndexed) {})
            }
            return true
        }
        val page = data.substringBefore('#')
        if (page.trimEnd('/').endsWith("/mazhavil-hd") && !data.contains('#')) {
            callback(newExtractorLink(name,"Mazhavil Manorama","https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/ad6c59acd03b4b5a9928e32d7fee66db/index.m3u8",ExtractorLinkType.M3U8) {})
            return true
        }
        val doc = document(page,8) ?: return false
        val fragment = URI(data).rawFragment
        val number = fragment?.substringAfter("~src~","")?.takeIf { it.isNotEmpty() }
        val target = fragment?.let { java.net.URLDecoder.decode(it.substringBefore("~src~"),"UTF-8") }
        val links = mutableSetOf<String>()
        val options = doc.select("li[data-post][data-nume]").toList().filter { target == null || (label(it) == target && (number == null || it.attr("data-nume") == number)) }
        for (option in options) {
            val response = try { app.post("$mainUrl/wp-admin/admin-ajax.php",referer = page,data = mapOf("action" to "doo_player_ajax","post" to option.attr("data-post"),"nume" to option.attr("data-nume"),"type" to option.attr("data-type"))) } catch(e: java.io.IOException) { continue }
            val embed = runCatching { JSONObject(response.text).optString("embed_url") }.getOrDefault("")
            if (embed.startsWith("<")) org.jsoup.Jsoup.parse(embed,page).select("iframe[src], video[src], source[src]").forEach { links += it.absUrl("src") }
            else if (embed.isNotBlank()) links += URI(page).resolve(embed).toString()
        }
        if (target == null) doc.select("#playeroptions iframe[src], .player_sist iframe[src], video source[src], video[src], .embed iframe[src], .pframe iframe[src], #player iframe[src]").forEach { links += it.absUrl("src") }
        var found = false
        for (url in links.filter { it.startsWith("https://") || it.startsWith("http://") }) {
            val type = manifestType(url)
            if (type != null) {
                callback(newExtractorLink(name,target ?: name,url,type) { referer = page })
                found = true
            } else if (loadExtractor(url,page,subtitleCallback,callback)) found = true
        }
        return found
    }
}
