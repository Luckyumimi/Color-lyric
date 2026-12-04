package shop.terramoor.github.io.settings

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.andrealtb.coloroslyrics.provider.universal.api.QQMusicSession
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shop.terramoor.github.io.R

internal object QQMusicWebLogin {
    const val page = "https://y.qq.com/n/ryqq/profile"
    private val origins = listOf("https://u.y.qq.com", "https://y.qq.com")
    private val sessionUrls = listOf("https://u.y.qq.com/cgi-bin/musicu.fcg", page) + origins

    fun session(): QQMusicSession? {
        val cookies = CookieManager.getInstance()
        val headers = sessionUrls.mapNotNull(cookies::getCookie)
        return headers.firstNotNullOfOrNull(QQMusicSession::parse)
            ?: QQMusicSession.parse(headers.asReversed().joinToString("; "))
    }

    fun clear() {
        val cookies = CookieManager.getInstance()
        for (origin in origins) {
            for (name in QQMusicSession.cookieNames) {
                val expired = "$name=; Max-Age=0; Path=/; Secure"
                cookies.setCookie(origin, expired)
                cookies.setCookie(origin, "$expired; Domain=y.qq.com")
                cookies.setCookie(origin, "$expired; Domain=qq.com")
            }
        }
        cookies.flush()
    }
}

class QQMusicLoginActivity : ComponentActivity() {
    private var saving by mutableStateOf(false)
    private var hasSession by mutableStateOf(false)
    private var automaticSaveFailed = false
    private var previouslySaved: QQMusicSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        previouslySaved = QQMusicLoginStore.read(this)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.qq_login_enter_right, R.anim.qq_login_exit_left)
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.qq_login_enter_left, R.anim.qq_login_exit_right)
        setContent {
            COUITheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                    containerColor = COUITheme.colorScheme.backgroundWithCard,
                ) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        BasicComponent(
                            title = stringResource(R.string.qq_music_login),
                            summary = stringResource(R.string.qq_music_login_hint),
                            endActions = {
                                TextButton(text = stringResource(R.string.am_login_close), onClick = { finish() })
                                if (hasSession && !saving) {
                                    TextButton(text = stringResource(R.string.qq_music_login_save), onClick = ::save)
                                }
                            },
                        )
                        AndroidView(
                            factory = { createWebView() },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            onRelease = { view ->
                                view.stopLoading()
                                view.destroy()
                            },
                            onReset = null,
                        )
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    val session = QQMusicWebLogin.session()
                    val old = previouslySaved
                    hasSession = session != null
                    if (session != null && !automaticSaveFailed && (old == null || !session.sameCredentials(old))) {
                        saveSession(session)
                    }
                    delay(750L)
                }
            }
        }
    }

    private fun save() {
        QQMusicWebLogin.session()?.let(::saveSession)
    }

    private fun saveSession(session: QQMusicSession) {
        if (saving || isFinishing) return
        saving = true
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { QQMusicLoginStore.save(applicationContext, session) }
            if (saved) finish() else {
                automaticSaveFailed = true
                saving = false
                Toast.makeText(this@QQMusicLoginActivity, R.string.qq_music_login_save_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !isOfficialUrl(request.url)
        }
        loadUrl(QQMusicWebLogin.page)
    }

    private fun isOfficialUrl(uri: Uri): Boolean {
        val host = uri.host.orEmpty()
        return uri.scheme == "https" && (host == "qq.com" || host.endsWith(".qq.com"))
    }
}
