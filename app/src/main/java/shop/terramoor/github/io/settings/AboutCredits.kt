package shop.terramoor.github.io.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.preference.AppInfoPreference
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import shop.terramoor.github.io.R

@Composable
internal fun AboutIdentityCard(version: String) {
    val context = LocalContext.current
    val icon = remember(context) {
        context.packageManager.getApplicationIcon(context.applicationInfo).toBitmap(192, 192).asImageBitmap()
    }
    val colors = COUITheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AppInfoPreference(
                appName = stringResource(R.string.color_lyric_app_name),
                appVersion = stringResource(R.string.app_version, version),
                icon = { Image(icon, contentDescription = null, modifier = Modifier.fillMaxSize()) },
            )
            Text(
                text = stringResource(R.string.about_description),
                color = colors.labelSecondary,
                style = COUITheme.textStyles.bodyM,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
internal fun AboutContributors(openWeb: (String) -> Unit) {
    SettingsPreferenceGroup(stringResource(R.string.about_contributors)) {
        item("Luckyumimi") {
            ContributorRow("Luckyumimi", R.string.about_luckyumimi_role, R.drawable.about_luckyumimi, openWeb)
        }
        item("HungNoPro") {
            ContributorRow("HungNoPro", R.string.about_hungnopro_role, R.drawable.about_hungnopro, openWeb)
        }
        item("oenderg") {
            ContributorRow("oenderg", R.string.about_oenderg_role, R.drawable.about_oenderg, openWeb)
        }
        item("sewolonX") {
            ContributorRow("sewolonX", R.string.about_sewolonx_role, R.drawable.about_sewolonx, openWeb)
        }
    }
}

@Composable
private fun ContributorRow(
    name: String,
    @StringRes role: Int,
    @DrawableRes avatar: Int,
    openWeb: (String) -> Unit,
) {
    ArrowPreference(
        title = name,
        summary = stringResource(role),
        startAction = {
            Image(
                painter = painterResource(avatar),
                contentDescription = null,
                modifier = Modifier.size(40.dp).clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
        },
        onClick = { openWeb("https://github.com/$name") },
    )
}

@Composable
internal fun AboutAcknowledgments(openWeb: (String) -> Unit) {
    SettingsPreferenceGroup(stringResource(R.string.about_acknowledgments)) {
        for ((title, projects) in listOf(
            R.string.about_upstream_projects to upstreamProjects,
            R.string.about_lyric_sources to onlineSources,
            R.string.about_open_source_libraries to openSourceLibraries,
        )) {
            item(title) {
                ExpandablePreferenceRows(title) {
                    for (project in projects) {
                        item(project.name) {
                            ArrowPreference(title = project.name, onClick = { openWeb(project.url) })
                        }
                    }
                }
            }
        }
    }
}

private data class AboutCredit(val name: String, val url: String)

private val upstreamProjects = listOf(
    AboutCredit("COUI for Compose", "https://github.com/suqi8/coui"),
    AboutCredit("ColorOS Live Lyrics Providers", "https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers"),
    AboutCredit("LyricProvider", "https://github.com/tomakino/LyricProvider"),
    AboutCredit("HyperLyrics Enhanced", "https://github.com/juren233/HyperLyrics-Enhanced"),
    AboutCredit("HLE Providers", "https://github.com/juren233/HLE-Providers"),
    AboutCredit("Lyricon", "https://github.com/tomakino/lyricon"),
    AboutCredit("SuperLyric", "https://github.com/HChenX/SuperLyric"),
    AboutCredit("SuperLyricApi", "https://github.com/HChenX/SuperLyricApi"),
    AboutCredit("Apple Music-like Lyrics (AMLL)", "https://github.com/amll-dev/applemusic-like-lyrics"),
)

private val onlineSources = listOf(
    AboutCredit("Apple Music", "https://music.apple.com/"),
    AboutCredit("QQ Music", "https://y.qq.com/"),
    AboutCredit("NetEase Cloud Music", "https://music.163.com/"),
    AboutCredit("Kugou Music", "https://www.kugou.com/"),
    AboutCredit("Better Lyrics", "https://betterlyrics.org/"),
    AboutCredit("Unison", "https://unison.betterlyrics.org/"),
    AboutCredit("Paxsenix", "https://lyrics.paxsenix.org/"),
    AboutCredit("LRCLIB", "https://lrclib.net/"),
    AboutCredit("LyricsPlus", "https://lyricsplus.binimum.org/"),
    AboutCredit("lrc.red", "https://lrc.red/"),
    AboutCredit("Karalyr", "https://www.karalyr.com/"),
    AboutCredit("AMLL TTML DB", "https://github.com/amll-dev/amll-ttml-db"),
    AboutCredit("LunaBeat / TTML Hub", "https://2755337087.github.io/ttml-hub/"),
)

private val openSourceLibraries = listOf(
    AboutCredit("libxposed API", "https://github.com/libxposed/api"),
    AboutCredit("libxposed Service", "https://github.com/libxposed/service"),
    AboutCredit("DexKit", "https://github.com/LuckyPray/DexKit"),
    AboutCredit("KavaRef", "https://github.com/HighCapable/KavaRef"),
    AboutCredit("AndroidX / Jetpack Compose", "https://github.com/androidx/androidx"),
    AboutCredit("kotlinx.serialization", "https://github.com/Kotlin/kotlinx.serialization"),
    AboutCredit("OkHttp", "https://github.com/lysine-dev/okhttp"),
    AboutCredit("Brotli", "https://github.com/google/brotli"),
)
