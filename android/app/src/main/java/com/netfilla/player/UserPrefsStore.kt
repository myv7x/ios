package com.netfilla.player

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class UserPrefsStore(context: Context) {
    private val sp = context.getSharedPreferences("netfilla_native_prefs", Context.MODE_PRIVATE)

    fun getProfileName(defaultName: String): String {
        val saved = sp.getString("profile_name", "")?.trim().orEmpty()
        return saved.ifEmpty { defaultName.ifEmpty { "NetFilla" } }
    }

    fun setProfileName(name: String) {
        sp.edit().putString("profile_name", name.trim()).apply()
    }

    private fun keyFor(item: MediaEntry): String = "${item.mediaType}:${item.id.ifEmpty { item.url }}"

    fun getFavorites(): List<MediaEntry> = parseEntryList(sp.getString("favorites", "[]"))

    fun isFavorite(item: MediaEntry): Boolean {
        val k = keyFor(item)
        return getFavorites().any { keyFor(it) == k }
    }

    fun toggleFavorite(item: MediaEntry): Boolean {
        val current = getFavorites().toMutableList()
        val k = keyFor(item)
        val idx = current.indexOfFirst { keyFor(it) == k }
        val nowSaved: Boolean
        if (idx >= 0) {
            current.removeAt(idx)
            nowSaved = false
        } else {
            current.add(0, item)
            nowSaved = true
        }
        saveEntryList("favorites", current)
        return nowSaved
    }

    fun clearFavorites() {
        sp.edit().putString("favorites", "[]").apply()
    }

    fun getHistory(): List<MediaEntry> = parseEntryList(sp.getString("history", "[]"))

    fun addHistory(item: MediaEntry) {
        val current = getHistory().toMutableList()
        val k = keyFor(item)
        current.removeAll { keyFor(it) == k }
        current.add(0, item)
        saveEntryList("history", current.take(20))
    }

    fun savePosition(mediaKey: String, positionMs: Long, durationMs: Long) {
        if (mediaKey.isEmpty()) return
        val effective = if (durationMs > 0L && positionMs > durationMs - 15_000L) 0L else positionMs.coerceAtLeast(0L)
        sp.edit().putLong("pos_$mediaKey", effective).apply()
    }

    fun getPosition(mediaKey: String): Long {
        if (mediaKey.isEmpty()) return 0L
        return sp.getLong("pos_$mediaKey", 0L).coerceAtLeast(0L)
    }

    private fun saveEntryList(key: String, list: List<MediaEntry>) {
        val arr = JSONArray()
        for (item in list) arr.put(item.toJson())
        sp.edit().putString(key, arr.toString()).apply()
    }

    private fun parseEntryList(raw: String?): List<MediaEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<MediaEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(MediaEntry.fromJson(o))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }
}
