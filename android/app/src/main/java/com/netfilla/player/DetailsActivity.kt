package com.netfilla.player

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import org.json.JSONObject
import java.util.concurrent.Executors

class DetailsActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_ENTRY_JSON = "entry_json"
    }

    private val app by lazy { application as NetFillaApp }
    private val repo by lazy { app.repo }
    private val prefs by lazy { app.prefs }
    private val ioPool = Executors.newFixedThreadPool(2)

    private lateinit var item: MediaEntry
    private var resolvedPlayUrl: String = ""
    private var vodDurationMs: Long = 0L
    private var activeEpisodes: List<EpisodeItem> = emptyList()
    private var activeSeasonNumber: String = "1"
    private var seriesDetails: SeriesDetails? = null

    private lateinit var imgBackdrop: ImageView
    private lateinit var txtTitle: TextView
    private lateinit var txtMeta: TextView
    private lateinit var btnPlay: Button
    private lateinit var btnMyList: Button
    private lateinit var txtPlot: TextView
    private lateinit var txtCast: TextView
    private lateinit var txtDirector: TextView
    private lateinit var sectionEpisodes: LinearLayout
    private lateinit var progressEpisodes: ProgressBar
    private lateinit var rvSeasons: RecyclerView
    private lateinit var rvEpisodes: RecyclerView
    private lateinit var rvSimilar: RecyclerView

    private lateinit var episodeAdapter: EpisodeAdapter
    private lateinit var similarAdapter: PosterAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_details)

        val rawJson = intent.getStringExtra(EXTRA_ENTRY_JSON) ?: "{}"
        item = MediaEntry.fromJson(JSONObject(rawJson))
        resolvedPlayUrl = item.url

        imgBackdrop = findViewById(R.id.img_backdrop)
        txtTitle = findViewById(R.id.txt_title)
        txtMeta = findViewById(R.id.txt_meta)
        btnPlay = findViewById(R.id.btn_play)
        btnMyList = findViewById(R.id.btn_mylist)
        txtPlot = findViewById(R.id.txt_plot)
        txtCast = findViewById(R.id.txt_cast)
        txtDirector = findViewById(R.id.txt_director)
        sectionEpisodes = findViewById(R.id.section_episodes)
        progressEpisodes = findViewById(R.id.progress_episodes)
        rvSeasons = findViewById(R.id.rv_seasons)
        rvEpisodes = findViewById(R.id.rv_episodes)
        rvSimilar = findViewById(R.id.rv_similar)

        findViewById<ImageButton>(R.id.btn_back).setOnClickListener { finish() }

        val isSeries = item.mediaType == "series"
        txtTitle.text = item.name
        txtMeta.text = item.categoryName
        txtPlot.text = "Loading details..."
        btnPlay.text = if (isSeries) "Play Episode 1" else "Play Movie"
        updateMyListButton()

        val initialImg = item.backdrop.ifEmpty { item.poster }
        if (initialImg.startsWith("http")) {
            Glide.with(this).load(initialImg).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).centerCrop().into(imgBackdrop)
        }

        btnMyList.setOnClickListener {
            prefs.toggleFavorite(item)
            updateMyListButton()
        }

        btnPlay.setOnClickListener {
            if (!isSeries && resolvedPlayUrl.isNotEmpty()) {
                launchPlayer(
                    title = item.name,
                    subtitle = item.categoryName.ifEmpty { "Movie" },
                    rawUrl = resolvedPlayUrl,
                    mediaType = "movie",
                    mediaKey = "movie:${item.id}",
                    episodes = emptyList(),
                    epIndex = -1,
                    durationMs = vodDurationMs
                )
            } else if (isSeries && activeEpisodes.isNotEmpty()) {
                val first = activeEpisodes.first()
                launchPlayer(
                    title = item.name,
                    subtitle = "S$activeSeasonNumber E${first.episodeNum} · ${first.title}",
                    rawUrl = first.url,
                    mediaType = "series",
                    mediaKey = "series:${first.id}",
                    episodes = activeEpisodes,
                    epIndex = 0,
                    durationMs = XtreamRepository.parseDurationToMs(first.duration)
                )
            }
        }

        similarAdapter = PosterAdapter { nextItem ->
            if (nextItem.mediaType == "live") {
                prefs.addHistory(nextItem)
                launchPlayer(nextItem.name, nextItem.categoryName, nextItem.url, "live", "live:${nextItem.id}", emptyList(), -1, 0L)
            } else {
                startActivity(Intent(this, DetailsActivity::class.java).putExtra(EXTRA_ENTRY_JSON, nextItem.toJson().toString()))
            }
        }
        rvSimilar.layoutManager = GridLayoutManager(this, 3)
        rvSimilar.adapter = similarAdapter

        val similarList = repo.getSectionItems(if (isSeries) "series" else "vod", item.categoryId)
            .filter { it.id != item.id }
            .take(12)
        similarAdapter.submit(similarList)

        if (isSeries) {
            sectionEpisodes.visibility = View.VISIBLE
            progressEpisodes.visibility = View.VISIBLE
            rvSeasons.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)

            rvEpisodes.layoutManager = LinearLayoutManager(this)
            episodeAdapter = EpisodeAdapter(initialImg) { ep, idx ->
                launchPlayer(
                    title = item.name,
                    subtitle = "S$activeSeasonNumber E${ep.episodeNum} · ${ep.title}",
                    rawUrl = ep.url,
                    mediaType = "series",
                    mediaKey = "series:${ep.id}",
                    episodes = activeEpisodes,
                    epIndex = idx,
                    durationMs = XtreamRepository.parseDurationToMs(ep.duration)
                )
            }
            rvEpisodes.adapter = episodeAdapter
        }

        fetchDetails(isSeries)
    }

    private fun updateMyListButton() {
        btnMyList.text = if (prefs.isFavorite(item)) "✓ In My List" else "+ My List"
    }

    private fun fetchDetails(isSeries: Boolean) {
        ioPool.execute {
            try {
                if (isSeries) {
                    val details = repo.fetchSeriesDetails(item.id)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        seriesDetails = details
                        progressEpisodes.visibility = View.GONE
                        applyMetadata(
                            backdrop = details.backdrop,
                            plot = details.plot,
                            cast = details.cast,
                            director = details.director,
                            releaseDate = details.releaseDate,
                            genre = details.genre,
                            duration = "",
                            rating = details.rating,
                            ext = ""
                        )
                        val firstSeason = details.seasons.firstOrNull()?.seasonNumber
                        if (firstSeason != null) {
                            rvSeasons.visibility = if (details.seasons.size > 1) View.VISIBLE else View.GONE
                            if (details.seasons.size > 1) {
                                rvSeasons.adapter = SeasonChipAdapter(details.seasons, firstSeason) { sn -> selectSeason(sn) }
                            }
                            selectSeason(firstSeason)
                        } else {
                            txtPlot.text = details.plot.ifEmpty { "No episodes available for this series." }
                        }
                    }
                } else {
                    val details = repo.fetchVodDetails(item.id)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (details.url.isNotEmpty()) resolvedPlayUrl = details.url
                        vodDurationMs = XtreamRepository.parseDurationToMs(details.duration)
                        applyMetadata(
                            backdrop = details.backdrop,
                            plot = details.plot,
                            cast = details.cast,
                            director = details.director,
                            releaseDate = details.releaseDate,
                            genre = details.genre,
                            duration = details.duration,
                            rating = details.rating,
                            ext = details.ext
                        )
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progressEpisodes.visibility = View.GONE
                    txtPlot.text = "Ready to stream."
                }
            }
        }
    }

    private fun applyMetadata(
        backdrop: String,
        plot: String,
        cast: String,
        director: String,
        releaseDate: String,
        genre: String,
        duration: String,
        rating: String,
        ext: String
    ) {
        if (backdrop.startsWith("http")) {
            Glide.with(this).load(backdrop).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).centerCrop().into(imgBackdrop)
        }
        txtPlot.text = plot.ifEmpty { "No description available." }
        txtCast.text = if (cast.isNotEmpty()) "Starring: $cast" else ""
        txtCast.visibility = if (cast.isNotEmpty()) View.VISIBLE else View.GONE
        txtDirector.text = if (director.isNotEmpty()) "Director: $director" else ""
        txtDirector.visibility = if (director.isNotEmpty()) View.VISIBLE else View.GONE

        val rNum = rating.toDoubleOrNull()
        val ratingPart = if (rNum != null && rNum > 0.0) "★ ${if (rNum % 1.0 == 0.0) rNum.toInt() else "%.1f".format(rNum)}" else ""
        val parts = listOf(
            releaseDate.take(4),
            genre.ifEmpty { item.categoryName },
            duration,
            ratingPart,
            ext.uppercase()
        ).filter { it.isNotBlank() }
        txtMeta.text = parts.joinToString(" · ")
    }

    private fun selectSeason(seasonNumber: String) {
        activeSeasonNumber = seasonNumber
        val eps = seriesDetails?.episodesBySeason?.get(seasonNumber).orEmpty()
        activeEpisodes = eps
        episodeAdapter.submit(eps)
    }

    private fun launchPlayer(
        title: String,
        subtitle: String,
        rawUrl: String,
        mediaType: String,
        mediaKey: String,
        episodes: List<EpisodeItem>,
        epIndex: Int,
        durationMs: Long = 0L
    ) {
        prefs.addHistory(item)
        app.pendingEpisodes = episodes
        val directUrl = repo.resolvePlayUrl(rawUrl)
        val savedPos = prefs.getPosition(mediaKey)
        startActivity(
            Intent(this, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_TITLE, title)
                putExtra(PlayerActivity.EXTRA_SUBTITLE, subtitle)
                putExtra(PlayerActivity.EXTRA_URL, directUrl)
                putExtra(PlayerActivity.EXTRA_MEDIA_TYPE, mediaType)
                putExtra(PlayerActivity.EXTRA_MEDIA_KEY, mediaKey)
                putExtra(PlayerActivity.EXTRA_EPISODE_INDEX, epIndex)
                putExtra(PlayerActivity.EXTRA_SEASON_LABEL, "S$activeSeasonNumber")
                putExtra(PlayerActivity.EXTRA_RESUME_MS, savedPos)
                putExtra(PlayerActivity.EXTRA_DURATION_MS, durationMs)
            }
        )
    }

    override fun onDestroy() {
        ioPool.shutdownNow()
        super.onDestroy()
    }

    private class SeasonChipAdapter(
        private val seasons: List<SeasonItem>,
        initialSeason: String,
        private val onSelect: (String) -> Unit
    ) : RecyclerView.Adapter<CategoryChipAdapter.VH>() {
        private var activeSeason = initialSeason

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): CategoryChipAdapter.VH {
            val v = layoutInflaterFrom(parent).inflate(R.layout.item_category_chip, parent, false)
            return CategoryChipAdapter.VH(v)
        }

        override fun getItemCount(): Int = seasons.size

        override fun onBindViewHolder(h: CategoryChipAdapter.VH, pos: Int) {
            val s = seasons[pos]
            val active = s.seasonNumber == activeSeason
            h.txt.text = "${s.name} (${s.episodeCount})"
            h.txt.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip_inactive)
            h.txt.setTextColor(if (active) 0xFF09090B.toInt() else 0xFFA1A1AA.toInt())
            h.itemView.setOnClickListener {
                activeSeason = s.seasonNumber
                notifyDataSetChanged()
                onSelect(s.seasonNumber)
            }
        }

        private fun layoutInflaterFrom(parent: android.view.ViewGroup) =
            android.view.LayoutInflater.from(parent.context)
    }
}
