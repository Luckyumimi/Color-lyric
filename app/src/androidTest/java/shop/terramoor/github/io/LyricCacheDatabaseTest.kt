package shop.terramoor.github.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.andrealtb.coloroslyrics.provider.universal.NoLyricPolicy
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsConfig
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsTranslator
import io.github.andrealtb.coloroslyrics.provider.universal.cache.CachedAiTranslation
import io.github.andrealtb.coloroslyrics.provider.universal.cache.LyricCacheDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class LyricCacheDatabaseTest {
    @Test
    fun migratesOldLyricsWithoutExpiryAndDoesNotRestoreDeletedRows() = withDatabase { db, legacy ->
        val now = TimeUnit.DAYS.toMillis(30)
        val original = lyric("Song").put("colorLyricCachedAt", 1L)
        legacy.writeText(JSONObject().apply {
            put("v9|song|artist", JSONObject().put("noLyric", true).put("colorLyricCachedAt", now).toString())
            put("v7|song|artist", original.toString())
            put("v9|other|artist", lyric("Other").toString())
        }.toString())

        LyricCacheDatabase(db, legacy) { now }.use { cache ->
            assertEquals(2, cache.page(0).total)
            assertEquals(listOf("Song"), cache.page(1).rows.map { it.title })
            val entry = checkNotNull(cache.find(" song ", "ARTIST"))
            assertEquals(original.optString("lyric"), JSONObject(entry.second).optString("lyric"))
            assertTrue(cache.updateByKey(entry.first, lyric("Song", "edited").toString()))
            assertTrue(cache.removeByKey(cache.page(0).rows.first().key))
        }
        LyricCacheDatabase(db, legacy) { now + TimeUnit.DAYS.toMillis(365) }.use { cache ->
            assertNull(cache.get("Other", "Artist"))
            cache.put("Song", "Artist", JSONObject().put("noLyric", true).toString())
            assertEquals("[00:01.000]edited", JSONObject(checkNotNull(cache.get("Song", "Artist"))).optString("lyric"))
            assertEquals(1, cache.clear().songs)
        }
        LyricCacheDatabase(db, legacy).use { cache -> assertEquals(0, cache.page(0).total) }
    }

    @Test
    fun automaticCacheSeparatesVersionsAndRejectsWritesStartedBeforeClear() = withDatabase { db, legacy ->
        LyricCacheDatabase(db, legacy).use { cache ->
            val studio = lyric("Song", "studio").put("album", "Studio").put("durationMs", 180_000L).toString()
            val live = lyric("Song", "live").put("album", "Live").put("durationMs", 240_000L).toString()
            val oldGeneration = cache.writeGeneration()
            cache.put("Song", "Artist", studio, versioned = true, generation = oldGeneration)
            cache.put("Song", "Artist", live, versioned = true, generation = oldGeneration)
            assertEquals(2, cache.page(0).total)
            assertNotNull(cache.findVersion("Song", "Artist", "Studio", 180_500L, "auto"))
            assertNull(cache.findVersion("Song", "Artist", "Studio", 240_000L, "auto"))
            assertNull(cache.findVersion("Song", "Artist", "Studio", 180_000L, "auto") { false })
            assertEquals(2, cache.clear().songs)
            cache.put("Song", "Artist", live, versioned = true, generation = oldGeneration)
            assertEquals(0, cache.page(0).total)
            cache.put("Song", "Artist", studio, versioned = true, generation = cache.writeGeneration())
            assertEquals(1, cache.page(0).total)
        }
    }

    @Test
    fun searchFindsUnloadedSongsAndUsesFilteredOffsets() = withDatabase { db, legacy ->
        LyricCacheDatabase(db, legacy).use { cache ->
            repeat(102) { index ->
                val title = "Song ${index.toString().padStart(3, '0')}"
                cache.put(title, "Artist", lyric(title).toString())
            }
            cache.put("Solo 100%_", "Another Artist", lyric("Solo 100%_").put("artist", "Another Artist").toString())
            cache.put("Alert!", "Artist", lyric("Alert!").toString())
            assertEquals(100, cache.page(0).rows.size)
            assertEquals(listOf("Song 101"), cache.page(0, "song 101").rows.map { it.title })
            assertEquals(102, cache.page(0, "song").total)
            assertEquals(listOf("Song 100", "Song 101"), cache.page(100, "song").rows.map { it.title })
            assertEquals(listOf("Solo 100%_"), cache.page(0, "%_").rows.map { it.title })
            assertEquals(listOf("Alert!"), cache.page(0, "!").rows.map { it.title })
            assertEquals(1, cache.page(0, "another artist").total)
            assertEquals(0, cache.page(0, "missing").total)
        }
    }

    @Test
    fun userConfirmedNoLyricsReplacesOnlyItsRecordingAndSurvivesReopen() = withDatabase { db, legacy ->
        var now = 1L
        val markerKey = LyricCacheDatabase(db, legacy) { now }.use { cache ->
            val generation = cache.writeGeneration()
            cache.put("Song", "Artist", lyric("Song").put("durationMs", 180_000L).toString(),
                versioned = true, generation = generation)
            cache.put("Song", "Artist", lyric("Song").put("durationMs", 240_000L).toString(),
                versioned = true, generation = generation)
            val replaced = checkNotNull(cache.findVersion("Song", "Artist", null, 180_000L, "auto")).first
            val marked = cache.markNoLyrics("Song", "Artist", null, 180_000L, replaced)
            assertNull(cache.getByKey(replaced))
            assertEquals(2, cache.page(0).total)
            assertEquals(NoLyricPolicy.USER_SOURCE, cache.page(0).rows.first { it.key == marked.first }.source)
            marked.first
        }
        now += TimeUnit.DAYS.toMillis(365)
        LyricCacheDatabase(db, legacy) { now }.use { cache ->
            assertTrue(NoLyricPolicy.isUserConfirmed(cache.getByKey(markerKey)))
            assertNull(cache.findVersion("Song", "Artist", null, 240_000L, "manual"))
            assertNotNull(cache.findVersion("Song", "Artist", null, 240_000L, "auto"))
            assertTrue(cache.removeByKey(markerKey))
            assertNull(cache.getByKey(markerKey))
        }
    }

    @Test
    fun translationCacheMigratesAndKeepsDeletesAcrossReopen() = withDatabase { db, legacy ->
        assertTrue(legacy.mkdir())
        val oldKey = "a".repeat(64)
        val newKey = "b".repeat(64)
        val translated = "[00:01.000]译文"
        File(legacy, oldKey).writeText(translated)
        val payload = lyric("New Song").put("translationLyric", translated).put("translationLanguageTag", "zh-CN")
        LyricCacheDatabase(db, legacyTranslations = legacy).use { cache ->
            assertEquals(translated, JSONObject(checkNotNull(cache.getByKey(oldKey))).getString("translationLyric"))
            assertNull(cache.page(0).rows.single().translationLanguageTag)
            assertTrue(!File(legacy, oldKey).exists())
            val generation = cache.writeGeneration()
            assertTrue(cache.removeByKey(oldKey, invalidatePendingWrites = true))
            cache.putTranslation(oldKey, JSONObject(payload.toString()), generation)
            assertNull(cache.getByKey(oldKey))
            cache.putTranslation(newKey, payload, cache.writeGeneration())
        }
        LyricCacheDatabase(db, legacyTranslations = legacy).use { cache ->
            assertNull(cache.getByKey(oldKey))
            val row = cache.page(0, "new song").rows.single()
            assertEquals(newKey, row.key)
            assertEquals("zh-CN", row.translationLanguageTag)
            assertEquals(translated, JSONObject(checkNotNull(cache.getByKey(newKey))).getString("translationLyric"))
            val generation = cache.writeGeneration()
            assertEquals(1, cache.clear().songs)
            cache.putTranslation(newKey, payload, generation)
        }
        LyricCacheDatabase(db, legacyTranslations = legacy).use { cache -> assertEquals(0, cache.page(0).total) }
    }

    @Test
    fun translationCacheReusesLegacyRowsWithChangedTimestampsWithoutDuplicatingThem() = withDatabase { db, legacy ->
        val config = AiLyricsConfig.decode(null)
        val original = "[00:01.000]First\n[00:03.000]Second"
        val oldKey = AiLyricsTranslator.legacyCacheKey(config, "zh-CN", AiLyricsTranslator.lines(original))
        val current = AiLyricsTranslator.lines("[00:02.500]First\n[00:05.000]Second")
        val key = AiLyricsTranslator.cacheKey(config, "zh-CN", current)
        LyricCacheDatabase(db, legacyTranslations = legacy).use { cache ->
            val generation = cache.writeGeneration()
            val payload = lyric("Song").put("lyric", original)
                .put("translationLyric", "[00:01.000]译文一\n[00:03.000]译文二")
            cache.putTranslation(oldKey, payload, generation)
            val hit = checkNotNull(CachedAiTranslation.find(cache, key, config, "zh-CN", current, "Song", "Artist"))
            assertEquals("[00:02.500]译文一\n[00:05.000]译文二", hit.text)
            val japaneseKey = AiLyricsTranslator.cacheKey(config, "ja", current)
            assertNull(CachedAiTranslation.find(cache, japaneseKey, config, "ja", current, "Song", "Artist"))
            cache.putTranslation(key, hit.payload, generation, replacingKey = hit.key)
            assertNull(cache.getByKey(oldKey))
            assertEquals(1, cache.page(0).total)
        }
        LyricCacheDatabase(db, legacyTranslations = legacy).use { cache ->
            assertEquals("[00:02.500]译文一\n[00:05.000]译文二",
                CachedAiTranslation.find(cache, key, config, "zh-CN", current, "", "")?.text)
        }
    }

    @Test
    fun remembersAlreadyTranslatedLanguageAcrossReopenWithoutListingAnEmptyTranslation() = withDatabase { db, legacy ->
        val config = AiLyricsConfig.decode(null)
        val lines = AiLyricsTranslator.lines("[00:01]第一行\n[00:03]第二行")
        val key = AiLyricsTranslator.cacheKey(config, "zh-CN", lines)
        LyricCacheDatabase(db, legacyTranslations = legacy).use { cache ->
            cache.putTranslation(key, lyric("Skipped").put(LyricCacheDatabase.ALREADY_TARGET_LANGUAGE, true),
                cache.writeGeneration())
        }
        LyricCacheDatabase(db, legacyTranslations = legacy).use { cache ->
            assertEquals(0, cache.page(0).total)
            assertNull(cache.getByKey(key))
            val hit = checkNotNull(CachedAiTranslation.find(cache, key, config, "zh-CN", lines, "Skipped", "Artist"))
            assertNull(hit.text)
            cache.clear()
            assertNull(CachedAiTranslation.find(cache, key, config, "zh-CN", lines, "Skipped", "Artist"))
        }
    }

    @Test
    fun negativeCacheStopsSuppressingSearchAfterTenMinutes() = withDatabase { db, legacy ->
        var now = 1L
        LyricCacheDatabase(db, legacy) { now }.use { cache ->
            cache.put("Missing", "Artist", """{"noLyric":true}""")
            assertNotNull(cache.get("Missing", "Artist"))
            assertNull(cache.find("Missing", "Artist"))
            assertEquals(0, cache.page(0).total)
            now += TimeUnit.MINUTES.toMillis(10)
            assertNull(cache.get("Missing", "Artist"))
        }
    }

    private fun lyric(title: String, line: String = "original"): JSONObject = JSONObject()
        .put("songName", title).put("artist", "Artist").put("lyric", "[00:01.000]$line")

    private fun withDatabase(test: (File, File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(context.cacheDir.toPath(), "lyric-cache").toFile()
        try {
            test(File(directory, "lyrics.db"), File(directory, "legacy.json"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
