package io.github.andrealtb.coloroslyrics.provider.universal.cache

import android.content.ContentValues
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.util.AtomicFile
import android.util.Log
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import io.github.andrealtb.coloroslyrics.provider.universal.CachedTrackVersion
import io.github.andrealtb.coloroslyrics.provider.universal.NoLyricPolicy

internal object UniversalLyricCache : LyricCacheDatabase(
    File("/data/system/colorlyric_universal_lyric_cache.db"),
    File("/data/system/colorlyric_universal_lyric_cache.json"),
)

internal object AiLyricCache : LyricCacheDatabase(
    File("/data/system/colorlyric_ai_lyric_cache.db"),
    legacyTranslations = File("/data/system/colorlyric_ai_translation_cache"),
)

internal open class LyricCacheDatabase(
    private val file: File,
    private val legacyFile: File? = null,
    private val legacyTranslations: File? = null,
    private val now: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    data class Cleared(val songs: Int)
    data class Entry(
        val key: String, val title: String, val artist: String, val source: String,
        val translationLanguageTag: String? = null,
    )
    data class Page(val rows: List<Entry>, val total: Int, val totalBytes: Long? = null)

    private var connection: SQLiteDatabase? = null
    private var clearGeneration = 0L

    @Synchronized
    fun markNoLyrics(title: String, artist: String, album: String?, durationMs: Long?, replacedKey: String): Pair<String, String> {
        val payload = JSONObject(NoLyricPolicy.payloadJson(title, artist, NoLyricPolicy.REASON_USER))
            .put("album", album.orEmpty()).put("durationMs", durationMs ?: 0L)
        val values = checkNotNull(values(title, artist, payload, now()))
        val key = "manual|${versionPrefix(title, artist)}${CachedTrackVersion.key(album, durationMs)}"
        values.put("cache_key", key)
        transaction(database()) { db ->
            if (replacedKey.isNotEmpty() && replacedKey != key) db.delete(TABLE, "cache_key = ?", arrayOf(replacedKey))
            db.replaceOrThrow(TABLE, null, values)
        }
        return key to checkNotNull(values.getAsString("payload"))
    }

    @Synchronized
    fun writeGeneration(): Long = clearGeneration

    @Synchronized
    fun get(title: String, artist: String): String? = runCatching {
        read(trackKey(title, artist), positiveOnly = false)
    }.getOrNull()

    @Synchronized
    fun find(title: String, artist: String): Pair<String, String>? {
        val key = trackKey(title, artist)
        return read(key, positiveOnly = true)?.let { key to it }
    }

    @Synchronized
    fun getByKey(key: String): String? = read(key, positiveOnly = true)

    @Synchronized
    fun put(title: String, artist: String, raw: String, versioned: Boolean = false, generation: Long? = null) {
        if (generation != null && generation != clearGeneration) return
        val payload = decode(raw) ?: return
        val timestamp = now()
        val values = values(title, artist, payload, timestamp) ?: return
        if (versioned) {
            val lane = if (generation == null) "manual" else "auto"
            val version = CachedTrackVersion.key(payload.optString("album"), payload.optLong("durationMs"))
            values.put("cache_key", "$lane|${versionPrefix(title, artist)}$version")
        }
        runCatching {
            val database = database()
            if (values.getAsLong("expires_at") == null || read(values.getAsString("cache_key"), true) == null) {
                database.replaceOrThrow(TABLE, null, values)
            }
        }.onFailure { Log.w(TAG, "Couldn't cache lyrics", it) }
    }

    @Synchronized
    fun putTranslation(key: String, payload: JSONObject, generation: Long, replacingKey: String? = null) {
        if (generation != clearGeneration) return
        val values = translationValues(key, payload)
        if (replacingKey == null || replacingKey == key) {
            database().replaceOrThrow(TABLE, null, values)
        } else transaction(database()) { db ->
            db.replaceOrThrow(TABLE, null, values)
            db.delete(TABLE, "cache_key = ?", arrayOf(replacingKey))
        }
    }

    @Synchronized
    fun getTranslationResult(key: String): JSONObject? =
        database().rawQuery("SELECT payload FROM $TABLE WHERE cache_key = ?", arrayOf(key)).use { cursor ->
            if (cursor.moveToFirst()) decode(cursor.getString(0)) else null
        }

    @Synchronized
    fun <T : Any> findLegacyTranslation(title: String, artist: String, decodeMatch: (String, JSONObject) -> T?): T? {
        if (title.isBlank()) return null
        return database().rawQuery(
            "SELECT cache_key, payload FROM $TABLE WHERE artist_key = ? AND title = ? COLLATE NOCASE " +
                "AND expires_at IS NULL ORDER BY saved_at DESC",
            arrayOf(normalize(artist), title),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val key = cursor.getString(0)
                val payload = decode(cursor.getString(1)) ?: continue
                decodeMatch(key, payload)?.let { return@use it }
            }
            null
        }
    }

    private fun translationValues(key: String, payload: JSONObject): ContentValues {
        val title = payload.optString("songName").ifBlank { key.take(12) }
        val artist = payload.optString("artist")
        return checkNotNull(values(title, artist, payload, now(), translation = true)).apply {
            put("cache_key", key)
        }
    }

    @Synchronized
    fun findVersion(
        title: String, artist: String, album: String?, durationMs: Long?, lane: String,
        eligible: (String) -> Boolean = { true },
    ): Pair<String, String>? {
        if (durationMs == null || durationMs <= 0L) return null
        val prefix = "$lane|${versionPrefix(title, artist)}"
        val matches = mutableListOf<Triple<String, String, JSONObject>>()
        database().rawQuery(
            "SELECT cache_key, payload FROM $TABLE WHERE cache_key >= ? AND cache_key < ? AND expires_at IS NULL " +
                "ORDER BY saved_at DESC, cache_key",
            arrayOf(prefix, prefix + '\uffff'),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val raw = cursor.getString(1)
                val payload = decode(raw) ?: continue
                if (CachedTrackVersion.matches(payload, album, durationMs) && eligible(raw)) {
                    matches += Triple(cursor.getString(0), raw, payload)
                }
            }
        }
        val exact = matches.filter { it.third.optLong("durationMs") == durationMs }
        val candidates = exact.ifEmpty { matches }
        // When the player omits album metadata, do not choose between different releases.
        if (candidates.map { it.third.optString("album").trim().lowercase() }.filter { it.isNotEmpty() }.distinct().size > 1) {
            return null
        }
        return candidates.minByOrNull { kotlin.math.abs(it.third.optLong("durationMs") - durationMs) }
            ?.let { it.first to it.second }
    }

    @Synchronized
    fun updateByKey(key: String, raw: String): Boolean {
        if (raw.length > 262_144) return false
        val payload = decode(raw) ?: return false
        val original = getByKey(key)?.let(::JSONObject) ?: return false
        val title = original.optString("songName")
        val artist = original.optString("artist")
        val values = values(title, artist, payload, now()) ?: return false
        if (values.getAsLong("expires_at") != null) return false
        values.remove("cache_key")
        return database().update(TABLE, values, "cache_key = ?", arrayOf(key)) > 0
    }

    @Synchronized
    fun removeByKey(key: String, invalidatePendingWrites: Boolean = false): Boolean {
        val removed = database().delete(TABLE, "cache_key = ?", arrayOf(key)) > 0
        if (removed && invalidatePendingWrites) clearGeneration++
        return removed
    }

    @Synchronized
    fun clear(): Cleared = transaction(database()) { database ->
        val songs = countSongs(database)
        database.delete(TABLE, null, null)
        Cleared(songs)
    }.also { clearGeneration++ }

    fun forEachStoredTranslation(consumer: (JSONObject) -> Unit) {
        check(legacyTranslations != null)
        synchronized(this) { database().rawQuery("SELECT payload FROM $TABLE", null) }.use { cursor ->
            while (cursor.moveToNext()) decode(cursor.getString(0))?.let(consumer)
        }
    }

    @Synchronized
    fun getCacheCount(): Int = runCatching { countSongs(database()) }.getOrDefault(0)

    @Synchronized
    fun page(offset: Int, query: String = ""): Page {
        val database = database()
        val term = query.trim().take(200)
        val needle = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"
        val matching = if (term.isEmpty()) "expires_at IS NULL" else
            "expires_at IS NULL AND (title LIKE ? ESCAPE '!' OR artist LIKE ? ESCAPE '!')"
        val args = if (term.isEmpty()) emptyArray() else arrayOf(needle, needle)
        val rows = mutableListOf<Entry>()
        val translations = legacyTranslations != null
        val metadataColumn = if (translations) "json_extract(payload, '$.translationLanguageTag')" else "payload"
        database.rawQuery(
            "SELECT cache_key, title, artist, source, $metadataColumn FROM $TABLE WHERE $matching " +
                "ORDER BY title COLLATE NOCASE, cache_key LIMIT 100 OFFSET ?",
            args + offset.coerceAtLeast(0).toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val source = if (translations) cursor.getString(3) else runCatching {
                    io.github.andrealtb.coloroslyrics.provider.universal.UniversalLyricPayloadPolicy
                        .sourceWithTiming(JSONObject(cursor.getString(4)))
                }.getOrDefault(cursor.getString(3))
                val language = if (translations) cursor.getString(4) else null
                rows += Entry(cursor.getString(0), cursor.getString(1), cursor.getString(2), source, language)
            }
        }
        if (term.isEmpty() && offset == 0) {
            return database.rawQuery(
                "SELECT COUNT(*), COALESCE(SUM(LENGTH(CAST(payload AS BLOB))), 0) FROM $TABLE WHERE $matching", args,
            ).use { cursor ->
                check(cursor.moveToFirst())
                Page(rows, cursor.getInt(0), cursor.getLong(1))
            }
        }
        val total = DatabaseUtils.longForQuery(database, "SELECT COUNT(*) FROM $TABLE WHERE $matching", args)
        return Page(rows, total.toInt())
    }

    @Synchronized
    fun <T> withArtistPayloads(artist: String, block: (Sequence<String>) -> T): T {
        return database().rawQuery(
            "SELECT payload FROM $TABLE WHERE artist_key = ? AND expires_at IS NULL",
            arrayOf(normalize(artist)),
        ).use { cursor -> block(generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }) }
    }

    @Synchronized
    override fun close() {
        connection?.close()
        connection = null
    }

    private fun read(key: String, positiveOnly: Boolean): String? {
        val eligibility = if (positiveOnly) "expires_at IS NULL" else "(expires_at IS NULL OR expires_at > ?)"
        val args = if (positiveOnly) arrayOf(key) else arrayOf(key, now().toString())
        return database().rawQuery("SELECT payload FROM $TABLE WHERE cache_key = ? AND $eligibility", args)
            .use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }

    private fun countSongs(database: SQLiteDatabase): Int =
        DatabaseUtils.longForQuery(database, "SELECT COUNT(*) FROM $TABLE WHERE expires_at IS NULL", null).toInt()

    private fun database(): SQLiteDatabase {
        connection?.let { return it }
        val database = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            val legacyKeys = legacyTranslations?.list()?.mapNotNull { name ->
                name.removeSuffix(".bak").takeIf { it.matches(TRANSLATION_KEY) }
            }?.distinct().orEmpty()
            if (database.version == 0) transaction(database) {
                if (it.version == 0) {
                    it.execSQL("""
                        CREATE TABLE $TABLE (
                            cache_key TEXT PRIMARY KEY NOT NULL,
                            title TEXT NOT NULL, artist TEXT NOT NULL, artist_key TEXT NOT NULL,
                            source TEXT NOT NULL, payload TEXT NOT NULL,
                            saved_at INTEGER NOT NULL, expires_at INTEGER
                        )
                    """.trimIndent())
                    it.execSQL("CREATE INDEX lyrics_by_title ON $TABLE(title COLLATE NOCASE, cache_key) WHERE expires_at IS NULL")
                    it.execSQL("CREATE INDEX lyrics_by_artist ON $TABLE(artist_key) WHERE expires_at IS NULL")
                    if (legacyFile != null) migrateLegacy(it, legacyFile)
                    if (legacyTranslations != null) {
                        legacyKeys.forEach { key ->
                            val translation = AtomicFile(File(legacyTranslations, key)).readFully().decodeToString()
                            if (translation.isNotBlank()) {
                                val payload = JSONObject().put("translationLyric", translation)
                                it.replaceOrThrow(TABLE, null, translationValues(key, payload))
                            }
                        }
                    }
                    it.version = 1
                }
            }
            check(database.version == 1) { "Unsupported lyric cache schema ${database.version}" }
            if (legacyTranslations != null) {
                legacyKeys.forEach { AtomicFile(File(legacyTranslations, it)).delete() }
            }
            connection = database
            return database
        } catch (error: Exception) {
            database.close()
            throw error
        }
    }

    private fun migrateLegacy(database: SQLiteDatabase, legacyFile: File) {
        val root = try {
            JSONObject(AtomicFile(legacyFile).readFully().toString(Charsets.UTF_8))
        } catch (error: FileNotFoundException) {
            if (legacyFile.exists() || File(legacyFile.path + ".bak").exists()) throw error
            return
        } catch (error: JSONException) {
            Log.w(TAG, "Keeping unreadable legacy lyric cache on disk", error)
            return
        }
        val timestamp = now()
        for (legacyKey in root.keys()) {
            val payload = decode(root.optString(legacyKey)) ?: continue
            val unversioned = legacyKey.replaceFirst(LEGACY_VERSION, "")
            val title = payload.optString("songName").ifBlank { unversioned.substringBefore('|', "") }
            val artist = if (payload.has("artist")) payload.optString("artist") else unversioned.substringAfter('|', "")
            val saved = payload.optLong("colorLyricCachedAt").coerceAtMost(timestamp)
            val values = values(title, artist, payload, saved) ?: continue
            val expires = values.getAsLong("expires_at")
            if (expires != null && (saved <= 0L || expires <= timestamp)) continue
            val key = values.getAsString("cache_key")
            val shouldInsert = database.rawQuery(
                "SELECT saved_at, expires_at FROM $TABLE WHERE cache_key = ?", arrayOf(key),
            ).use { cursor ->
                if (!cursor.moveToFirst()) true else {
                    val existingPositive = cursor.isNull(1)
                    val positive = expires == null
                    when {
                        positive != existingPositive -> positive
                        saved != cursor.getLong(0) -> saved > cursor.getLong(0)
                        else -> legacyKey.startsWith("v9|")
                    }
                }
            }
            if (shouldInsert) database.replaceOrThrow(TABLE, null, values)
        }
    }

    private fun values(
        title: String, artist: String, payload: JSONObject, saved: Long, translation: Boolean = false,
    ): ContentValues? {
        if (title.isBlank()) return null
        val miss = payload.optBoolean("noLyric")
        val lyricFields = if (translation) listOf("translationLyric") else listOf("lyric", "rawLyric", "ttml")
        val alreadyTarget = translation && payload.optBoolean(ALREADY_TARGET_LANGUAGE)
        if (!miss && !alreadyTarget && lyricFields.none { !payload.isNull(it) && payload.optString(it).isNotBlank() }) {
            return null
        }
        if (payload.optString("songName").isBlank()) payload.put("songName", title)
        if (!payload.has("artist")) payload.put("artist", artist)
        payload.put("colorLyricCachedAt", saved)
        return ContentValues().apply {
            put("cache_key", trackKey(title, artist))
            put("title", title)
            put("artist", artist)
            put("artist_key", normalize(artist))
            put("source", payload.optString("source"))
            put("payload", payload.toString())
            put("saved_at", saved)
            when {
                alreadyTarget -> put("expires_at", 0L) // Translation lookup still reads this marker; the song list does not.
                miss && !NoLyricPolicy.isUserConfirmed(payload.toString()) -> put("expires_at", saved + MISS_TTL)
                else -> putNull("expires_at")
            }
        }
    }

    private fun decode(raw: String): JSONObject? = try {
        JSONObject(raw)
    } catch (_: JSONException) {
        null
    }

    private fun <T> transaction(database: SQLiteDatabase, block: (SQLiteDatabase) -> T): T {
        database.beginTransaction()
        try {
            val result = block(database)
            database.setTransactionSuccessful()
            return result
        } finally {
            database.endTransaction()
        }
    }

    private fun trackKey(title: String, artist: String): String {
        val normalized = normalize(title)
        return "${normalized.length}:$normalized${normalize(artist)}"
    }

    private fun normalize(value: String): String = value.trim().lowercase()

    private fun versionPrefix(title: String, artist: String): String = CachedTrackVersion.keyPart(trackKey(title, artist)) + "|"

    companion object {
        const val ALREADY_TARGET_LANGUAGE = "alreadyTargetLanguage"
        private val TRANSLATION_KEY = Regex("[0-9a-f]{64}")
        private const val TABLE = "lyrics"
        private const val TAG = "ColorLyricCache"
        private const val MISS_TTL = 10 * 60_000L
        private val LEGACY_VERSION = Regex("^v\\d+\\|")
    }
}
