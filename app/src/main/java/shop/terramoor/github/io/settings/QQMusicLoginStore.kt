package shop.terramoor.github.io.settings

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import io.github.andrealtb.coloroslyrics.provider.universal.api.QQMusicSession

internal object QQMusicLoginStore {
    private const val file = "qq_music_login"
    private const val cookieKey = "session"
    private const val revisionKey = "revision"
    const val readMethod = "readSession"
    const val authoritySuffix = ".QQMusicSession"

    private fun prefs(context: Context) = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    fun read(context: Context) = QQMusicSession.parse(prefs(context).getString(cookieKey, null))
    fun revision(context: Context) = prefs(context).getLong(revisionKey, 0L)

    @Synchronized
    fun save(context: Context, session: QQMusicSession?): Boolean = prefs(context).let { preferences ->
        preferences.edit().putString(cookieKey, session?.cookie)
            .putLong(revisionKey, preferences.getLong(revisionKey, 0L) + 1L).commit()
    }

    fun readForSystem(context: Context, modulePackage: String): QQMusicSession? = runCatching {
        val uri = Uri.Builder().scheme("content").authority(modulePackage + authoritySuffix).build()
        QQMusicSession.parse(context.contentResolver.call(uri, readMethod, null, null)?.getString(cookieKey))
    }.getOrNull()

    fun sessionBundle(context: Context) = Bundle().apply {
        putString(cookieKey, read(context)?.cookie)
    }
}

/** Only system_server may retrieve the QQ session for automatic lyrics. */
class QQMusicSessionProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.SYSTEM_UID) throw SecurityException("System caller required")
        if (method != QQMusicLoginStore.readMethod) return null
        return QQMusicLoginStore.sessionBundle(requireNotNull(context))
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
