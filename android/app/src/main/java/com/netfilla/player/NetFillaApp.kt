package com.netfilla.player

import android.app.Application

class NetFillaApp : Application() {
    lateinit var repo: XtreamRepository
        private set
    lateinit var prefs: UserPrefsStore
        private set

    @Volatile
    var pendingEpisodes: List<EpisodeItem> = emptyList()

    override fun onCreate() {
        super.onCreate()
        repo = XtreamRepository(applicationContext)
        prefs = UserPrefsStore(applicationContext)
    }
}
