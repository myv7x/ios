package com.netfilla.player

import org.junit.Assert.assertEquals
import org.junit.Test

class XtreamRepositoryTest {
    @Test
    fun resolvePlayUrlWithPreset_translatesMovieSeriesAndLivePaths() {
        val preset = XtreamPreset(
            profileName = "NetFilla",
            serverUrl = "http://panel.example.com:8080",
            username = "user_a",
            password = "pass_b",
            output = "m3u8"
        )
        assertEquals(
            "http://panel.example.com:8080/movie/user_a/pass_b/450967.mkv",
            XtreamRepository.resolvePlayUrlWithPreset("/api/play/movie/450967.mkv", preset)
        )
        assertEquals(
            "http://panel.example.com:8080/series/user_a/pass_b/394016.mkv",
            XtreamRepository.resolvePlayUrlWithPreset("/api/play/series/394016.mkv", preset)
        )
        assertEquals(
            "http://panel.example.com:8080/live/user_a/pass_b/802.m3u8",
            XtreamRepository.resolvePlayUrlWithPreset("/api/play/live/802.m3u8", preset)
        )
    }

    @Test
    fun parseVodDetailsJson_handlesMissingInfoArrayAndNormalizesExtension() {
        val json = """
            {
              "info": [],
              "movie_data": {
                "stream_id": 450819,
                "name": "The Gallerist (2026)",
                "container_extension": ".MKV"
              }
            }
        """.trimIndent()
        val parsed = XtreamRepository.parseVodDetailsJson(json, "450819")
        assertEquals("The Gallerist (2026)", parsed.title)
        assertEquals("mkv", parsed.ext)
        assertEquals("/api/play/movie/450819.mkv", parsed.url)
    }

    @Test
    fun parseSeriesDetailsJson_sortsNumericSeasonsAndParsesEpisodes() {
        val json = """
            {
              "info": { "name": "Demo Series", "plot": "Plot here" },
              "episodes": {
                "2": [{ "id": "201", "episode_num": 1, "title": "S2 Ep1", "container_extension": "mkv" }],
                "1": [{ "id": "101", "episode_num": 1, "title": "S1 Ep1", "container_extension": "mp4" }]
              }
            }
        """.trimIndent()
        val parsed = XtreamRepository.parseSeriesDetailsJson(json)
        assertEquals("Demo Series", parsed.title)
        assertEquals(2, parsed.seasons.size)
        assertEquals("1", parsed.seasons[0].seasonNumber)
        assertEquals("2", parsed.seasons[1].seasonNumber)
        assertEquals("/api/play/series/101.mp4", parsed.episodesBySeason["1"]?.first()?.url)
    }

    @Test
    fun parseDurationToMs_supportsClockAndMinuteStrings() {
        assertEquals(10864000L, XtreamRepository.parseDurationToMs("03:01:04"))
        assertEquals(2710000L, XtreamRepository.parseDurationToMs("45:10"))
        assertEquals(7200000L, XtreamRepository.parseDurationToMs("120 min"))
        assertEquals(0L, XtreamRepository.parseDurationToMs(""))
    }

    @Test
    fun seekMath_halfwayProducesExactHalfDurationInsteadOfFivePercent() {
        val total3Hours = 10_864_000L // 3:01:04 -> halfway = 1:30:32 (5,432,000 ms)
        val halfProgress = PlayerActivity.SEEK_MAX / 2
        assertEquals(5_432_000L, PlayerActivity.timeForProgress(halfProgress, PlayerActivity.SEEK_MAX, total3Hours))
        assertEquals(halfProgress, PlayerActivity.progressForTime(5_432_000L, total3Hours, PlayerActivity.SEEK_MAX))
        assertEquals(5_432_000L, PlayerActivity.timeForProgress(50, 100, total3Hours))
    }
}
