package com.netfilla.player

import android.app.AlertDialog
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.google.android.material.bottomnavigation.BottomNavigationView
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val app by lazy { application as NetFillaApp }
    private val repo by lazy { app.repo }
    private val prefs by lazy { app.prefs }
    private val ioPool = Executors.newFixedThreadPool(4)

    private lateinit var bottomNav: BottomNavigationView
    private lateinit var txtSyncStatus: TextView
    private lateinit var btnProfile: TextView
    private lateinit var layoutLoader: LinearLayout
    private lateinit var progressBoot: ProgressBar
    private lateinit var txtLoaderStatus: TextView
    private lateinit var btnBootRetry: Button

    private lateinit var viewHome: ScrollView
    private lateinit var viewMovies: LinearLayout
    private lateinit var viewSeries: LinearLayout
    private lateinit var viewLiveTv: LinearLayout
    private lateinit var viewMyList: LinearLayout

    private lateinit var imgHero: ImageView
    private lateinit var txtHeroBadge: TextView
    private lateinit var txtHeroTitle: TextView
    private lateinit var txtHeroSub: TextView
    private lateinit var btnHeroPlay: Button
    private lateinit var btnHeroMyList: Button

    private lateinit var sectionContinue: LinearLayout
    private lateinit var sectionTopSeries: LinearLayout
    private lateinit var sectionLatestMovies: LinearLayout
    private lateinit var txtMoviesCount: TextView
    private lateinit var txtSeriesCount: TextView
    private lateinit var txtLiveCount: TextView
    private lateinit var txtMyListEmpty: TextView
    private lateinit var edtLiveFilter: EditText

    private lateinit var continueAdapter: ContinueAdapter
    private lateinit var topSeriesAdapter: TopSeriesAdapter
    private lateinit var homeMoviesAdapter: PosterAdapter
    private lateinit var moviesCatAdapter: CategoryChipAdapter
    private lateinit var moviesAdapter: PosterAdapter
    private lateinit var seriesCatAdapter: CategoryChipAdapter
    private lateinit var seriesAdapter: PosterAdapter
    private lateinit var liveCatAdapter: CategoryChipAdapter
    private lateinit var liveAdapter: LiveChannelAdapter
    private lateinit var myListAdapter: PosterAdapter

    private var activeTabId: Int = R.id.nav_home
    private var moviesCatId = "ALL"
    private var seriesCatId = "ALL"
    private var liveCatId = "ALL"
    private var liveFilter = ""
    private var heroEntry: MediaEntry? = null
    private var syncToken = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private var liveFilterRunnable: Runnable? = null

    private val pageBatchSize = 72
    private var fullMovies: List<MediaEntry> = emptyList()
    private var shownMovies = 0
    private var fullSeries: List<MediaEntry> = emptyList()
    private var shownSeries = 0
    private var fullLive: List<MediaEntry> = emptyList()
    private var shownLive = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupRecyclerViews()
        setupListeners()
        loadCatalog(refresh = false)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (activeTabId != R.id.nav_home) {
                    bottomNav.selectedItemId = R.id.nav_home
                } else {
                    finish()
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        if (layoutLoader.visibility != View.VISIBLE) {
            refreshContinueAndLists()
        }
    }

    private fun bindViews() {
        bottomNav = findViewById(R.id.bottom_nav)
        txtSyncStatus = findViewById(R.id.txt_sync_status)
        btnProfile = findViewById(R.id.btn_profile)
        layoutLoader = findViewById(R.id.layout_loader)
        progressBoot = findViewById(R.id.progress_boot)
        txtLoaderStatus = findViewById(R.id.txt_loader_status)
        btnBootRetry = findViewById(R.id.btn_boot_retry)

        viewHome = findViewById(R.id.view_home)
        viewMovies = findViewById(R.id.view_movies)
        viewSeries = findViewById(R.id.view_series)
        viewLiveTv = findViewById(R.id.view_livetv)
        viewMyList = findViewById(R.id.view_mylist)

        imgHero = findViewById(R.id.img_hero)
        txtHeroBadge = findViewById(R.id.txt_hero_badge)
        txtHeroTitle = findViewById(R.id.txt_hero_title)
        txtHeroSub = findViewById(R.id.txt_hero_sub)
        btnHeroPlay = findViewById(R.id.btn_hero_play)
        btnHeroMyList = findViewById(R.id.btn_hero_mylist)

        sectionContinue = findViewById(R.id.section_continue)
        sectionTopSeries = findViewById(R.id.section_top_series)
        sectionLatestMovies = findViewById(R.id.section_latest_movies)
        txtMoviesCount = findViewById(R.id.txt_movies_count)
        txtSeriesCount = findViewById(R.id.txt_series_count)
        txtLiveCount = findViewById(R.id.txt_live_count)
        txtMyListEmpty = findViewById(R.id.txt_mylist_empty)
        edtLiveFilter = findViewById(R.id.edt_live_filter)
    }

    private fun gridColumns(): Int {
        val screenLayout = resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK
        val isLarge = screenLayout >= Configuration.SCREENLAYOUT_SIZE_LARGE
        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return when {
            isLarge && isLand -> 6
            isLarge || isLand -> 5
            else -> 3
        }
    }

    private fun setupRecyclerViews() {
        val cols = gridColumns()

        continueAdapter = ContinueAdapter { openEntry(it) }
        findViewById<RecyclerView>(R.id.rv_continue).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, RecyclerView.HORIZONTAL, false)
            adapter = continueAdapter
        }

        topSeriesAdapter = TopSeriesAdapter { openEntry(it) }
        findViewById<RecyclerView>(R.id.rv_top_series).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, RecyclerView.HORIZONTAL, false)
            adapter = topSeriesAdapter
        }

        homeMoviesAdapter = PosterAdapter { openEntry(it) }
        findViewById<RecyclerView>(R.id.rv_home_movies).apply {
            layoutManager = GridLayoutManager(this@MainActivity, cols)
            adapter = homeMoviesAdapter
        }

        moviesCatAdapter = CategoryChipAdapter { catId ->
            moviesCatId = catId
            refreshMoviesGrid()
        }
        findViewById<RecyclerView>(R.id.rv_movies_cats).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, RecyclerView.HORIZONTAL, false)
            adapter = moviesCatAdapter
        }
        moviesAdapter = PosterAdapter { openEntry(it) }
        findViewById<RecyclerView>(R.id.rv_movies_grid).apply {
            layoutManager = GridLayoutManager(this@MainActivity, cols)
            adapter = moviesAdapter
            attachGridPagination(this) { appendMoviesPage() }
        }

        seriesCatAdapter = CategoryChipAdapter { catId ->
            seriesCatId = catId
            refreshSeriesGrid()
        }
        findViewById<RecyclerView>(R.id.rv_series_cats).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, RecyclerView.HORIZONTAL, false)
            adapter = seriesCatAdapter
        }
        seriesAdapter = PosterAdapter { openEntry(it) }
        findViewById<RecyclerView>(R.id.rv_series_grid).apply {
            layoutManager = GridLayoutManager(this@MainActivity, cols)
            adapter = seriesAdapter
            attachGridPagination(this) { appendSeriesPage() }
        }

        liveCatAdapter = CategoryChipAdapter { catId ->
            liveCatId = catId
            refreshLiveList()
        }
        findViewById<RecyclerView>(R.id.rv_live_cats).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, RecyclerView.HORIZONTAL, false)
            adapter = liveCatAdapter
        }
        liveAdapter = LiveChannelAdapter(
            isFav = { prefs.isFavorite(it) },
            onToggleFav = { prefs.toggleFavorite(it) },
            onClick = { openEntry(it) }
        )
        findViewById<RecyclerView>(R.id.rv_live_list).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = liveAdapter
            attachGridPagination(this) { appendLivePage() }
        }

        myListAdapter = PosterAdapter { openEntry(it) }
        findViewById<RecyclerView>(R.id.rv_mylist_grid).apply {
            layoutManager = GridLayoutManager(this@MainActivity, cols)
            adapter = myListAdapter
        }
    }

    private fun setupListeners() {
        findViewById<ImageButton>(R.id.btn_search).setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }
        btnProfile.setOnClickListener { showProfileDialog() }
        btnBootRetry.setOnClickListener { loadCatalog(refresh = false) }
        findViewById<TextView>(R.id.btn_jump_series).setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_series
        }
        findViewById<TextView>(R.id.btn_jump_movies).setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_movies
        }
        findViewById<TextView>(R.id.btn_clear_mylist).setOnClickListener {
            prefs.clearFavorites()
            refreshMyListGrid()
            renderHero(heroEntry)
        }

        edtLiveFilter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                liveFilter = s?.toString().orEmpty()
                liveFilterRunnable?.let { mainHandler.removeCallbacks(it) }
                val r = Runnable { refreshLiveList() }
                liveFilterRunnable = r
                mainHandler.postDelayed(r, 160L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        bottomNav.setOnItemSelectedListener { item ->
            switchTab(item.itemId)
            true
        }
    }

    private fun switchTab(tabId: Int) {
        activeTabId = tabId
        viewHome.visibility = if (tabId == R.id.nav_home) View.VISIBLE else View.GONE
        viewMovies.visibility = if (tabId == R.id.nav_movies) View.VISIBLE else View.GONE
        viewSeries.visibility = if (tabId == R.id.nav_series) View.VISIBLE else View.GONE
        viewLiveTv.visibility = if (tabId == R.id.nav_livetv) View.VISIBLE else View.GONE
        viewMyList.visibility = if (tabId == R.id.nav_mylist) View.VISIBLE else View.GONE

        when (tabId) {
            R.id.nav_home -> refreshHome()
            R.id.nav_movies -> refreshMoviesGrid()
            R.id.nav_series -> refreshSeriesGrid()
            R.id.nav_livetv -> refreshLiveList()
            R.id.nav_mylist -> refreshMyListGrid()
        }
    }

    private fun loadCatalog(refresh: Boolean) {
        layoutLoader.visibility = View.VISIBLE
        progressBoot.visibility = View.VISIBLE
        btnBootRetry.visibility = View.GONE
        txtLoaderStatus.text = if (refresh) "Refreshing catalog..." else "Connecting..."

        ioPool.execute {
            try {
                val boot = repo.bootstrap(refresh)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    btnProfile.text = prefs.getProfileName(boot.profileName)
                    moviesCatId = "ALL"
                    seriesCatId = "ALL"
                    liveCatId = "ALL"
                    moviesCatAdapter.submit("All Movies", boot.vodCategories, moviesCatId)
                    seriesCatAdapter.submit("All Series", boot.seriesCategories, seriesCatId)
                    liveCatAdapter.submit("All Channels", boot.liveCategories, liveCatId)

                    layoutLoader.visibility = View.GONE
                    refreshHome()

                    val missing = repo.getMissingSyncSections(refresh)
                    startBackgroundHydrationAndSync(missing)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    progressBoot.visibility = View.GONE
                    btnBootRetry.visibility = View.VISIBLE
                    txtLoaderStatus.text = e.message ?: "Could not connect to server."
                }
            }
        }
    }

    private fun startBackgroundHydrationAndSync(missingSections: List<String>) {
        syncToken += 1
        val token = syncToken

        // 1. Hydrate already-cached full sections in parallel off-disk without blocking UI launch
        ioPool.execute {
            repo.hydrateDiskCachesInParallel()
            runOnUiThread {
                if (isFinishing || isDestroyed || syncToken != token) return@runOnUiThread
                refreshVisibleTab()
            }
        }

        // 2. If Home has nothing cached yet, fetch small starter preview (~0.5s) immediately
        if (repo.movies.isEmpty() && repo.series.isEmpty()) {
            ioPool.execute {
                repo.fetchQuickHomePreview()
                runOnUiThread {
                    if (isFinishing || isDestroyed || syncToken != token) return@runOnUiThread
                    if (activeTabId == R.id.nav_home) refreshHome()
                }
            }
        }

        if (missingSections.isEmpty()) {
            txtSyncStatus.visibility = View.INVISIBLE
            return
        }

        // 3. Sync remaining sections calmly one by one so Xtream rate limits & detail taps stay fast
        val total = missingSections.size
        txtSyncStatus.visibility = View.VISIBLE
        txtSyncStatus.text = "Syncing library (0/$total)..."

        ioPool.execute {
            var completed = 0
            for (sec in missingSections) {
                if (isFinishing || isDestroyed || syncToken != token) break
                runCatching { repo.syncSection(sec) }
                completed += 1
                val doneSnapshot = completed
                runOnUiThread {
                    if (isFinishing || isDestroyed || syncToken != token) return@runOnUiThread
                    if (doneSnapshot < total) {
                        txtSyncStatus.text = "Syncing library ($doneSnapshot/$total)..."
                    } else {
                        txtSyncStatus.visibility = View.INVISIBLE
                    }
                    when (activeTabId) {
                        R.id.nav_home -> refreshHome()
                        R.id.nav_movies -> if (sec == "vod") refreshMoviesGrid()
                        R.id.nav_series -> if (sec == "series") refreshSeriesGrid()
                        R.id.nav_livetv -> if (sec == "live") refreshLiveList()
                    }
                }
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed && syncToken == token) {
                    txtSyncStatus.visibility = View.INVISIBLE
                }
            }
        }
    }

    private fun refreshVisibleTab() {
        when (activeTabId) {
            R.id.nav_home -> refreshHome()
            R.id.nav_movies -> refreshMoviesGrid()
            R.id.nav_series -> refreshSeriesGrid()
            R.id.nav_livetv -> refreshLiveList()
            R.id.nav_mylist -> refreshMyListGrid()
        }
    }

    private fun refreshContinueAndLists() {
        val hist = prefs.getHistory()
        if (hist.isNotEmpty()) {
            sectionContinue.visibility = View.VISIBLE
            continueAdapter.submit(hist)
        } else {
            sectionContinue.visibility = View.GONE
        }
        renderHero(heroEntry)
        if (activeTabId == R.id.nav_mylist) refreshMyListGrid()
    }

    private fun refreshHome() {
        val hist = prefs.getHistory()
        if (hist.isNotEmpty()) {
            sectionContinue.visibility = View.VISIBLE
            continueAdapter.submit(hist)
        } else {
            sectionContinue.visibility = View.GONE
        }

        ioPool.execute {
            val latestMovies = repo.getLatestMovies(18)
            val topSeries = repo.getTopSeries(10)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val hero = latestMovies.firstOrNull() ?: topSeries.firstOrNull()
                heroEntry = hero
                renderHero(hero)

                if (topSeries.isNotEmpty()) {
                    sectionTopSeries.visibility = View.VISIBLE
                    topSeriesAdapter.submit(topSeries)
                } else {
                    sectionTopSeries.visibility = View.GONE
                }

                if (latestMovies.isNotEmpty()) {
                    sectionLatestMovies.visibility = View.VISIBLE
                    homeMoviesAdapter.submit(latestMovies)
                } else {
                    sectionLatestMovies.visibility = View.GONE
                }
            }
        }
    }

    private fun renderHero(hero: MediaEntry?) {
        if (hero == null) {
            txtHeroBadge.text = "NetFilla"
            txtHeroTitle.text = "Loading Library..."
            txtHeroSub.text = "Movies · Web Series · Live TV"
            btnHeroPlay.isEnabled = false
            btnHeroMyList.isEnabled = false
            return
        }
        txtHeroBadge.text = if (hero.mediaType == "series") "Featured Series" else "Featured Movie"
        txtHeroTitle.text = hero.name
        val ratingNum = hero.rating.toDoubleOrNull()
        val ratingStr = if (ratingNum != null && ratingNum > 0.0) " · ★ ${if (ratingNum % 1.0 == 0.0) ratingNum.toInt() else "%.1f".format(ratingNum)}" else ""
        txtHeroSub.text = "${hero.categoryName.ifEmpty { "Featured" }}$ratingStr"

        val imgUrl = hero.backdrop.ifEmpty { hero.poster }
        if (imgUrl.startsWith("http")) {
            Glide.with(this).load(imgUrl).thumbnail(0.2f).diskCacheStrategy(DiskCacheStrategy.ALL).centerCrop().into(imgHero)
        } else {
            imgHero.setImageDrawable(null)
        }

        btnHeroPlay.isEnabled = true
        btnHeroMyList.isEnabled = true
        btnHeroMyList.text = if (prefs.isFavorite(hero)) "✓ In My List" else "+ My List"
        btnHeroPlay.setOnClickListener { openEntry(hero) }
        btnHeroMyList.setOnClickListener {
            prefs.toggleFavorite(hero)
            btnHeroMyList.text = if (prefs.isFavorite(hero)) "✓ In My List" else "+ My List"
        }
    }

    private fun attachGridPagination(rv: RecyclerView, onNeedMore: () -> Unit) {
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0) return
                val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                val total = lm.itemCount
                val last = lm.findLastVisibleItemPosition()
                if (total > 0 && last >= total - 12) {
                    onNeedMore()
                }
            }
        })
    }

    private fun appendMoviesPage() {
        if (shownMovies >= fullMovies.size) return
        val nextEnd = (shownMovies + pageBatchSize).coerceAtMost(fullMovies.size)
        moviesAdapter.appendItems(fullMovies.subList(shownMovies, nextEnd))
        shownMovies = nextEnd
    }

    private fun appendSeriesPage() {
        if (shownSeries >= fullSeries.size) return
        val nextEnd = (shownSeries + pageBatchSize).coerceAtMost(fullSeries.size)
        seriesAdapter.appendItems(fullSeries.subList(shownSeries, nextEnd))
        shownSeries = nextEnd
    }

    private fun appendLivePage() {
        if (shownLive >= fullLive.size) return
        val nextEnd = (shownLive + pageBatchSize).coerceAtMost(fullLive.size)
        liveAdapter.appendItems(fullLive.subList(shownLive, nextEnd))
        shownLive = nextEnd
    }

    private fun refreshMoviesGrid() {
        val selectedCat = moviesCatId
        ioPool.execute {
            val cats = repo.vodCategories
            val useQuick = selectedCat == "ALL" && repo.movies.isEmpty() && cats.isNotEmpty()
            val effectiveCat = if (useQuick) cats.first().id else selectedCat
            val list = repo.getSectionItems("vod", effectiveCat)
            runOnUiThread {
                if (isFinishing || isDestroyed || selectedCat != moviesCatId) return@runOnUiThread
                fullMovies = list
                val initialEnd = list.size.coerceAtMost(pageBatchSize)
                shownMovies = initialEnd
                txtMoviesCount.text = if (useQuick) "Preview · syncing..." else "${list.size} titles"
                moviesAdapter.submit(list.subList(0, initialEnd))
            }
        }
    }

    private fun refreshSeriesGrid() {
        val selectedCat = seriesCatId
        ioPool.execute {
            val cats = repo.seriesCategories
            val useQuick = selectedCat == "ALL" && repo.series.isEmpty() && cats.isNotEmpty()
            val effectiveCat = if (useQuick) cats.first().id else selectedCat
            val list = repo.getSectionItems("series", effectiveCat)
            runOnUiThread {
                if (isFinishing || isDestroyed || selectedCat != seriesCatId) return@runOnUiThread
                fullSeries = list
                val initialEnd = list.size.coerceAtMost(pageBatchSize)
                shownSeries = initialEnd
                txtSeriesCount.text = if (useQuick) "Preview · syncing..." else "${list.size} shows"
                seriesAdapter.submit(list.subList(0, initialEnd))
            }
        }
    }

    private fun refreshLiveList() {
        val selectedCat = liveCatId
        val query = liveFilter
        ioPool.execute {
            val cats = repo.liveCategories
            val useQuick = selectedCat == "ALL" && query.isBlank() && repo.liveChannels.isEmpty() && cats.isNotEmpty()
            val effectiveCat = if (useQuick) cats.first().id else selectedCat
            val list = repo.getSectionItems("live", effectiveCat, query)
            runOnUiThread {
                if (isFinishing || isDestroyed || selectedCat != liveCatId || query != liveFilter) return@runOnUiThread
                fullLive = list
                val initialEnd = list.size.coerceAtMost(pageBatchSize)
                shownLive = initialEnd
                txtLiveCount.text = if (useQuick) "Preview · syncing..." else "${list.size} channels"
                liveAdapter.submit(list.subList(0, initialEnd))
            }
        }
    }

    private fun refreshMyListGrid() {
        val favs = prefs.getFavorites()
        txtMyListEmpty.visibility = if (favs.isEmpty()) View.VISIBLE else View.GONE
        myListAdapter.submit(favs)
    }

    private fun openEntry(item: MediaEntry) {
        if (item.mediaType == "live") {
            prefs.addHistory(item)
            app.pendingEpisodes = emptyList()
            val resolved = repo.resolvePlayUrl(item.url)
            startActivity(
                Intent(this, PlayerActivity::class.java).apply {
                    putExtra(PlayerActivity.EXTRA_TITLE, item.name)
                    putExtra(PlayerActivity.EXTRA_SUBTITLE, item.categoryName.ifEmpty { "Live TV" })
                    putExtra(PlayerActivity.EXTRA_URL, resolved)
                    putExtra(PlayerActivity.EXTRA_MEDIA_TYPE, "live")
                    putExtra(PlayerActivity.EXTRA_MEDIA_KEY, "live:${item.id}")
                }
            )
        } else {
            startActivity(
                Intent(this, DetailsActivity::class.java).apply {
                    putExtra(DetailsActivity.EXTRA_ENTRY_JSON, item.toJson().toString())
                }
            )
        }
    }

    private fun showProfileDialog() {
        val input = EditText(this).apply {
            setText(prefs.getProfileName("NetFilla"))
            setTextColor(0xFFFFFFFF.toInt())
            hint = "Profile name"
            setHintTextColor(0xFF71717A.toInt())
        }
        val summary = "Movies: ${repo.movies.size} titles\n" +
            "Web Series: ${repo.series.size} shows\n" +
            "Live TV: ${repo.liveChannels.size} channels"

        AlertDialog.Builder(this)
            .setTitle("Profile & Library")
            .setMessage(summary)
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { "NetFilla" }
                prefs.setProfileName(name)
                btnProfile.text = name
            }
            .setNeutralButton("Refresh Library") { _, _ ->
                loadCatalog(refresh = true)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        ioPool.shutdownNow()
        super.onDestroy()
    }
}
