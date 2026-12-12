package com.netfilla.player

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.GZIPInputStream
import kotlin.concurrent.withLock

data class XtreamPreset(
    val profileName: String,
    val serverUrl: String,
    val username: String,
    val password: String,
    val output: String
)

data class CategoryItem(
    val id: String,
    val name: String
)

data class MediaEntry(
    val id: String,
    val name: String,
    val categoryId: String,
    val categoryName: String,
    val poster: String,
    val backdrop: String,
    val rating: String,
    val added: Long,
    val mediaType: String,
    val url: String,
    val logo: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("categoryId", categoryId)
        put("categoryName", categoryName)
        put("poster", poster)
        put("backdrop", backdrop)
        put("rating", rating)
        put("added", added)
        put("mediaType", mediaType)
        put("url", url)
        if (logo.isNotEmpty()) put("logo", logo)
    }

    companion object {
        fun fromJson(o: JSONObject): MediaEntry = MediaEntry(
            id = o.optString("id"),
            name = o.optString("name", "Untitled"),
            categoryId = o.optString("categoryId", "0"),
            categoryName = o.optString("categoryName", ""),
            poster = o.optString("poster"),
            backdrop = o.optString("backdrop"),
            rating = o.optString("rating"),
            added = o.optLong("added", 0L),
            mediaType = o.optString("mediaType", "movie"),
            url = o.optString("url"),
            logo = o.optString("logo")
        )
    }
}

data class EpisodeItem(
    val id: String,
    val episodeNum: String,
    val title: String,
    val plot: String,
    val duration: String,
    val still: String,
    val ext: String,
    val url: String
)

data class SeasonItem(
    val seasonNumber: String,
    val name: String,
    val episodeCount: Int
)

data class VodDetails(
    val title: String,
    val plot: String,
    val cast: String,
    val director: String,
    val genre: String,
    val releaseDate: String,
    val duration: String,
    val rating: String,
    val backdrop: String,
    val ext: String,
    val url: String
)

data class SeriesDetails(
    val title: String,
    val plot: String,
    val cast: String,
    val director: String,
    val genre: String,
    val releaseDate: String,
    val rating: String,
    val backdrop: String,
    val seasons: List<SeasonItem>,
    val episodesBySeason: Map<String, List<EpisodeItem>>
)

data class BootstrapState(
    val profileName: String,
    val cached: Boolean,
    val liveCategories: List<CategoryItem>,
    val vodCategories: List<CategoryItem>,
    val seriesCategories: List<CategoryItem>
)

data class SearchResult(
    val movies: List<MediaEntry>,
    val series: List<MediaEntry>,
    val liveChannels: List<MediaEntry>
)

class XtreamRepository(private val context: Context) {
    private val cacheRoot = File(context.cacheDir, "netfilla_catalog").apply { mkdirs() }
    private val syncLocks = ConcurrentHashMap<String, ReentrantLock>()
    private val netPool = Executors.newFixedThreadPool(4)
    private val activePriorityRequests = AtomicInteger(0)

    @Volatile
    private var presetCache: XtreamPreset? = null

    @Volatile
    var vodCategories: List<CategoryItem> = emptyList()
        private set

    @Volatile
    var seriesCategories: List<CategoryItem> = emptyList()
        private set

    @Volatile
    var liveCategories: List<CategoryItem> = emptyList()
        private set

    @Volatile
    var movies: List<MediaEntry> = emptyList()
        private set

    @Volatile
    var series: List<MediaEntry> = emptyList()
        private set

    @Volatile
    var liveChannels: List<MediaEntry> = emptyList()
        private set

    @Volatile
    private var cachedLatestMovies: List<MediaEntry> = emptyList()

    @Volatile
    private var cachedTopSeries: List<MediaEntry> = emptyList()

    private val categoryItemCache = ConcurrentHashMap<String, List<MediaEntry>>()
    private val vodDetailsCache = ConcurrentHashMap<String, VodDetails>()
    private val seriesDetailsCache = ConcurrentHashMap<String, SeriesDetails>()

    @Volatile
    private var metaLoaded = false

    @Volatile
    private var diskHydrated = false

    private val diskHydrateLock = ReentrantLock()

    fun getPreset(): XtreamPreset? {
        presetCache?.let { return it }
        return try {
            val text = context.assets.open("xtream-config.json").bufferedReader().use { it.readText() }
            val j = JSONObject(text)
            val serverUrl = j.optString("serverUrl").trim().trimEnd('/')
            val username = j.optString("username").trim()
            val password = j.optString("password").trim()
            if (serverUrl.isEmpty() || username.isEmpty() || password.isEmpty()) return null
            val profileName = j.optString("profileName").trim().ifEmpty { "NetFilla" }
            val output = if (j.optString("output").trim() == "ts") "ts" else "m3u8"
            XtreamPreset(profileName, serverUrl, username, password, output).also { presetCache = it }
        } catch (_: Exception) {
            null
        }
    }

    fun resolvePlayUrl(rawUrl: String): String {
        val preset = getPreset() ?: return rawUrl
        return resolvePlayUrlWithPreset(rawUrl, preset)
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun cacheKey(p: XtreamPreset): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${p.serverUrl}|${p.username.lowercase()}|${p.output}".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun httpGetStream(urlStr: String, timeoutMs: Int = 35000): HttpURLConnection {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
            setRequestProperty("Accept", "application/json,*/*")
            setRequestProperty("Accept-Encoding", "gzip, deflate")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw RuntimeException("Server returned HTTP $code")
        }
        return conn
    }

    private fun openDecodedStream(conn: HttpURLConnection): InputStream {
        val buffered = BufferedInputStream(conn.inputStream, 32768)
        return if (conn.contentEncoding?.equals("gzip", ignoreCase = true) == true) {
            GZIPInputStream(buffered)
        } else {
            buffered
        }
    }

    private fun fetchJsonString(urlStr: String): String {
        val conn = httpGetStream(urlStr, 25000)
        return try {
            openDecodedStream(conn).bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun apiUrl(p: XtreamPreset, action: String? = null, extra: String = ""): String {
        val sb = StringBuilder("${p.serverUrl}/player_api.php?username=${enc(p.username)}&password=${enc(p.password)}")
        if (!action.isNullOrEmpty()) sb.append("&action=$action")
        if (extra.isNotEmpty()) sb.append(extra)
        return sb.toString()
    }

    private fun loadMetaAndHomeSnapshot(p: XtreamPreset) {
        if (metaLoaded) return
        val key = cacheKey(p)
        try {
            val metaFile = File(cacheRoot, "$key-meta.json")
            if (metaFile.exists()) {
                val meta = JSONObject(metaFile.readText())
                vodCategories = parseCatPairs(meta.optJSONArray("vodCategories"))
                seriesCategories = parseCatPairs(meta.optJSONArray("seriesCategories"))
                liveCategories = parseCatPairs(meta.optJSONArray("liveCategories"))
            }
            val homeFile = File(cacheRoot, "$key-home.json")
            if (homeFile.exists()) {
                val home = JSONObject(homeFile.readText())
                home.optJSONArray("latestMovies")?.let { arr ->
                    val list = ArrayList<MediaEntry>(arr.length())
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(MediaEntry.fromJson(it)) }
                    if (list.isNotEmpty()) cachedLatestMovies = list
                }
                home.optJSONArray("topSeries")?.let { arr ->
                    val list = ArrayList<MediaEntry>(arr.length())
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(MediaEntry.fromJson(it)) }
                    if (list.isNotEmpty()) cachedTopSeries = list
                }
            }
        } catch (_: Exception) {
        } finally {
            metaLoaded = true
        }
    }

    fun hydrateDiskCachesInParallel() {
        val p = getPreset() ?: return
        if (diskHydrated) return
        diskHydrateLock.withLock {
            if (diskHydrated) return
            val key = cacheKey(p)
            val vodFile = File(cacheRoot, "$key-vod.json")
            val serFile = File(cacheRoot, "$key-series.json")
            val liveFile = File(cacheRoot, "$key-live.json")
            try {
                val vodTask = netPool.submit(Callable {
                    if (vodFile.exists() && vodFile.length() > 2L) readCachedEntries(vodFile) else null
                })
                val serTask = netPool.submit(Callable {
                    if (serFile.exists() && serFile.length() > 2L) readCachedEntries(serFile) else null
                })
                val liveTask = netPool.submit(Callable {
                    if (liveFile.exists() && liveFile.length() > 2L) readCachedEntries(liveFile) else null
                })
                vodTask.get()?.let { list ->
                    if (movies.isEmpty()) movies = list
                    if (cachedLatestMovies.isEmpty() && list.isNotEmpty()) {
                        cachedLatestMovies = list.sortedByDescending { it.added }.take(18)
                    }
                }
                serTask.get()?.let { list ->
                    if (series.isEmpty()) series = list
                    if (cachedTopSeries.isEmpty() && list.isNotEmpty()) {
                        cachedTopSeries = list.take(10)
                    }
                }
                liveTask.get()?.let { list ->
                    if (liveChannels.isEmpty()) liveChannels = list
                }
                if (cachedLatestMovies.isNotEmpty() || cachedTopSeries.isNotEmpty()) {
                    writeHomeSnapshot(key)
                }
            } catch (_: Exception) {
            } finally {
                diskHydrated = true
            }
        }
    }

    private fun writeAtomic(target: File, text: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(text)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private fun writeHomeSnapshot(key: String) {
        try {
            val latestArr = JSONArray().apply { cachedLatestMovies.take(18).forEach { put(it.toJson()) } }
            val topArr = JSONArray().apply { cachedTopSeries.take(10).forEach { put(it.toJson()) } }
            val obj = JSONObject()
                .put("latestMovies", latestArr)
                .put("topSeries", topArr)
            writeAtomic(File(cacheRoot, "$key-home.json"), obj.toString())
        } catch (_: Exception) {
        }
    }

    private fun writeEntriesCache(key: String, section: String, list: List<MediaEntry>) {
        val target = File(cacheRoot, "$key-$section.json")
        val tmp = File(target.parentFile, "${target.name}.tmp")
        JsonWriter(OutputStreamWriter(BufferedOutputStream(tmp.outputStream(), 32768), "UTF-8")).use { w ->
            w.beginArray()
            for (item in list) {
                w.beginObject()
                w.name("id").value(item.id)
                w.name("name").value(item.name)
                w.name("categoryId").value(item.categoryId)
                w.name("categoryName").value(item.categoryName)
                w.name("poster").value(item.poster)
                w.name("backdrop").value(item.backdrop)
                w.name("rating").value(item.rating)
                w.name("added").value(item.added)
                w.name("mediaType").value(item.mediaType)
                w.name("url").value(item.url)
                if (item.logo.isNotEmpty()) w.name("logo").value(item.logo)
                w.endObject()
            }
            w.endArray()
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    private fun readCachedEntries(file: File): List<MediaEntry> {
        val out = ArrayList<MediaEntry>(1024)
        JsonReader(InputStreamReader(BufferedInputStream(file.inputStream()))).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var id = ""
                var name = ""
                var catId = ""
                var catName = ""
                var poster = ""
                var backdrop = ""
                var rating = ""
                var added = 0L
                var mediaType = "movie"
                var url = ""
                var logo = ""
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "id" -> id = r.nextSafeString()
                        "name" -> name = r.nextSafeString()
                        "categoryId" -> catId = r.nextSafeString()
                        "categoryName" -> catName = r.nextSafeString()
                        "poster" -> poster = r.nextSafeString()
                        "backdrop" -> backdrop = r.nextSafeString()
                        "rating" -> rating = r.nextSafeString()
                        "added" -> added = r.nextSafeString().toLongOrNull() ?: 0L
                        "mediaType" -> mediaType = r.nextSafeString()
                        "url" -> url = r.nextSafeString()
                        "logo" -> logo = r.nextSafeString()
                        else -> r.skipValue()
                    }
                }
                r.endObject()
                out.add(MediaEntry(id, name, catId, catName, poster, backdrop, rating, added, mediaType, url, logo))
            }
            r.endArray()
        }
        return out
    }

    private fun parseCatPairs(arr: JSONArray?): List<CategoryItem> {
        if (arr == null) return emptyList()
        val list = ArrayList<CategoryItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val name = o.optString("name")
            if (id.isNotEmpty()) list.add(CategoryItem(id, name))
        }
        return list
    }

    private fun catsToJson(cats: List<CategoryItem>): JSONArray = JSONArray().apply {
        for (c in cats) put(JSONObject().put("id", c.id).put("name", c.name))
    }

    private fun fetchCategories(p: XtreamPreset, action: String): List<CategoryItem> {
        val raw = fetchJsonString(apiUrl(p, action))
        val arr = JSONArray(raw)
        val out = ArrayList<CategoryItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("category_id").trim()
            val name = o.optString("category_name").trim().ifEmpty { "General" }
            if (id.isNotEmpty()) out.add(CategoryItem(id, name))
        }
        return out
    }

    private fun JsonReader.nextSafeString(): String {
        return when (peek()) {
            JsonToken.NULL -> {
                nextNull(); ""
            }
            JsonToken.NUMBER -> nextString()
            JsonToken.BOOLEAN -> nextBoolean().toString()
            JsonToken.BEGIN_ARRAY -> {
                var first = ""
                beginArray()
                while (hasNext()) {
                    if (first.isEmpty() && peek() == JsonToken.STRING) first = nextString() else skipValue()
                }
                endArray()
                first
            }
            else -> runCatching { nextString() }.getOrElse { skipValue(); "" }
        }
    }

    private fun fetchSectionStreams(p: XtreamPreset, section: String, categoryId: String? = null): List<MediaEntry> {
        val cats = when (section) {
            "vod" -> vodCategories
            "series" -> seriesCategories
            else -> liveCategories
        }
        val catMap = cats.associate { it.id to it.name }
        val action = when (section) {
            "vod" -> "get_vod_streams"
            "series" -> "get_series"
            else -> "get_live_streams"
        }
        val extra = if (!categoryId.isNullOrEmpty() && categoryId != "ALL") "&category_id=${enc(categoryId)}" else ""
        val conn = httpGetStream(apiUrl(p, action, extra), 60000)
        val list = ArrayList<MediaEntry>(if (categoryId == null) 8192 else 256)
        try {
            JsonReader(InputStreamReader(openDecodedStream(conn))).use { r ->
                if (r.peek() != JsonToken.BEGIN_ARRAY) return emptyList()
                r.beginArray()
                while (r.hasNext()) {
                    var streamId = ""
                    var seriesId = ""
                    var name = ""
                    var title = ""
                    var catId = ""
                    var ext = ""
                    var icon = ""
                    var cover = ""
                    var backdrop = ""
                    var rating = ""
                    var added = 0L

                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "stream_id" -> streamId = r.nextSafeString()
                            "series_id" -> seriesId = r.nextSafeString()
                            "name" -> name = r.nextSafeString()
                            "title" -> title = r.nextSafeString()
                            "category_id" -> catId = r.nextSafeString()
                            "container_extension" -> ext = r.nextSafeString()
                            "stream_icon" -> icon = r.nextSafeString()
                            "cover" -> cover = r.nextSafeString()
                            "backdrop_path" -> backdrop = r.nextSafeString()
                            "rating" -> rating = r.nextSafeString()
                            "added", "last_modified" -> added = r.nextSafeString().toLongOrNull() ?: 0L
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()

                    val finalId = if (section == "series") seriesId else streamId
                    val finalName = name.ifEmpty { title }.trim().ifEmpty { "Untitled" }
                    if (finalId.isEmpty()) continue
                    val finalCat = catId.ifEmpty { "0" }
                    val finalCatName = catMap[finalCat] ?: when (section) {
                        "vod" -> "Movies"
                        "series" -> "Web Series"
                        else -> "Live TV"
                    }
                    val posterUrl = cover.ifEmpty { icon }
                    val cleanExt = ext.trim('.').lowercase().ifEmpty { "mkv" }
                    val mediaType = when (section) {
                        "vod" -> "movie"
                        "series" -> "series"
                        else -> "live"
                    }
                    val playUrl = when (section) {
                        "vod" -> "/api/play/movie/$finalId.$cleanExt"
                        "series" -> ""
                        else -> "/api/play/live/$finalId.${p.output}"
                    }
                    list.add(
                        MediaEntry(
                            id = finalId,
                            name = finalName,
                            categoryId = finalCat,
                            categoryName = finalCatName,
                            poster = posterUrl,
                            backdrop = backdrop.ifEmpty { posterUrl },
                            rating = rating,
                            added = added,
                            mediaType = mediaType,
                            url = playUrl,
                            logo = if (section == "live") icon else ""
                        )
                    )
                }
                r.endArray()
            }
        } finally {
            conn.disconnect()
        }
        return list
    }

    fun bootstrap(refresh: Boolean): BootstrapState {
        val p = getPreset() ?: throw RuntimeException("Missing server configuration.")
        loadMetaAndHomeSnapshot(p)
        val key = cacheKey(p)
        val hasMeta = !refresh && (vodCategories.isNotEmpty() || seriesCategories.isNotEmpty() || liveCategories.isNotEmpty())
        val hasAnySection = hasSectionDiskCache(key, "vod") || hasSectionDiskCache(key, "series") || hasSectionDiskCache(key, "live")
        val hasCached = hasMeta && hasAnySection
        if (!hasMeta || refresh) {
            if (refresh) {
                movies = emptyList()
                series = emptyList()
                liveChannels = emptyList()
                cachedLatestMovies = emptyList()
                cachedTopSeries = emptyList()
                categoryItemCache.clear()
                vodDetailsCache.clear()
                seriesDetailsCache.clear()
                diskHydrated = false
                for (sec in listOf("vod", "series", "live", "home")) {
                    File(cacheRoot, "$key-$sec.json").delete()
                }
            }
            val authFut = netPool.submit(Callable {
                val authJson = JSONObject(fetchJsonString(apiUrl(p)))
                val ui = authJson.optJSONObject("user_info")
                if (ui == null || ui.optInt("auth", 0) != 1) {
                    throw RuntimeException("Server rejected credentials.")
                }
            })
            val liveFut = netPool.submit(Callable { fetchCategories(p, "get_live_categories") })
            val vodFut = netPool.submit(Callable { fetchCategories(p, "get_vod_categories") })
            val seriesFut = netPool.submit(Callable { fetchCategories(p, "get_series_categories") })

            authFut.get()
            liveCategories = liveFut.get()
            vodCategories = vodFut.get()
            seriesCategories = seriesFut.get()

            val meta = JSONObject()
                .put("vodCategories", catsToJson(vodCategories))
                .put("seriesCategories", catsToJson(seriesCategories))
                .put("liveCategories", catsToJson(liveCategories))
            writeAtomic(File(cacheRoot, "$key-meta.json"), meta.toString())
        }
        return BootstrapState(
            profileName = p.profileName,
            cached = hasCached,
            liveCategories = liveCategories,
            vodCategories = vodCategories,
            seriesCategories = seriesCategories
        )
    }

    private fun hasSectionDiskCache(key: String, section: String): Boolean {
        val f = File(cacheRoot, "$key-$section.json")
        return f.exists() && f.length() > 2L
    }

    fun getMissingSyncSections(refresh: Boolean): List<String> {
        val p = getPreset() ?: return emptyList()
        if (refresh) return listOf("vod", "series", "live")
        val key = cacheKey(p)
        return listOf("vod", "series", "live").filter { !hasSectionDiskCache(key, it) }
    }

    fun fetchQuickHomePreview() {
        val p = getPreset() ?: return
        val key = cacheKey(p)
        val firstVod = vodCategories.firstOrNull()?.id
        val firstSer = seriesCategories.firstOrNull()?.id
        val vodFut = if (cachedLatestMovies.isEmpty() && movies.isEmpty() && !firstVod.isNullOrEmpty()) {
            netPool.submit(Callable {
                categoryItemCache.getOrPut("vod:$firstVod") {
                    runCatching { fetchSectionStreams(p, "vod", firstVod) }.getOrDefault(emptyList())
                }
            })
        } else null
        val serFut = if (cachedTopSeries.isEmpty() && series.isEmpty() && !firstSer.isNullOrEmpty()) {
            netPool.submit(Callable {
                categoryItemCache.getOrPut("series:$firstSer") {
                    runCatching { fetchSectionStreams(p, "series", firstSer) }.getOrDefault(emptyList())
                }
            })
        } else null

        vodFut?.get()?.takeIf { it.isNotEmpty() }?.let {
            if (cachedLatestMovies.isEmpty()) cachedLatestMovies = it.sortedByDescending { m -> m.added }.take(18)
        }
        serFut?.get()?.takeIf { it.isNotEmpty() }?.let {
            if (cachedTopSeries.isEmpty()) cachedTopSeries = it.take(10)
        }
        if (cachedLatestMovies.isNotEmpty() || cachedTopSeries.isNotEmpty()) {
            writeHomeSnapshot(key)
        }
    }

    fun syncSection(section: String): List<MediaEntry> {
        val p = getPreset() ?: throw RuntimeException("Not configured")
        val key = cacheKey(p)
        val lock = syncLocks.getOrPut("$key:$section") { ReentrantLock() }
        return lock.withLock {
            // Yield briefly if the user tapped a movie/episode/category so interactive requests never wait
            var waited = 0
            while (activePriorityRequests.get() > 0 && waited < 30) {
                Thread.sleep(100)
                waited += 1
            }
            val fetched = fetchSectionStreams(p, section)
            when (section) {
                "vod" -> {
                    movies = fetched
                    if (fetched.isNotEmpty()) {
                        cachedLatestMovies = fetched.sortedByDescending { it.added }.take(18)
                        writeHomeSnapshot(key)
                    }
                }
                "series" -> {
                    series = fetched
                    if (fetched.isNotEmpty()) {
                        cachedTopSeries = fetched.take(10)
                        writeHomeSnapshot(key)
                    }
                }
                "live" -> liveChannels = fetched
            }
            writeEntriesCache(key, section, fetched)
            fetched
        }
    }

    fun getLatestMovies(limit: Int = 18): List<MediaEntry> {
        val snap = cachedLatestMovies
        if (snap.isNotEmpty()) return snap.take(limit)
        val list = movies
        if (list.isNotEmpty()) {
            val top = list.sortedByDescending { it.added }.take(limit)
            cachedLatestMovies = top
            return top
        }
        val firstCat = vodCategories.firstOrNull()?.id ?: return emptyList()
        return getSectionItems("vod", firstCat).take(limit)
    }

    fun getTopSeries(limit: Int = 10): List<MediaEntry> {
        val snap = cachedTopSeries
        if (snap.isNotEmpty()) return snap.take(limit)
        val list = series
        if (list.isNotEmpty()) {
            val top = list.take(limit)
            cachedTopSeries = top
            return top
        }
        val firstCat = seriesCategories.firstOrNull()?.id ?: return emptyList()
        return getSectionItems("series", firstCat).take(limit)
    }

    fun getSectionItems(section: String, categoryId: String, query: String = ""): List<MediaEntry> {
        val p = getPreset() ?: return emptyList()
        var source = when (section) {
            "vod" -> movies
            "series" -> series
            else -> liveChannels
        }
        var preFiltered = false
        if (source.isEmpty() && categoryId != "ALL" && query.isBlank()) {
            val cacheK = "$section:$categoryId"
            source = categoryItemCache.getOrPut(cacheK) {
                activePriorityRequests.incrementAndGet()
                try {
                    runCatching { fetchSectionStreams(p, section, categoryId) }.getOrDefault(emptyList())
                } finally {
                    activePriorityRequests.decrementAndGet().coerceAtLeast(0)
                }
            }
            preFiltered = true
        }
        val filterCat = !preFiltered && categoryId != "ALL"
        val qLower = query.trim().lowercase()
        if (!filterCat && qLower.isEmpty()) return source
        return source.filter { item ->
            (!filterCat || item.categoryId == categoryId) &&
                (qLower.isEmpty() || item.name.lowercase().contains(qLower) || item.categoryName.lowercase().contains(qLower))
        }
    }

    fun searchAll(query: String): SearchResult {
        val qLower = query.trim().lowercase()
        if (qLower.isEmpty()) return SearchResult(emptyList(), emptyList(), emptyList())
        return SearchResult(
            movies = movies.filter { it.name.lowercase().contains(qLower) }.take(40),
            series = series.filter { it.name.lowercase().contains(qLower) }.take(40),
            liveChannels = liveChannels.filter { it.name.lowercase().contains(qLower) }.take(30)
        )
    }

    fun fetchVodDetails(id: String): VodDetails {
        vodDetailsCache[id]?.let { return it }
        val p = getPreset() ?: throw RuntimeException("Not configured")
        activePriorityRequests.incrementAndGet()
        return try {
            val raw = fetchJsonString(apiUrl(p, "get_vod_info", "&vod_id=${enc(id)}"))
            parseVodDetailsJson(raw, id).also { vodDetailsCache[id] = it }
        } finally {
            activePriorityRequests.decrementAndGet().coerceAtLeast(0)
        }
    }

    fun fetchSeriesDetails(id: String): SeriesDetails {
        seriesDetailsCache[id]?.let { return it }
        val p = getPreset() ?: throw RuntimeException("Not configured")
        activePriorityRequests.incrementAndGet()
        return try {
            val raw = fetchJsonString(apiUrl(p, "get_series_info", "&series_id=${enc(id)}"))
            parseSeriesDetailsJson(raw).also { seriesDetailsCache[id] = it }
        } finally {
            activePriorityRequests.decrementAndGet().coerceAtLeast(0)
        }
    }

    companion object {
        fun parseDurationToMs(raw: String?): Long {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return 0L
            val hms = Regex("""^(\d{1,3}):(\d{1,2}):(\d{1,2})$""").find(text)
            if (hms != null) {
                val h = hms.groupValues[1].toLongOrNull() ?: 0L
                val m = hms.groupValues[2].toLongOrNull() ?: 0L
                val s = hms.groupValues[3].toLongOrNull() ?: 0L
                return ((h * 3600L) + (m * 60L) + s) * 1000L
            }
            val ms = Regex("""^(\d{1,3}):(\d{1,2})$""").find(text)
            if (ms != null) {
                val m = ms.groupValues[1].toLongOrNull() ?: 0L
                val s = ms.groupValues[2].toLongOrNull() ?: 0L
                return ((m * 60L) + s) * 1000L
            }
            val mins = Regex("""^(\d{1,4})\s*(?:min|mins|minutes|m)?$""", RegexOption.IGNORE_CASE).find(text)
            if (mins != null) {
                val m = mins.groupValues[1].toLongOrNull() ?: 0L
                if (m > 0L) return m * 60_000L
            }
            return 0L
        }

        fun resolvePlayUrlWithPreset(rawUrl: String, preset: XtreamPreset): String {
            if (!rawUrl.startsWith("/api/play/")) return rawUrl
            val pathOnly = rawUrl.substringBefore("?").substringBefore("#")
            val parts = pathOnly.removePrefix("/api/play/").split("/", limit = 2)
            if (parts.size != 2) return rawUrl
            val kind = parts[0]
            val file = parts[1]
            val u = URLEncoder.encode(preset.username, "UTF-8").replace("+", "%20")
            val pw = URLEncoder.encode(preset.password, "UTF-8").replace("+", "%20")
            return when (kind) {
                "movie" -> "${preset.serverUrl}/movie/$u/$pw/$file"
                "series" -> "${preset.serverUrl}/series/$u/$pw/$file"
                "live" -> "${preset.serverUrl}/live/$u/$pw/$file"
                else -> rawUrl
            }
        }

        fun parseVodDetailsJson(raw: String, fallbackId: String): VodDetails {
            val root = JSONObject(raw)
            val info = root.optJSONObject("info") ?: JSONObject()
            val md = root.optJSONObject("movie_data") ?: JSONObject()
            val ext = md.optString("container_extension").trim('.').lowercase().ifEmpty { "mkv" }
            val sid = md.optString("stream_id").ifEmpty { fallbackId }
            val backdropArr = info.optJSONArray("backdrop_path")
            val bd = if (backdropArr != null && backdropArr.length() > 0) backdropArr.optString(0) else info.optString("movie_image")
            return VodDetails(
                title = info.optString("name").ifEmpty { md.optString("name") },
                plot = info.optString("plot").ifEmpty { info.optString("description") },
                cast = info.optString("cast").ifEmpty { info.optString("actors") },
                director = info.optString("director"),
                genre = info.optString("genre"),
                releaseDate = info.optString("releasedate"),
                duration = info.optString("duration"),
                rating = info.optString("rating"),
                backdrop = bd,
                ext = ext,
                url = "/api/play/movie/$sid.$ext"
            )
        }

        fun parseSeriesDetailsJson(raw: String): SeriesDetails {
            val root = JSONObject(raw)
            val info = root.optJSONObject("info") ?: JSONObject()
            val seasonsOut = ArrayList<SeasonItem>()
            val epsBySeasonOut = LinkedHashMap<String, List<EpisodeItem>>()

            val epsObj = root.optJSONObject("episodes")
            if (epsObj != null) {
                val keys = epsObj.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }
                for (sKey in keys) {
                    val arr = epsObj.optJSONArray(sKey) ?: continue
                    val list = parseEpisodeArray(arr)
                    seasonsOut.add(SeasonItem(sKey, "Season $sKey", list.size))
                    epsBySeasonOut[sKey] = list
                }
            } else {
                val epsArr = root.optJSONArray("episodes")
                if (epsArr != null && epsArr.length() > 0) {
                    val list = parseEpisodeArray(epsArr)
                    seasonsOut.add(SeasonItem("1", "Season 1", list.size))
                    epsBySeasonOut["1"] = list
                }
            }

            val backdropArr = info.optJSONArray("backdrop_path")
            val bd = if (backdropArr != null && backdropArr.length() > 0) backdropArr.optString(0) else info.optString("cover")
            return SeriesDetails(
                title = info.optString("name"),
                plot = info.optString("plot"),
                cast = info.optString("cast"),
                director = info.optString("director"),
                genre = info.optString("genre"),
                releaseDate = info.optString("releaseDate"),
                rating = info.optString("rating"),
                backdrop = bd,
                seasons = seasonsOut,
                episodesBySeason = epsBySeasonOut
            )
        }

        private fun parseEpisodeArray(arr: JSONArray): List<EpisodeItem> {
            val out = ArrayList<EpisodeItem>(arr.length())
            for (i in 0 until arr.length()) {
                val ep = arr.optJSONObject(i) ?: continue
                val epId = ep.optString("id")
                if (epId.isEmpty()) continue
                val epExt = ep.optString("container_extension").trim('.').lowercase().ifEmpty { "mkv" }
                val epInfo = ep.optJSONObject("info")
                out.add(
                    EpisodeItem(
                        id = epId,
                        episodeNum = ep.optString("episode_num").ifEmpty { (i + 1).toString() },
                        title = ep.optString("title").ifEmpty { "Episode ${i + 1}" },
                        plot = epInfo?.optString("plot") ?: "",
                        duration = epInfo?.optString("duration") ?: "",
                        still = epInfo?.optString("movie_image") ?: "",
                        ext = epExt,
                        url = "/api/play/series/$epId.$epExt"
                    )
                )
            }
            return out
        }
    }
}
