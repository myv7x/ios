package com.netfilla.player

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

class SearchActivity : AppCompatActivity() {
    private val app by lazy { application as NetFillaApp }
    private val repo by lazy { app.repo }
    private val prefs by lazy { app.prefs }
    private val ioPool = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var edtQuery: EditText
    private lateinit var txtMeta: TextView
    private lateinit var adapter: PosterAdapter
    private var pendingRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)

        edtQuery = findViewById(R.id.edt_query)
        txtMeta = findViewById(R.id.txt_meta)

        findViewById<ImageButton>(R.id.btn_back).setOnClickListener { finish() }

        val screenSize = resources.configuration.screenLayout and Configuration.SCREENLAYOUT_SIZE_MASK
        val cols = if (screenSize >= Configuration.SCREENLAYOUT_SIZE_LARGE) 5 else 3

        adapter = PosterAdapter { item ->
            if (item.mediaType == "live") {
                prefs.addHistory(item)
                app.pendingEpisodes = emptyList()
                val direct = repo.resolvePlayUrl(item.url)
                startActivity(
                    Intent(this, PlayerActivity::class.java).apply {
                        putExtra(PlayerActivity.EXTRA_TITLE, item.name)
                        putExtra(PlayerActivity.EXTRA_SUBTITLE, item.categoryName.ifEmpty { "Live TV" })
                        putExtra(PlayerActivity.EXTRA_URL, direct)
                        putExtra(PlayerActivity.EXTRA_MEDIA_TYPE, "live")
                        putExtra(PlayerActivity.EXTRA_MEDIA_KEY, "live:${item.id}")
                    }
                )
            } else {
                startActivity(
                    Intent(this, DetailsActivity::class.java)
                        .putExtra(DetailsActivity.EXTRA_ENTRY_JSON, item.toJson().toString())
                )
            }
        }

        findViewById<RecyclerView>(R.id.rv_results).apply {
            layoutManager = GridLayoutManager(this@SearchActivity, cols)
            adapter = this@SearchActivity.adapter
        }

        edtQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString().orEmpty()
                pendingRunnable?.let { handler.removeCallbacks(it) }
                val r = Runnable { runSearch(q) }
                pendingRunnable = r
                handler.postDelayed(r, 180L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        edtQuery.requestFocus()
    }

    private fun runSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            txtMeta.text = "Type to search across Movies, Web Series & Live TV"
            adapter.submit(emptyList())
            return
        }
        txtMeta.text = "Searching..."
        ioPool.execute {
            val res = repo.searchAll(trimmed)
            val combined = res.movies + res.series + res.liveChannels
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                txtMeta.text = if (combined.isNotEmpty()) {
                    "Showing ${combined.size} matches"
                } else {
                    "No matching titles found."
                }
                adapter.submit(combined)
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        ioPool.shutdownNow()
        super.onDestroy()
    }
}
