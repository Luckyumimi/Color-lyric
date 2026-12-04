package io.github.andrealtb.coloroslyrics.provider.universal.api

import org.json.JSONObject

/** Optional account state. Its string representation never includes credentials. */
internal class QQMusicSession private constructor(
    val cookie: String,
    private val uin: String,
    private val key: String,
) {
    fun sameCredentials(other: QQMusicSession): Boolean = uin == other.uin && key == other.key

    fun applyTo(comm: JSONObject) {
        comm.put("uin", uin)
        comm.put("authst", key)
        comm.put("ct", 19)
        comm.put("cv", 0)
        comm.put("format", "json")
    }

    companion object {
        const val host = "u.y.qq.com"
        val cookieNames = listOf("uin", "qqmusic_uin", "wxuin", "login_type", "qm_keyst", "qqmusic_key", "music_key", "wxskey")
        private val decimalUin = Regex("[oO]?([0-9]+)")
        private val cookieValue = Regex("[!-~]{1,4096}")

        @Volatile var load: () -> QQMusicSession? = { null }

        fun parse(header: String?): QQMusicSession? {
            val cookies = header.orEmpty().split(';').mapNotNull { part ->
                val name = part.substringBefore('=').trim()
                val value = part.substringAfter('=', "").trim()
                if (name in cookieNames && cookieValue.matches(value)) name to value else null
            }.toMap()
            val ids = if (cookies["login_type"] == "2") listOf("wxuin", "uin", "qqmusic_uin")
                else listOf("uin", "qqmusic_uin", "wxuin")
            val uin = ids.firstNotNullOfOrNull { name ->
                val value = cookies[name] ?: return@firstNotNullOfOrNull null
                val normalized = decimalUin.matchEntire(value)?.groupValues?.get(1)?.trimStart('0') ?: value
                normalized.takeUnless { it.isBlank() || it == "0" }
            } ?: return null
            val key = listOf("qm_keyst", "qqmusic_key", "music_key", "wxskey")
                .firstNotNullOfOrNull { cookies[it]?.takeUnless { value -> value == "0" } } ?: return null
            return QQMusicSession(cookies.entries.joinToString("; ") { (name, value) -> "$name=$value" }, uin, key)
        }
    }
}
