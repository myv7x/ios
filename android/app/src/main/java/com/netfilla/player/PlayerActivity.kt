package com.netfilla.player

import android.app.AlertDialog
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.Locale
import kotlin.math.abs

class PlayerActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_SUBTITLE = "subtitle"
        const val EXTRA_URL = "url"
        const val EXTRA_MEDIA_TYPE = "mediaType"
        const val EXTRA_MEDIA_KEY = "mediaKey"
        const val EXTRA_EPISODE_INDEX = "episodeIndex"
        const val EXTRA_SEASON_LABEL = "seasonLabel"
        const val EXTRA_RESUME_MS = "resumeMs"
        const val EXTRA_DURATION_MS = "durationMs"
        const val SEEK_MAX = 10000

        fun timeForProgress(progress: Int, maxProgress: Int, durationMs: Long): Long {
            if (durationMs <= 0L || maxProgress <= 0) return 0L
            val clamped = progress.coerceIn(0, maxProgress).toLong()
            return (durationMs * clamped) / maxProgress.toLong()
        }

        fun progressForTime(positionMs: Long, durationMs: Long, maxProgress: Int): Int {
            if (durationMs <= 0L || maxProgress <= 0) return 0
            val clamped = positionMs.coerceIn(0L, durationMs)
            return ((clamped * maxProgress.toLong()) / durationMs).toInt().coerceIn(0, maxProgress)
        }
    }

    private val app by lazy { application as NetFillaApp }
    private val repo by lazy { app.repo }
    private val prefs by lazy { app.prefs }

    private lateinit var vlcLayout: VLCVideoLayout
    private lateinit var layoutControls: RelativeLayout
    private lateinit var layoutError: LinearLayout
    private lateinit var progressBuffering: ProgressBar
    private lateinit var txtTitle: TextView
    private lateinit var txtSubtitle: TextView
    private lateinit var txtError: TextView
    private lateinit var txtTimeCurrent: TextView
    private lateinit var txtTimeTotal: TextView
    private lateinit var txtGestureHint: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnAudio: TextView
    private lateinit var btnSubtitles: TextView
    private lateinit var btnSpeed: TextView
    private lateinit var btnAspect: TextView
    private lateinit var btnRotate: TextView
    private lateinit var btnLock: TextView
    private lateinit var btnUnlock: TextView
    private lateinit var episodeNavRow: LinearLayout
    private lateinit var btnPrevEp: Button
    private lateinit var btnNextEp: Button

    private var libVlc: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentUrl: String = ""
    private var mediaType: String = "movie"
    private var mediaKey: String = ""
    private var seasonLabel: String = "S1"
    private var episodes: List<EpisodeItem> = emptyList()
    private var episodeIndex: Int = -1
    private var pendingSeekMs: Long = 0L
    private var knownDurationMs: Long = 0L
    private var isSeeking = false
    private var seekHoldUntilMs: Long = 0L
    private var heldSeekTargetMs: Long = 0L
    private var controlsVisible = true
    private var isLocked = false
    private var aspectModeIdx = 0
    private var speedIdx = 2
    private var isLandscape = true
    private var hasStartedPlaying = false
    private var swFallbackTried = false

    private val handler = Handler(Looper.getMainLooper())
    private val hideControlsRunnable = Runnable { setControlsVisible(false) }
    private val hideHintRunnable = Runnable { txtGestureHint.visibility = View.GONE }

    private val aspectModes = arrayOf(
        "Fit" to MediaPlayer.ScaleType.SURFACE_BEST_FIT,
        "Fill" to MediaPlayer.ScaleType.SURFACE_FILL,
        "16:9" to MediaPlayer.ScaleType.SURFACE_16_9,
        "4:3" to MediaPlayer.ScaleType.SURFACE_4_3,
        "Full" to MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
    )

    private val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    private val openSubtitleLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val player = mediaPlayer ?: return@registerForActivityResult
        val added = runCatching { player.addSlave(IMedia.Slave.Type.Subtitle, uri, true) }.getOrDefault(false)
        if (added) {
            showGestureHint("External subtitle loaded")
            handler.postDelayed({ updateTrackBadges() }, 450L)
        } else {
            showGestureHint("Could not attach subtitle file")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveMode()
        setContentView(R.layout.activity_player)

        vlcLayout = findViewById(R.id.vlc_video_layout)
        layoutControls = findViewById(R.id.layout_controls)
        layoutError = findViewById(R.id.layout_error)
        progressBuffering = findViewById(R.id.progress_buffering)
        txtTitle = findViewById(R.id.txt_title)
        txtSubtitle = findViewById(R.id.txt_subtitle)
        txtError = findViewById(R.id.txt_error_message)
        txtTimeCurrent = findViewById(R.id.txt_time_current)
        txtTimeTotal = findViewById(R.id.txt_time_total)
        txtGestureHint = findViewById(R.id.txt_gesture_hint)
        seekBar = findViewById(R.id.seek_bar)
        btnPlayPause = findViewById(R.id.btn_play_pause)
        btnAudio = findViewById(R.id.btn_audio)
        btnSubtitles = findViewById(R.id.btn_subtitles)
        btnSpeed = findViewById(R.id.btn_speed)
        btnAspect = findViewById(R.id.btn_aspect)
        btnRotate = findViewById(R.id.btn_rotate)
        btnLock = findViewById(R.id.btn_lock)
        btnUnlock = findViewById(R.id.btn_unlock)
        episodeNavRow = findViewById(R.id.episode_nav_row)
        btnPrevEp = findViewById(R.id.btn_prev_ep)
        btnNextEp = findViewById(R.id.btn_next_ep)

        txtTitle.text = intent.getStringExtra(EXTRA_TITLE) ?: "NetFilla"
        txtSubtitle.text = intent.getStringExtra(EXTRA_SUBTITLE) ?: ""
        currentUrl = intent.getStringExtra(EXTRA_URL) ?: ""
        mediaType = intent.getStringExtra(EXTRA_MEDIA_TYPE) ?: "movie"
        mediaKey = intent.getStringExtra(EXTRA_MEDIA_KEY) ?: ""
        episodeIndex = intent.getIntExtra(EXTRA_EPISODE_INDEX, -1)
        seasonLabel = intent.getStringExtra(EXTRA_SEASON_LABEL) ?: "S1"
        pendingSeekMs = intent.getLongExtra(EXTRA_RESUME_MS, 0L)
        knownDurationMs = intent.getLongExtra(EXTRA_DURATION_MS, 0L).coerceAtLeast(0L)
        episodes = app.pendingEpisodes

        initVlc()
        wireControls()
        wireGestures()
        updateEpisodeButtons()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isLocked) {
                    setLocked(false)
                } else {
                    finish()
                }
            }
        })

        if (currentUrl.isNotEmpty()) {
            startPlayback(currentUrl, hwDecode = true)
        } else {
            showError("Stream URL is missing.")
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun initVlc() {
        val options = arrayListOf(
            "--network-caching=2500",
            "--http-reconnect",
            "--sub-autodetect-file",
            "--no-drop-late-frames",
            "--no-skip-frames",
            "--aout=opensles,android_audiotrack"
        )
        val vlc = LibVLC(this, options)
        val player = MediaPlayer(vlc)
        player.attachViews(vlcLayout, null, false, false)
        player.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT

        player.setEventListener { event ->
            runOnUiThread {
                when (event.type) {
                    MediaPlayer.Event.Opening -> {
                        layoutError.visibility = View.GONE
                        progressBuffering.visibility = View.VISIBLE
                    }
                    MediaPlayer.Event.Buffering -> {
                        progressBuffering.visibility = if (event.buffering >= 99.5f) View.GONE else View.VISIBLE
                    }
                    MediaPlayer.Event.Playing -> {
                        hasStartedPlaying = true
                        layoutError.visibility = View.GONE
                        progressBuffering.visibility = View.GONE
                        btnPlayPause.setImageResource(R.drawable.ic_pause)
                        if (player.length > 0L) knownDurationMs = player.length
                        if (pendingSeekMs > 2_000L) {
                            val dur = effectiveDurationMs(player)
                            if (dur > 10_000L && pendingSeekMs < dur - 5_000L) {
                                val target = pendingSeekMs
                                pendingSeekMs = 0L
                                applySeek(player, target, dur)
                            } else {
                                pendingSeekMs = 0L
                            }
                        } else {
                            pendingSeekMs = 0L
                        }
                        updateTrackBadges()
                        scheduleControlsHide()
                    }
                    MediaPlayer.Event.Paused -> {
                        btnPlayPause.setImageResource(R.drawable.ic_play)
                        savePlaybackPosition()
                        handler.removeCallbacks(hideControlsRunnable)
                    }
                    MediaPlayer.Event.TimeChanged -> {
                        val pLen = player.length
                        if (pLen > 0L) knownDurationMs = pLen
                        if (!isSeeking) {
                            val now = SystemClock.elapsedRealtime()
                            if (now < seekHoldUntilMs) {
                                updateTimeUi(heldSeekTargetMs, effectiveDurationMs(player))
                            } else {
                                updateTimeUi(player.time, effectiveDurationMs(player))
                            }
                        }
                    }
                    MediaPlayer.Event.LengthChanged -> {
                        val nextLen = if (event.lengthChanged > 0L) event.lengthChanged else player.length
                        if (nextLen > 0L) knownDurationMs = nextLen
                        if (!isSeeking) {
                            updateTimeUi(player.time, effectiveDurationMs(player))
                        }
                    }
                    MediaPlayer.Event.ESAdded,
                    MediaPlayer.Event.ESDeleted,
                    MediaPlayer.Event.ESSelected,
                    MediaPlayer.Event.Vout -> {
                        updateTrackBadges()
                    }
                    MediaPlayer.Event.EndReached -> {
                        prefs.savePosition(mediaKey, 0L, 1L)
                        if (episodeIndex >= 0 && episodeIndex < episodes.size - 1) {
                            playEpisodeAt(episodeIndex + 1)
                        } else {
                            btnPlayPause.setImageResource(R.drawable.ic_play)
                            setControlsVisible(true)
                        }
                    }
                    MediaPlayer.Event.EncounteredError -> {
                        if (!hasStartedPlaying && !swFallbackTried) {
                            swFallbackTried = true
                            startPlayback(currentUrl, hwDecode = false)
                        } else {
                            progressBuffering.visibility = View.GONE
                            showError("Stream connection interrupted or unavailable.")
                        }
                    }
                }
            }
        }

        libVlc = vlc
        mediaPlayer = player
    }

    private fun effectiveDurationMs(player: MediaPlayer?): Long {
        val vlcLen = player?.length ?: 0L
        return if (vlcLen > 0L) vlcLen else knownDurationMs
    }

    private fun startPlayback(url: String, hwDecode: Boolean) {
        val vlc = libVlc ?: return
        val player = mediaPlayer ?: return
        hasStartedPlaying = false
        seekHoldUntilMs = 0L
        if (hwDecode) swFallbackTried = false
        layoutError.visibility = View.GONE
        progressBuffering.visibility = View.VISIBLE
        player.stop()

        val media = Media(vlc, Uri.parse(url)).apply {
            setHWDecoderEnabled(hwDecode, false)
            addOption(":network-caching=2500")
            addOption(":http-user-agent=VLC/3.0.20 LibVLC/3.0.20")
            addOption(":http-reconnect")
            addOption(":sub-autodetect-file")
        }
        player.media = media
        media.release()
        player.rate = speeds[speedIdx]
        updateTrackBadges()
        player.play()
        scheduleControlsHide()
    }

    private fun showError(msg: String) {
        txtError.text = msg
        layoutError.visibility = View.VISIBLE
        setControlsVisible(true)
    }

    private fun wireControls() {
        seekBar.max = SEEK_MAX
        findViewById<ImageButton>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_error_back).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_error_retry).setOnClickListener { startPlayback(currentUrl, hwDecode = true) }

        btnPlayPause.setOnClickListener {
            val player = mediaPlayer ?: return@setOnClickListener
            if (player.isPlaying) {
                player.pause()
            } else {
                player.play()
                scheduleControlsHide()
            }
        }

        findViewById<Button>(R.id.btn_rewind).setOnClickListener { seekBy(-10_000L) }
        findViewById<Button>(R.id.btn_forward).setOnClickListener { seekBy(10_000L) }

        btnAudio.setOnClickListener { showAudioTrackPicker() }
        btnSubtitles.setOnClickListener { showSubtitleTrackPicker() }

        btnSpeed.setOnClickListener {
            speedIdx = (speedIdx + 1) % speeds.size
            val s = speeds[speedIdx]
            btnSpeed.text = "${s}x"
            mediaPlayer?.rate = s
            showGestureHint("Speed: ${s}x")
            scheduleControlsHide()
        }

        btnAspect.setOnClickListener {
            aspectModeIdx = (aspectModeIdx + 1) % aspectModes.size
            val (label, scale) = aspectModes[aspectModeIdx]
            btnAspect.text = label
            mediaPlayer?.videoScale = scale
            showGestureHint("Aspect: $label")
            scheduleControlsHide()
        }

        btnRotate.setOnClickListener {
            isLandscape = !isLandscape
            requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            scheduleControlsHide()
        }

        btnLock.setOnClickListener { setLocked(true) }
        btnUnlock.setOnClickListener { setLocked(false) }

        btnPrevEp.setOnClickListener {
            if (episodeIndex > 0) playEpisodeAt(episodeIndex - 1)
        }
        btnNextEp.setOnClickListener {
            if (episodeIndex in 0 until episodes.size - 1) playEpisodeAt(episodeIndex + 1)
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser && sb != null) {
                    val len = effectiveDurationMs(mediaPlayer)
                    if (len > 0L) {
                        val target = timeForProgress(progress, sb.max, len)
                        txtTimeCurrent.text = formatTime(target)
                        showGestureHint("${formatTime(target)} / ${formatTime(len)}")
                    }
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                isSeeking = true
                handler.removeCallbacks(hideControlsRunnable)
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                isSeeking = false
                val player = mediaPlayer
                val len = effectiveDurationMs(player)
                if (player != null && len > 0L && sb != null) {
                    val target = timeForProgress(sb.progress, sb.max, len)
                    applySeek(player, target, len)
                }
                scheduleControlsHide()
            }
        })
    }

    private fun applySeek(player: MediaPlayer, targetMs: Long, totalMs: Long) {
        val clamped = targetMs.coerceIn(0L, totalMs)
        seekHoldUntilMs = SystemClock.elapsedRealtime() + 800L
        heldSeekTargetMs = clamped
        if (player.length > 0L) {
            player.setTime(clamped, true)
        } else if (totalMs > 0L) {
            player.setPosition((clamped.toFloat() / totalMs.toFloat()).coerceIn(0f, 0.999f), true)
        }
        updateTimeUi(clamped, totalMs)
    }

    private fun setLocked(locked: Boolean) {
        isLocked = locked
        if (locked) {
            layoutControls.visibility = View.GONE
            btnUnlock.visibility = View.VISIBLE
            handler.removeCallbacks(hideControlsRunnable)
        } else {
            btnUnlock.visibility = View.GONE
            setControlsVisible(true)
        }
    }

    private fun updateEpisodeButtons() {
        val hasList = episodes.size > 1 && episodeIndex >= 0
        episodeNavRow.visibility = if (hasList) View.VISIBLE else View.GONE
        if (hasList) {
            btnPrevEp.isEnabled = episodeIndex > 0
            btnPrevEp.alpha = if (btnPrevEp.isEnabled) 1f else 0.4f
            btnNextEp.isEnabled = episodeIndex < episodes.size - 1
            btnNextEp.alpha = if (btnNextEp.isEnabled) 1f else 0.4f
        }
    }

    private fun playEpisodeAt(idx: Int) {
        val ep = episodes.getOrNull(idx) ?: return
        savePlaybackPosition()
        episodeIndex = idx
        txtSubtitle.text = "$seasonLabel E${ep.episodeNum} · ${ep.title}"
        mediaKey = "series:${ep.id}"
        currentUrl = repo.resolvePlayUrl(ep.url)
        pendingSeekMs = prefs.getPosition(mediaKey)
        knownDurationMs = XtreamRepository.parseDurationToMs(ep.duration)
        updateEpisodeButtons()
        startPlayback(currentUrl, hwDecode = true)
    }

    private fun wireGestures() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        var startY = 0f
        var startVol = 0
        var startBrightness = 0.5f
        var draggingRight = false
        var verticalDragging = false

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isLocked) {
                    btnUnlock.visibility = if (btnUnlock.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                } else {
                    setControlsVisible(!controlsVisible)
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isLocked) return true
                val width = vlcLayout.width.coerceAtLeast(1)
                if (e.x < width * 0.4f) {
                    seekBy(-10_000L)
                    showGestureHint("-10s")
                } else if (e.x > width * 0.6f) {
                    seekBy(10_000L)
                    showGestureHint("+10s")
                } else {
                    btnPlayPause.performClick()
                }
                return true
            }
        })

        vlcLayout.setOnTouchListener { v, event ->
            detector.onTouchEvent(event)
            if (isLocked) return@setOnTouchListener true
            val height = v.height.coerceAtLeast(1)
            val width = v.width.coerceAtLeast(1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.y
                    draggingRight = event.x > width * 0.5f
                    verticalDragging = false
                    startVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val curB = window.attributes.screenBrightness
                    startBrightness = if (curB < 0f) 0.5f else curB
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = startY - event.y
                    if (!verticalDragging && abs(dy) > 36f) verticalDragging = true
                    if (verticalDragging) {
                        val delta = dy / (height * 0.65f)
                        if (draggingRight) {
                            val newVol = (startVol + (delta * maxVol).toInt()).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                            showGestureHint("Volume: ${(newVol * 100) / maxVol}%")
                        } else {
                            val newB = (startBrightness + delta).coerceIn(0.05f, 1.0f)
                            val lp = window.attributes
                            lp.screenBrightness = newB
                            window.attributes = lp
                            showGestureHint("Brightness: ${(newB * 100).toInt()}%")
                        }
                    }
                }
            }
            true
        }
    }

    private fun seekBy(deltaMs: Long) {
        val player = mediaPlayer ?: return
        val len = effectiveDurationMs(player)
        if (len <= 0L) return
        val base = if (SystemClock.elapsedRealtime() < seekHoldUntilMs) heldSeekTargetMs else player.time.coerceAtLeast(0L)
        val next = (base + deltaMs).coerceIn(0L, len)
        applySeek(player, next, len)
        scheduleControlsHide()
    }

    private fun readTrackInfoMap(player: MediaPlayer, type: Int): Map<Int, String> {
        val media = player.media ?: return emptyMap()
        val out = HashMap<Int, String>()
        try {
            val count = media.trackCount
            for (i in 0 until count) {
                val track = media.getTrack(i) ?: continue
                if (track.type != type) continue
                val parts = ArrayList<String>(4)
                val desc = track.description?.trim().orEmpty()
                val lang = track.language?.trim().orEmpty()
                val codec = track.codec?.trim()?.uppercase(Locale.US).orEmpty()
                if (lang.isNotEmpty() && !desc.contains(lang, ignoreCase = true)) {
                    parts.add(lang.uppercase(Locale.US))
                }
                if (desc.isNotEmpty()) parts.add(desc)
                if (codec.isNotEmpty() && !desc.contains(codec, ignoreCase = true)) {
                    parts.add(codec)
                }
                if (track is IMedia.AudioTrack && track.channels > 0) {
                    val ch = when (track.channels) {
                        1 -> "Mono"
                        2 -> "Stereo"
                        6 -> "5.1"
                        8 -> "7.1"
                        else -> "${track.channels}ch"
                    }
                    if (!desc.contains(ch, ignoreCase = true)) parts.add(ch)
                }
                val label = parts.joinToString(" · ")
                if (label.isNotEmpty()) out[track.id] = label
            }
        } catch (_: Exception) {
        } finally {
            media.release()
        }
        return out
    }

    private fun updateTrackBadges() {
        val player = mediaPlayer ?: return
        val audioReal = (player.audioTracks ?: emptyArray()).count { it.id != -1 }
        val spuReal = (player.spuTracks ?: emptyArray()).count { it.id != -1 }
        btnAudio.text = if (audioReal > 0) "Audio ($audioReal)" else "Audio"
        btnSubtitles.text = if (spuReal > 0) "Sub ($spuReal)" else "Subtitles"
    }

    private fun showAudioTrackPicker() {
        val player = mediaPlayer ?: return
        val rawTracks = player.audioTracks ?: emptyArray()
        if (rawTracks.isEmpty()) {
            player.media?.let { m ->
                try {
                    m.parseAsync()
                } catch (_: Exception) {
                } finally {
                    m.release()
                }
            }
            AlertDialog.Builder(this)
                .setTitle("Audio Dub / Tracks")
                .setMessage("No switchable audio tracks are reported yet. Multi-audio tracks appear once the stream container finishes loading.")
                .setPositiveButton("Refresh Tracks") { _, _ ->
                    handler.postDelayed({ showAudioTrackPicker() }, 400L)
                }
                .setNegativeButton("Close", null)
                .show()
            return
        }

        val metaMap = readTrackInfoMap(player, IMedia.Track.Type.Audio)
        val tracks = rawTracks.toList()
        val names = tracks.map { t ->
            if (t.id == -1) {
                "Off (Mute Audio)"
            } else {
                val base = t.name?.trim().takeIf { !it.isNullOrEmpty() } ?: "Track ${t.id}"
                val extra = metaMap[t.id]
                if (!extra.isNullOrEmpty() && !base.contains(extra, ignoreCase = true)) {
                    "$extra — $base"
                } else {
                    base
                }
            }
        }.toTypedArray()

        val activeId = player.audioTrack
        val currentIdx = tracks.indexOfFirst { it.id == activeId }.let { idx ->
            if (idx >= 0) idx else tracks.indexOfFirst { it.id != -1 }.coerceAtLeast(0)
        }

        AlertDialog.Builder(this)
            .setTitle("Audio Dub / Track (${tracks.count { it.id != -1 }})")
            .setSingleChoiceItems(names, currentIdx) { dlg, which ->
                val chosen = tracks[which]
                player.audioTrack = chosen.id
                updateTrackBadges()
                showGestureHint("Audio: ${names[which]}")
                dlg.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showSubtitleTrackPicker() {
        val player = mediaPlayer ?: return
        val rawTracks = (player.spuTracks ?: emptyArray()).toList()
        val metaMap = readTrackInfoMap(player, IMedia.Track.Type.Text)

        val merged = ArrayList<Pair<Int, String>>()
        merged.add(-1 to "Off (Disable Subtitles)")
        for (t in rawTracks) {
            if (t.id == -1) continue
            val base = t.name?.trim().takeIf { !it.isNullOrEmpty() } ?: "Sub ${t.id}"
            val extra = metaMap[t.id]
            val label = if (!extra.isNullOrEmpty() && !base.contains(extra, ignoreCase = true)) {
                "$extra — $base"
            } else {
                base
            }
            merged.add(t.id to label)
        }

        val activeId = player.spuTrack
        val currentIdx = merged.indexOfFirst { it.first == activeId }.coerceAtLeast(0)
        val labels = merged.map { it.second }.toTypedArray()
        val title = if (merged.size > 1) "Subtitles (${merged.size - 1})" else "Subtitles (None embedded)"

        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels, currentIdx) { dlg, which ->
                val chosen = merged[which]
                player.spuTrack = chosen.first
                updateTrackBadges()
                showGestureHint(if (chosen.first == -1) "Subtitles: Off" else "Sub: ${chosen.second}")
                dlg.dismiss()
            }
            .setNeutralButton("+ Load .SRT / .VTT") { _, _ ->
                openSubtitleLauncher.launch(arrayOf("*/*"))
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun setControlsVisible(visible: Boolean) {
        if (isLocked) return
        controlsVisible = visible
        layoutControls.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible && mediaPlayer?.isPlaying == true) {
            scheduleControlsHide()
        } else if (!visible) {
            handler.removeCallbacks(hideControlsRunnable)
        }
    }

    private fun scheduleControlsHide() {
        handler.removeCallbacks(hideControlsRunnable)
        if (mediaPlayer?.isPlaying == true) {
            handler.postDelayed(hideControlsRunnable, 4000L)
        }
    }

    private fun showGestureHint(text: String) {
        txtGestureHint.text = text
        txtGestureHint.visibility = View.VISIBLE
        handler.removeCallbacks(hideHintRunnable)
        handler.postDelayed(hideHintRunnable, 1200L)
    }

    private fun updateTimeUi(currentMs: Long, totalMs: Long) {
        txtTimeCurrent.text = formatTime(currentMs)
        if (totalMs > 0L) {
            txtTimeTotal.text = formatTime(totalMs)
            seekBar.isEnabled = true
            seekBar.progress = progressForTime(currentMs, totalMs, seekBar.max)
        } else {
            txtTimeTotal.text = if (mediaType == "live") "LIVE" else "0:00"
            seekBar.isEnabled = false
            seekBar.progress = 0
        }
    }

    private fun savePlaybackPosition() {
        if (mediaType == "live" || mediaKey.isEmpty()) return
        val player = mediaPlayer ?: return
        prefs.savePosition(mediaKey, player.time, effectiveDurationMs(player))
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L)) / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    override fun onPause() {
        super.onPause()
        savePlaybackPosition()
        mediaPlayer?.let {
            if (it.isPlaying) it.pause()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        savePlaybackPosition()
        mediaPlayer?.let {
            try {
                it.stop()
                it.detachViews()
                it.release()
            } catch (_: Exception) {
            }
        }
        libVlc?.release()
        mediaPlayer = null
        libVlc = null
        super.onDestroy()
    }
}
