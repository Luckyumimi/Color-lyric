package shop.terramoor.github.io

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.andrealtb.coloroslyrics.provider.universal.LyricsOperationHistory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.file.Files

@RunWith(AndroidJUnit4::class)
class LyricsOperationHistoryTest {
    @Test fun fallbackAndRetriedTranslationSurviveReopen() {
        val directory = Files.createTempDirectory(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.toPath(), "history")
        val file = directory.resolve("history.db").toFile()
        try {
            val song = JSONObject().put("songName", "Song").put("artist", "Artist").put("lyric", "[00:02]Song")
            LyricsOperationHistory(file).use { history ->
                history.record("fallback", "same-id", "applied", song)
                history.record("translation", "same-id", "failed", song)
            }
            LyricsOperationHistory(file).use { history ->
                assertEquals("applied", history.page("fallback", 0).getJSONObject(0).getString("status"))
                assertEquals("failed", history.page("translation", 0).getJSONObject(0).getString("status"))
                assertEquals("[00:02]Song", history.translation("same-id")?.getString("lyric"))
                history.record("translation", "same-id", "success", song.put("translationLyric", "[00:02]译文"))
                assertFalse(history.record("translation", "same-id", "failed", song, insertOnly = true))
                history.markMigration("existing-cache")
            }
            LyricsOperationHistory(file).use { history ->
                val page = history.page("translation", 0)
                assertEquals(1, page.length())
                assertEquals("success", page.getJSONObject(0).getString("status"))
                assertEquals("[00:02]译文", history.translation("same-id")?.getString("translationLyric"))
                assertNull(history.translation("missing"))
                assertTrue(history.hasMigration("existing-cache"))
            }
        } finally {
            directory.toFile().listFiles()?.forEach(File::delete)
            directory.toFile().delete()
        }
    }
}
