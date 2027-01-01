package shop.terramoor.github.io.settings

import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.glowScrollOffsetPx
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import androidx.lifecycle.lifecycleScope
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonColors
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.DividerDefaults
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shop.terramoor.github.io.R
import shop.terramoor.github.io.diagnostics.DiagnosticStore
import shop.terramoor.github.io.settings.TerraMoorApp.Connection

class SettingsActivity : ComponentActivity() {
    private val app get() = application as TerraMoorApp
    private var backupBusy = mutableStateOf(false)
    private var diagnosticsBusy by mutableStateOf(false)
    private var restartBusy by mutableStateOf(false)
    private var updateResult by mutableStateOf<GitHubUpdates.Result>(GitHubUpdates.Result.Idle)
    private val onboarding by lazy { getSharedPreferences("onboarding", MODE_PRIVATE) }
    private var astraFlowInstalled by mutableStateOf<Boolean?>(null)
    private var astraFlowOverrideAccepted by mutableStateOf(false)
    private val appListPermissionSupported by lazy {
        try {
            packageManager.getPermissionInfo(APP_LIST_PERMISSION, 0).protection == PermissionInfo.PROTECTION_DANGEROUS
        } catch (_: PackageManager.NameNotFoundException) {
            Settings.Secure.getInt(contentResolver, "oem_installed_apps_runtime_permission_enable", 0) == 1
        }
    }
    private val requestAppListPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        astraFlowInstalled = isAstraFlowInstalled()
    }
    private var showLegacyProviderNotice by mutableStateOf(false)
    private var translationHelpHidden by mutableStateOf(false)
    private var customFontBusy by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        astraFlowOverrideAccepted = onboarding.getBoolean(ASTRAFLOW_OVERRIDE_ACCEPTED, false)
        translationHelpHidden = onboarding.getBoolean(CapsuleBackup.TRANSLATION_HELP_HIDDEN, false)
        enableEdgeToEdge()
        val version = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
        val firstInstall = version.firstInstallTime == version.lastUpdateTime
        val recordedMajor = onboarding.getInt(LAST_STARTED_MAJOR_VERSION, 0)
        val currentMajor = version.versionName.orEmpty().substringBefore('.').toIntOrNull() ?: 0
        showLegacyProviderNotice = currentMajor >= 2 && needsLegacyProviderNotice(recordedMajor, firstInstall)
        if (!showLegacyProviderNotice && currentMajor > 0 && currentMajor != recordedMajor) {
            onboarding.edit().putInt(LAST_STARTED_MAJOR_VERSION, currentMajor).apply()
        }
        setContent {
            val themeController = remember { ThemeController(ColorSchemeMode.System) }
            val colorOs15 = ColorOsCompat.isColorOs15
            val astraFlowBlocked = astraFlowInstalled == true && !astraFlowOverrideAccepted
            val state by app.state.collectAsState()
            val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
                if (uri != null) exportSettings(uri)
            }
            val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) importSettings(uri)
            }
            val exportDiagnostics = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
                if (uri != null) saveDiagnostics(uri)
            }
            val customFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) importCustomFont(uri)
            }
            COUITheme(controller = themeController) {
                SettingsPage(
                    state = state,
                    app = app,
                    version = version.versionName.orEmpty(),
                    installedSinceBoot = version.lastUpdateTime >
                        System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime(),
                    firstInstall = firstInstall,
                    showLegacyProviderNotice = showLegacyProviderNotice,
                    compatibilityBlocked = colorOs15 || astraFlowBlocked,
                    acknowledgeLegacyProviderNotice = {
                        onboarding.edit().putInt(LAST_STARTED_MAJOR_VERSION, currentMajor).apply()
                        showLegacyProviderNotice = false
                    },
                    hookEvidenceSince = maxOf(version.lastUpdateTime,
                        System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime()),
                    translationHelpHidden = translationHelpHidden,
                    onHideTranslationHelp = { saveTranslationHelpHidden(true) },
                    customFontBusy = customFontBusy,
                    onChooseCustomFont = {
                        try {
                            customFont.launch(arrayOf("*/*"))
                        } catch (_: ActivityNotFoundException) {
                            notify(R.string.custom_lyric_font_failed)
                        }
                    },
                    onClearCustomFont = ::clearCustomFont,
                    restartBusy = restartBusy,
                    onRestartSystemUi = ::restartSystemUi,
                    openWeb = ::openWeb,
                    updateResult = updateResult,
                    checkForUpdates = { checkForUpdates(version) },
                    openReleases = { openWeb(GitHubUpdates.RELEASES_URL) },
                    copySupportGroup = ::copySupportGroup,
                    onTroubleshoot = ::troubleshoot,
                    canExportDiagnostics = !diagnosticsBusy,
                    onExportDiagnostics = { exportDiagnostics.launch(DiagnosticReport.fileName()) },
                    canUseBackup = state.connection == Connection.READY && !backupBusy.value,
                    onExport = { export.launch("TerraMoor-settings.json") },
                    onImport = { import.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                )
                if (colorOs15) {
                    UnsupportedSettingsDialog(R.string.cos15_unsupported_title, R.string.cos15_unsupported_summary)
                } else if (astraFlowBlocked) {
                    UnsupportedSettingsDialog(
                        R.string.astraflow_unsupported_title,
                        R.string.astraflow_unsupported_summary,
                        onLongPressAcknowledge = {
                            onboarding.edit().putBoolean(ASTRAFLOW_OVERRIDE_ACCEPTED, true).apply()
                            astraFlowOverrideAccepted = true
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!ColorOsCompat.isColorOs15) {
            if (appListPermissionSupported && !onboarding.getBoolean(APP_LIST_PERMISSION_CHECKED, false)) {
                onboarding.edit().putBoolean(APP_LIST_PERMISSION_CHECKED, true).apply()
                if (canReadAppList()) {
                    astraFlowInstalled = isAstraFlowInstalled()
                } else {
                    requestAppListPermission.launch(APP_LIST_PERMISSION)
                }
            } else {
                astraFlowInstalled = isAstraFlowInstalled()
            }
        }
        if (app.state.value.connection != Connection.CHECKING) app.refresh()
    }

    private fun saveTranslationHelpHidden(hidden: Boolean) {
        onboarding.edit().putBoolean(CapsuleBackup.TRANSLATION_HELP_HIDDEN, hidden).apply()
        translationHelpHidden = hidden
    }

    private fun canReadAppList(): Boolean =
        !appListPermissionSupported || checkSelfPermission(APP_LIST_PERMISSION) == PackageManager.PERMISSION_GRANTED

    private fun isAstraFlowInstalled(): Boolean? {
        if (!canReadAppList()) return null
        return try {
            packageManager.getPackageInfo(ASTRAFLOW_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: SecurityException) {
            null
        }
    }

    private fun troubleshoot() {
        val installed = isAstraFlowInstalled()
        astraFlowInstalled = installed
        when (installed) {
            true -> notify(R.string.troubleshoot_astraflow_installed)
            false -> notify(R.string.troubleshoot_no_issue)
            null -> notify(R.string.troubleshoot_app_list_unavailable)
        }
    }

    private fun importCustomFont(uri: Uri) {
        if (customFontBusy || app.state.value.connection != Connection.READY) return
        customFontBusy = true
        lifecycleScope.launch {
            try {
                val id = withContext(Dispatchers.IO) { CustomLyricFontStore.import(app, uri) }
                withContext(NonCancellable) {
                    val previous = app.state.value.settings.customLyricFontId
                    if (app.selectCustomFont(id)) {
                        withContext(Dispatchers.IO) { CustomLyricFontStore.delete(app, previous) }
                        notify(R.string.custom_lyric_font_imported)
                    } else {
                        withContext(Dispatchers.IO) { CustomLyricFontStore.delete(app, id) }
                        notify(R.string.custom_lyric_font_failed)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                app.diagnostics.failure("Import custom lyric font", error)
                notify(R.string.custom_lyric_font_failed)
            } finally {
                customFontBusy = false
            }
        }
    }

    private fun clearCustomFont() {
        if (customFontBusy || app.state.value.connection != Connection.READY) return
        customFontBusy = true
        lifecycleScope.launch {
            try {
                withContext(NonCancellable) {
                    val previous = app.state.value.settings.customLyricFontId
                    if (app.clearCustomFont()) {
                        withContext(Dispatchers.IO) { CustomLyricFontStore.delete(app, previous) }
                    } else notify(R.string.custom_lyric_font_failed)
                }
            } finally {
                customFontBusy = false
            }
        }
    }

    private fun checkForUpdates(version: PackageInfo) {
        if (updateResult == GitHubUpdates.Result.Checking) return
        updateResult = GitHubUpdates.Result.Checking
        lifecycleScope.launch {
            updateResult = GitHubUpdates.check(version.longVersionCode, version.versionName.orEmpty())
        }
    }

    private fun copySupportGroup() {
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(getString(R.string.support_group), SUPPORT_GROUP))
    }

    private fun openWeb(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            notify(R.string.open_link_failed)
        }
    }

    private fun saveDiagnostics(uri: Uri) {
        if (diagnosticsBusy) return
        diagnosticsBusy = true
        val service = app.diagnosticService()
        lifecycleScope.launch {
            try {
                val currentSettings = app.snapshotForBackup()
                val state = app.state.value
                val snapshot = state.copy(settings = currentSettings ?: state.settings)
                val ui = DiagnosticReport.SettingsUi(
                    app.restartReminder.visible.value, translationHelpHidden,
                )
                withContext(Dispatchers.IO) {
                    val report = DiagnosticReport.collect(app, snapshot, emptyMap(), service, ui)
                    checkNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use {
                        it.write(report)
                    }
                }
                notify(R.string.diagnostics_export_ok)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                app.diagnostics.failure("Export diagnostic report", error)
                notify(R.string.diagnostics_export_failed)
            } finally {
                diagnosticsBusy = false
            }
        }
    }

    private fun exportSettings(uri: Uri) {
        if (app.state.value.connection != Connection.READY) {
            notify(R.string.backup_unavailable)
            return
        }
        transferBackup(R.string.backup_export_ok) {
            val settings = checkNotNull(app.snapshotForBackup())
            val hidden = translationHelpHidden
            withContext(Dispatchers.IO) {
                checkNotNull(contentResolver.openOutputStream(uri, "wt")).use {
                    it.write(CapsuleBackup.encode(settings, hidden).toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    private fun importSettings(uri: Uri) {
        transferBackup(R.string.backup_import_ok) {
            val decoded = withContext(Dispatchers.IO) {
                checkNotNull(contentResolver.openInputStream(uri)).use(CapsuleBackup::decodeSnapshot)
            }
            check(app.restore(decoded.settings))
            decoded.translationHelpHidden?.let(::saveTranslationHelpHidden)
        }
    }

    private fun transferBackup(@StringRes success: Int, transfer: suspend () -> Unit) {
        if (backupBusy.value) return
        backupBusy.value = true
        lifecycleScope.launch {
            try {
                transfer()
                notify(success)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notify(R.string.backup_failed)
            } finally {
                backupBusy.value = false
            }
        }
    }

    private fun restartSystemUi() {
        if (restartBusy) return
        restartBusy = true
        lifecycleScope.launch {
            try {
                app.diagnostics.note("SystemUI restart requested")
                val appliedRevision = app.revisionBeforeRestart()
                val result = SystemUiRestart.request()
                app.diagnostics.note("SystemUI restart result: $result")
                if (result == SystemUiRestart.Result.RESTARTED) app.restartReminder.systemUiRestarted(appliedRevision)
                notify(when (result) {
                    SystemUiRestart.Result.RESTARTED -> R.string.restart_system_ui_completed
                    SystemUiRestart.Result.ROOT_REQUIRED -> R.string.restart_system_ui_root_required
                    SystemUiRestart.Result.FAILED -> R.string.restart_system_ui_failed
                })
            } finally {
                restartBusy = false
            }
        }
    }

    private fun notify(@StringRes message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

}

private const val LAST_STARTED_MAJOR_VERSION = "last_started_major_version"
private const val APP_LIST_PERMISSION_CHECKED = "app_list_permission_checked"
private const val ASTRAFLOW_OVERRIDE_ACCEPTED = "astraflow_override_accepted"
private const val APP_LIST_PERMISSION = "com.android.permission.GET_INSTALLED_APPS"
private const val SUPPORT_GROUP = "1102727864"
private const val TELEGRAM_CHANNEL = "ColorLyricChannel"
private const val ASTRAFLOW_PACKAGE = "com.astraflow.tool"

@Composable
private fun SettingsPage(
    state: TerraMoorApp.State,
    app: TerraMoorApp,
    version: String,
    installedSinceBoot: Boolean,
    firstInstall: Boolean,
    showLegacyProviderNotice: Boolean,
    compatibilityBlocked: Boolean,
    acknowledgeLegacyProviderNotice: () -> Unit,
    hookEvidenceSince: Long,
    translationHelpHidden: Boolean,
    onHideTranslationHelp: () -> Unit,
    customFontBusy: Boolean,
    onChooseCustomFont: () -> Unit,
    onClearCustomFont: () -> Unit,
    openWeb: (String) -> Unit,
    updateResult: GitHubUpdates.Result,
    checkForUpdates: () -> Unit,
    openReleases: () -> Unit,
    copySupportGroup: () -> Unit,
    onTroubleshoot: () -> Unit,
    canUseBackup: Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit,
    canExportDiagnostics: Boolean,
    onExportDiagnostics: () -> Unit,
    restartBusy: Boolean,
    onRestartSystemUi: () -> Unit,
) {
    val tabs = SettingsTab.entries
    val pager = rememberPagerState { tabs.size }
    val scope = rememberCoroutineScope()
    val pageState = rememberSaveableStateHolder()
    val tuningPageState = rememberSaveableStateHolder()
    val aboutPageState = rememberSaveableStateHolder()
    val currentTab = tabs.getOrElse(pager.currentPage) { SettingsTab.HOME }
    val restartReminderVisible by app.restartReminder.visible.collectAsState()
    var showRestartConfirmation by remember { mutableStateOf(false) }
    var lyricStack by rememberSaveable { mutableStateOf(listOf(LyricsSection.HOME.name)) }
    var tuningSection by rememberSaveable { mutableStateOf(TuningSection.HOME) }
    var showAllContributors by rememberSaveable { mutableStateOf(false) }
    val inAboutDetail = currentTab == SettingsTab.ABOUT && showAllContributors
    val inTuningDetail = currentTab == SettingsTab.TUNING && tuningSection != TuningSection.HOME
    val lyricSection = LyricsSection.entries.firstOrNull { it.name == lyricStack.lastOrNull() }
        ?: if (lyricStack.lastOrNull() == "PROCESSING") LyricsSection.AI_TRANSLATION else LyricsSection.HOME
    val inLyricsDetail = currentTab == SettingsTab.SETTINGS && lyricSection != LyricsSection.HOME
    val inCache = inLyricsDetail && lyricSection.isCacheList
    var cacheSearching by rememberSaveable { mutableStateOf(false) }
    var cacheQuery by rememberSaveable { mutableStateOf("") }
    val cacheSearchState = rememberTopAppBarSearchState(active = cacheSearching)
    fun closeCacheSearch() {
        cacheSearching = false
        cacheQuery = ""
    }
    var clearLyricCachePrompt by rememberSaveable { mutableStateOf(false) }
    var simulateColorOs16 by rememberSaveable { mutableStateOf(false) }
    val colorOs16Gesture = remember(currentTab) { ColorOs16DebugGesture() }
    val context = LocalContext.current
    fun openLyricSection(section: LyricsSection) {
        if (section == lyricSection) return
        val existing = lyricStack.indexOfLast { it == section.name }
        lyricStack = if (existing >= 0) lyricStack.take(existing + 1) else lyricStack + section.name
    }
    fun closeLyricSection() {
        if (lyricStack.size > 1) lyricStack = lyricStack.dropLast(1)
    }
    val restartDialog: @Composable () -> Unit = { if (showRestartConfirmation) {
        val dismiss = { showRestartConfirmation = false }
        SettingsDialog(
            onDismissRequest = dismiss,
            title = stringResource(R.string.restart_system_ui),
            message = stringResource(R.string.restart_system_ui_confirmation),
            dismissAction = DialogButtonBarAction(stringResource(android.R.string.cancel), onClick = dismiss),
            confirmAction = DialogButtonBarAction(
                text = stringResource(R.string.restart_system_ui_confirm),
                enabled = !restartBusy,
                onClick = {
                    dismiss()
                    onRestartSystemUi()
                },
            ),
        )
    } }
    fun selectTab(tab: SettingsTab): Boolean {
        scope.launch { pager.animateScrollToPage(tab.ordinal) }
        return true
    }
    BackHandler(currentTab != SettingsTab.HOME) {
        if (inCache && cacheSearching) closeCacheSearch()
        else if (inTuningDetail) tuningSection = tuningSection.parent()
        else if (inLyricsDetail) closeLyricSection()
        else if (inAboutDetail) showAllContributors = false
        else selectTab(SettingsTab.HOME)
    }
    val colors = COUITheme.colorScheme
    val background = colors.backgroundWithCard
    val recording = rememberPageBackdrop()
    val materialBackdrop = rememberMaterialBackdropProvider(recording)
    val barBehaviors = tabs.map { tab ->
        androidx.compose.runtime.key(tab) { COUIScrollBehavior() }
    }
    val lyricsBehaviors = LyricsSection.entries.map { section ->
        androidx.compose.runtime.key(section) { COUIScrollBehavior() }
    }
    val tuningBehaviors = TuningSection.entries.map { section ->
        androidx.compose.runtime.key(section) { COUIScrollBehavior() }
    }
    val contributorsBehavior = COUIScrollBehavior()
    // Each animated page owns its bar and content insets for the entire transition.
    val routeFrame: @Composable (SettingsTab, LyricsSection?, TuningSection?, Boolean, @Composable () -> Unit) -> Unit = {
        tab, section, tuning, allContributors, content ->
        val inLyricsDetail = section != null && section != LyricsSection.HOME
        val inCache = section?.isCacheList == true
        val barBehavior = when {
            allContributors -> contributorsBehavior
            tuning != null -> tuningBehaviors[tuning.ordinal]
            section != null -> lyricsBehaviors[section.ordinal]
            else -> barBehaviors[tab.ordinal]
        }
        val barTitle = if (allContributors) R.string.about_all_contributors else {
            section?.titleRes ?: tuning?.titleRes
                ?: if (tab == SettingsTab.HOME) R.string.color_lyric_app_name else tab.title
        }
        val inTuningDetail = tuning != null && tuning != TuningSection.HOME
        val pageBackdrop = rememberPageBackdrop()
        val pageMaterial = rememberMaterialBackdropProvider(pageBackdrop)
        val pagePopup = rememberPopupMaterialBlur(pageBackdrop)
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = background,
            topBar = {
                CompositionLocalProvider(LocalMaterialBackdrop provides pageMaterial) {
                    TopAppBar(
                        title = stringResource(barTitle),
                        navigationIcon = {
                            if (inLyricsDetail || inTuningDetail || allContributors) LyricsBackButton {
                                when {
                                    allContributors -> showAllContributors = false
                                    tuning != null -> tuningSection = tuning.parent()
                                    inCache && cacheSearching -> closeCacheSearch()
                                    else -> closeLyricSection()
                                }
                            }
                        },
                        searchState = cacheSearchState.takeIf { inCache },
                        bottomContent = {
                            if (inCache) TopAppBarSearchBar(
                                query = cacheQuery,
                                onQueryChange = { cacheQuery = it.take(200) },
                                expanded = cacheSearching,
                                onExpandedChange = { if (it) cacheSearching = true else closeCacheSearch() },
                                cancelText = stringResource(android.R.string.cancel),
                                label = stringResource(R.string.lyrics_cache_search),
                            )
                        },
                        actions = {
                            if (inCache) {
                                val snapshot by BuiltinLyricsEvents.snapshot.collectAsState()
                                val page by BuiltinLyricsEvents.cachePage.collectAsState()
                                val count = snapshot.fields["cachedSongs"]?.toIntOrNull()
                                    ?: page.takeIf { it.query.isEmpty() }?.total ?: 0
                                Button(
                                    onClick = { clearLyricCachePrompt = true }, enabled = count > 0,
                                    pressScaleEnabled = true, minWidth = 0.dp,
                                    minHeight = ButtonDefaults.MinHeight,
                                    colors = ButtonDefaults.buttonColors(contentColor = COUITheme.colorScheme.error),
                                ) {
                                    Text(stringResource(R.string.lyrics_hub_clear_cache), style = COUITheme.textStyles.buttonL)
                                }
                            } else if (!inLyricsDetail && !allContributors) {
                                RestartSystemUiButton(enabled = !restartBusy) { showRestartConfirmation = true }
                            }
                        },
                        scrollBehavior = barBehavior,
                        color = if (pageBackdrop == null) background else Color.Transparent,
                        glow = pageBackdrop?.let { backdrop ->
                            {
                                TopAppBarGlow(
                                    backdrop = backdrop,
                                    scrollOffsetPx = barBehavior.glowScrollOffsetPx(),
                                    isDark = colors.isDark,
                                    baseColor = background,
                                    enabled = true,
                                )
                            }
                        },
                    )
                }
            },
        ) { padding ->
            val topClearance = remember(padding) {
                object : PaddingValues by PaddingValues(0.dp) {
                    override fun calculateTopPadding() = padding.calculateTopPadding()
                }
            }
            CompositionLocalProvider(
                LocalSettingsTopClearance provides topClearance,
                LocalPageBackdrop provides pageBackdrop,
                LocalMaterialBackdrop provides null,
                LocalPopupMaterialBlur provides pagePopup,
            ) {
                Box(
                    Modifier.fillMaxSize().consumeWindowInsets(padding)
                        .nestedScroll(barBehavior.nestedScrollConnection)
                        .then(if (pageBackdrop == null) Modifier else Modifier.layerBackdrop(pageBackdrop)),
                ) { content() }
            }
        }
    }
    Box(Modifier.fillMaxSize().background(background)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = background,
            bottomBar = {
                CompositionLocalProvider(LocalMaterialBackdrop provides materialBackdrop) {
                    FloatingTabBar(currentTab, ::selectTab)
                }
            },
        ) { padding ->
            val bottomClearance = padding.calculateBottomPadding()
            CompositionLocalProvider(LocalPageBackdrop provides recording) {
                Box(Modifier.fillMaxSize().then(if (recording != null) Modifier.layerBackdrop(recording) else Modifier)) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize().consumeWindowInsets(PaddingValues(bottom = bottomClearance)),
                        beyondViewportPageCount = 1,
                        userScrollEnabled = !inLyricsDetail && !inTuningDetail && !inAboutDetail,
                        key = { tabs[it].name },
                    ) { page ->
                        val tab = tabs[page]
                        pageState.SaveableStateProvider(tab.name) {
                            when (tab) {
                                SettingsTab.HOME -> routeFrame(tab, null, null, false) { HomePage(
                                    Modifier.fillMaxSize(), bottomClearance, state, app,
                                    installedSinceBoot, firstInstall, restartReminderVisible,
                                    hookEvidenceSince, currentTab == tab,
                                    updateResult, checkForUpdates, openReleases,
                                    simulateColorOs16,
                                ) }
                                SettingsTab.TUNING -> AnimatedContent(
                                    targetState = tuningSection,
                                    modifier = Modifier.fillMaxSize().clipToBounds(),
                                    transitionSpec = {
                                        val direction = if (targetState.depth > initialState.depth) 1 else -1
                                        (slideInHorizontally(tween(280)) { direction * it } togetherWith
                                            slideOutHorizontally(tween(280)) { -direction * it }).using(null)
                                    },
                                    label = "tuningSectionNavigation",
                                ) { section ->
                                    tuningPageState.SaveableStateProvider(section.name) {
                                        routeFrame(tab, null, section, false) {
                                            val modifier = Modifier.fillMaxSize()
                                            val pageVisible = currentTab == tab && tuningSection == section
                                            when (section) {
                                                TuningSection.HOME -> TuningOverviewPage(
                                                    modifier, bottomClearance, state, app, pageVisible,
                                                    onOpenSection = { tuningSection = it },
                                                )
                                                TuningSection.HDR -> HdrSettingsPage(modifier, bottomClearance, state, app)
                                                else -> TuningCategoryPage(
                                                    modifier, bottomClearance, state, app, pageVisible,
                                                    translationHelpHidden, onHideTranslationHelp, customFontBusy,
                                                    onChooseCustomFont, onClearCustomFont, section,
                                                    onOpenHdr = { tuningSection = TuningSection.HDR },
                                                )
                                            }
                                        }
                                    }
                                }
                                SettingsTab.SETTINGS -> BuiltinLyricsPage(
                                    Modifier.fillMaxSize(), bottomClearance, state, app, currentTab == tab, lyricSection, lyricStack.size, ::openLyricSection,
                                    ::closeLyricSection, clearLyricCachePrompt, { clearLyricCachePrompt = false },
                                    cacheQuery.takeIf { cacheSearching }.orEmpty(), cacheSearchState,
                                    pageFrame = { section, content -> routeFrame(tab, section, null, false, content) },
                                )
                                SettingsTab.ABOUT -> AnimatedContent(
                                    targetState = showAllContributors,
                                    modifier = Modifier.fillMaxSize().clipToBounds(),
                                    transitionSpec = {
                                        val direction = if (targetState) 1 else -1
                                        (slideInHorizontally(tween(280)) { direction * it } togetherWith
                                            slideOutHorizontally(tween(280)) { -direction * it }).using(null)
                                    },
                                    label = "aboutNavigation",
                                ) { allContributors ->
                                    aboutPageState.SaveableStateProvider(allContributors) {
                                        routeFrame(tab, null, null, allContributors) {
                                            if (allContributors) {
                                                AllContributorsPage(Modifier.fillMaxSize(), bottomClearance, openWeb)
                                            } else {
                                                AboutPage(
                                                    Modifier.fillMaxSize(), bottomClearance, version, canUseBackup,
                                                    onExport, onImport, openWeb, {
                                                        copySupportGroup()
                                                        if (colorOs16Gesture.tap(android.os.SystemClock.elapsedRealtime())) {
                                                            simulateColorOs16 = !simulateColorOs16
                                                            Toast.makeText(context, if (simulateColorOs16) R.string.cos16_debug_enabled
                                                                else R.string.cos16_debug_disabled, Toast.LENGTH_SHORT).show()
                                                        }
                                                    },
                                                    canExportDiagnostics, onExportDiagnostics, updateResult,
                                                    checkForUpdates, openReleases,
                                                    onTroubleshoot = onTroubleshoot,
                                                    openAllContributors = { showAllContributors = true },
                                                    advancedSettings = state.settings.advancedSettings,
                                                    canChangeAdvancedSettings = state.connection == Connection.READY,
                                                    onAdvancedSettingsChange = { app.set(CapsuleSettings.ADVANCED_SETTINGS, it) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!compatibilityBlocked) {
                    if (showLegacyProviderNotice) LegacyProviderUpgradeDialog(acknowledgeLegacyProviderNotice)
                    else restartDialog()
                }
            }
        }
    }
}

@Composable
internal fun installedColor() = COUITheme.colorScheme.green

@Composable
internal fun unavailableColor() = COUITheme.colorScheme.error

@Composable
internal fun statusLabelColor(tint: Color): Color = lerp(tint, COUITheme.colorScheme.labelPrimary, 0.38f)

@Composable
private fun HomePage(
    modifier: Modifier,
    bottomClearance: Dp,
    state: TerraMoorApp.State,
    app: TerraMoorApp,
    installedSinceBoot: Boolean,
    firstInstall: Boolean,
    settingsRestartPending: Boolean,
    hookEvidenceSince: Long,
    active: Boolean,
    updateResult: GitHubUpdates.Result,
    checkForUpdates: () -> Unit,
    openReleases: () -> Unit,
    simulateColorOs16: Boolean,
) {
    val (title, hint) = when (state.connection) {
        Connection.CHECKING -> R.string.status_checking to null
        Connection.DISCONNECTED -> R.string.status_disconnected to R.string.status_disconnected_hint
        Connection.NO_SCOPE -> R.string.status_no_scope to R.string.status_no_scope_hint
        Connection.READY -> R.string.status_ready to null
        Connection.FAILED -> R.string.status_failed to R.string.status_failed_hint
    }
    SettingsList(modifier, bottomClearance) {
        val rebootSummary = when {
            installedSinceBoot && !firstInstall -> R.string.home_reboot_after_update
            installedSinceBoot || state.connection == Connection.NO_SCOPE || state.connection == Connection.DISCONNECTED ->
                R.string.home_reboot_after_enable
            else -> null
        }
        if (rebootSummary != null || settingsRestartPending) {
            SettingsGroup(stringResource(R.string.home_action_needed)) {
                if (rebootSummary != null) {
                    BasicComponent(title = stringResource(R.string.home_reboot_title), summary = stringResource(rebootSummary))
                } else {
                    BasicComponent(title = stringResource(R.string.restart_system_ui),
                        summary = stringResource(R.string.home_restart_after_settings))
                }
            }
        }
        SettingsPreferenceGroup(stringResource(R.string.update_title)) {
            item {
                UpdatePreference(updateResult, checkForUpdates, openReleases)
            }
        }
        SettingsPreferenceGroup(stringResource(R.string.section_connection)) {
            item {
                BasicComponent(
                    title = stringResource(title),
                    summary = hint?.let { stringResource(it) },
                    endActions = if (state.connection != Connection.CHECKING) {
                        {
                            val ready = state.connection == Connection.READY
                            Icon(painterResource(if (ready) R.drawable.ic_status_check else R.drawable.ic_status_cross),
                                contentDescription = null, tint = if (ready) installedColor() else unavailableColor())
                        }
                    } else null,
                )
            }
            if (state.connection == Connection.READY) {
                item {
                    SystemUiHookPreference(hookEvidenceSince, active)
                }
            }
        }
        SettingsPreferenceGroup(stringResource(R.string.section_capsule)) {
            item {
                TactileSwitchPreference(
                    checked = state.settings.enabled,
                    onCheckedChange = { app.set(CapsuleSettings.ENABLED, it) },
                    title = stringResource(R.string.enable_lyrics),
                    enabled = state.connection == Connection.READY,
                )
            }
        }
        if (ColorOsCompat.isColorOs16 || simulateColorOs16) {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val ready = state.connection == Connection.READY
            SettingsPreferenceGroup(stringResource(R.string.section_cos16_compat)) {
                item {
                    BasicComponent(
                        title = stringResource(R.string.cos16_live_alerts_collapse_title),
                        summary = stringResource(R.string.cos16_live_alerts_collapse_summary),
                        enabled = ColorOsCompat.isColorOs16,
                        onClick = {
                            scope.launch {
                                if (!ColorOsCompat.openLiveAlertsSettings(context)) {
                                    Toast.makeText(context, R.string.cos16_open_live_alerts_fallback, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    )
                }
                item {
                    TactileSwitchPreference(
                        checked = state.settings.cos16AodLyrics,
                        onCheckedChange = { app.set(CapsuleSettings.COS16_AOD_LYRICS, it) },
                        title = stringResource(R.string.cos16_aod_lyrics_title),
                        summary = stringResource(R.string.cos16_aod_lyrics_summary),
                        enabled = ready && state.settings.enabled,
                    )
                }
                item {
                    TactileSwitchPreference(
                        checked = state.settings.cos16AodUnlockWhitelist,
                        onCheckedChange = { app.set(CapsuleSettings.COS16_AOD_UNLOCK_WHITELIST, it) },
                        title = stringResource(R.string.cos16_aod_whitelist_title),
                        summary = stringResource(R.string.cos16_aod_whitelist_summary),
                        enabled = ready && state.settings.enabled && state.settings.cos16AodLyrics,
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemUiHookPreference(evidenceSince: Long, active: Boolean) {
    val context = LocalContext.current.applicationContext
    val stage by produceState<DiagnosticStore.HookStage?>(null, context, evidenceSince, active) {
        if (!active) return@produceState
        DiagnosticStore.hookStatusRevision.collect {
            value = withContext(Dispatchers.IO) {
                runCatching { DiagnosticStore.snapshot(context) }.getOrDefault(emptyList())
                    .asReversed().firstNotNullOfOrNull { line ->
                        val status = DiagnosticStore.hookStage(line) ?: return@firstNotNullOfOrNull null
                        val time = runCatching { java.time.Instant.parse(line.substringBefore(' ')).toEpochMilli() }.getOrNull()
                        status.takeIf { time != null && time >= evidenceSince }
                    }
            }
        }
    }
    val summary = when (stage) {
        DiagnosticStore.HookStage.INSTALLED -> R.string.home_hook_installed
        DiagnosticStore.HookStage.FAILED -> R.string.home_hook_failed
        else -> R.string.home_hook_unconfirmed
    }
    BasicComponent(title = stringResource(R.string.home_hook_title), summary = stringResource(summary),
        endActions = when (stage) {
            DiagnosticStore.HookStage.INSTALLED -> ({ Icon(painterResource(R.drawable.ic_status_check), null, tint = installedColor()) })
            DiagnosticStore.HookStage.FAILED -> ({ Icon(painterResource(R.drawable.ic_status_cross), null, tint = unavailableColor()) })
            else -> null
        })
}

@Composable
private fun AboutPage(
    modifier: Modifier,
    bottomClearance: Dp,
    version: String,
    canUseBackup: Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit,
    openWeb: (String) -> Unit,
    copySupportGroup: () -> Unit,
    canExportDiagnostics: Boolean,
    onExportDiagnostics: () -> Unit,
    updateResult: GitHubUpdates.Result,
    checkForUpdates: () -> Unit,
    openReleases: () -> Unit,
    onTroubleshoot: () -> Unit,
    openAllContributors: () -> Unit,
    advancedSettings: Boolean,
    canChangeAdvancedSettings: Boolean,
    onAdvancedSettingsChange: (Boolean) -> Unit,
) {
    SettingsList(modifier, bottomClearance) {
        AboutIdentityCard(version)
        SettingsPreferenceGroup(null) {
            item { UpdatePreference(updateResult, checkForUpdates, openReleases) }
        }
        SettingsPreferenceGroup(stringResource(R.string.section_app_info)) {
            item { AppLanguagePreference() }
            item {
                ArrowPreference(title = stringResource(R.string.open_repository), onClick = {
                    openWeb(GitHubUpdates.REPOSITORY_URL)
                })
            }
            item {
                ArrowPreference(title = stringResource(R.string.about_project_license), summary = "Apache License 2.0",
                    onClick = { openWeb("${GitHubUpdates.REPOSITORY_URL}/blob/main/LICENSE") })
            }
        }
        AboutContributors(openWeb, openAllContributors)
        SettingsPreferenceGroup(stringResource(R.string.section_support)) {
            item {
                SupportGroupPreference(copySupportGroup)
            }
            item {
                ArrowPreference(
                    title = stringResource(R.string.support_telegram_channel),
                    summary = "@$TELEGRAM_CHANNEL",
                    startAction = { SupportChannelIcon(R.drawable.ic_support_telegram) },
                    onClick = { openWeb("https://t.me/$TELEGRAM_CHANNEL") },
                )
            }
            item {
                BasicComponent(title = stringResource(R.string.troubleshoot), onClick = onTroubleshoot)
            }
            item {
                BasicComponent(
                    title = stringResource(R.string.diagnostics_export),
                    summary = stringResource(R.string.diagnostics_export_hint),
                    enabled = canExportDiagnostics,
                    onClick = onExportDiagnostics,
                )
            }
        }
        SettingsPreferenceGroup(stringResource(R.string.section_backup)) {
            item {
                BasicComponent(
                    title = stringResource(R.string.backup_export),
                    summary = stringResource(R.string.backup_export_hint),
                    enabled = canUseBackup,
                    onClick = onExport,
                )
            }
            item {
                BasicComponent(
                    title = stringResource(R.string.backup_import),
                    summary = stringResource(R.string.backup_import_hint),
                    enabled = canUseBackup,
                    onClick = onImport,
                )
            }
        }
        AboutAcknowledgments(openWeb)
        SettingsPreferenceGroup(null) {
            item(R.string.about_advanced_settings) {
                TactileSwitchPreference(
                    title = stringResource(R.string.about_advanced_settings),
                    checked = advancedSettings,
                    enabled = canChangeAdvancedSettings,
                    onCheckedChange = onAdvancedSettingsChange,
                )
            }
        }
    }
}

@Composable
private fun LyricsBackButton(onBack: () -> Unit) {
    val haptic = rememberCouiHaptic()
    IconButton(
        onClick = { haptic(CouiHapticEffect.Strength); onBack() },
    ) {
        Icon(
            imageVector = COUIIcons.Back,
            contentDescription = stringResource(R.string.lyrics_hub_back),
            tint = COUITheme.colorScheme.labelPrimary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun UpdatePreference(result: GitHubUpdates.Result, onCheck: () -> Unit, onOpenReleases: () -> Unit) {
    val checking = result == GitHubUpdates.Result.Checking
    val hasNewVersion = result is GitHubUpdates.Result.Latest && result.comparison == GitHubUpdates.Comparison.NEWER
    val summary = when (result) {
        GitHubUpdates.Result.Idle -> null
        GitHubUpdates.Result.Checking -> stringResource(R.string.update_checking)
        GitHubUpdates.Result.NoRelease -> stringResource(R.string.update_no_release)
        GitHubUpdates.Result.Failed -> stringResource(R.string.update_check_failed)
        is GitHubUpdates.Result.Latest -> {
            val message = when (result.comparison) {
                GitHubUpdates.Comparison.NEWER -> R.string.update_available
                GitHubUpdates.Comparison.UP_TO_DATE -> R.string.update_up_to_date
                GitHubUpdates.Comparison.UNKNOWN -> R.string.update_latest_tag
            }
            stringResource(message, result.tag)
        }
    }
    BasicComponent(
        title = stringResource(R.string.update_title),
        summary = summary,
        endActions = {
            AboutActionButton(stringResource(R.string.check_updates), onCheck, enabled = !checking)
        },
    )
    if (hasNewVersion) {
        HorizontalDivider(Modifier.padding(horizontal = DividerDefaults.CardInset))
        BasicComponent(title = stringResource(R.string.update_view_release),
            summary = stringResource(R.string.home_reboot_after_update), onClick = onOpenReleases)
    }
}

@Composable
private fun SupportGroupPreference(onCopy: () -> Unit) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    BasicComponent(
        title = stringResource(R.string.support_group),
        summary = SUPPORT_GROUP,
        startAction = { SupportChannelIcon(R.drawable.ic_support_qq) },
        endActions = {
            CopySupportGroupButton(copied) {
                onCopy()
                copied = true
            }
        },
    )
}

@Composable
private fun SupportChannelIcon(@DrawableRes icon: Int) {
    Icon(
        painter = painterResource(icon),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        tint = if (COUITheme.colorScheme.isDark) Color.White else Color.Black,
    )
}

@Composable
private fun CopySupportGroupButton(copied: Boolean, onClick: () -> Unit) {
    val normalColors = ButtonDefaults.textButtonColors()
    val success = installedColor()
    val background by animateColorAsState(
        targetValue = if (copied) lerp(normalColors.color, success, 0.16f) else normalColors.color,
        animationSpec = tween(220),
        label = "Copy button background",
    )
    val copyLabel = stringResource(R.string.copy_support_group)
    val copiedLabel = stringResource(R.string.support_group_copied)
    Button(
        onClick = onClick,
        minWidth = ButtonDefaults.MinWidthSmall,
        minHeight = ButtonDefaults.MinHeightSmall,
        cornerRadius = ButtonDefaults.CornerRadiusSmall,
        insideMargin = ButtonDefaults.InsideMarginSmall,
        colors = ButtonColors(background, normalColors.disabledColor, normalColors.textColor, normalColors.disabledTextColor),
    ) {
        AnimatedContent(
            targetState = copied,
            modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(if (copied) copiedLabel else copyLabel) },
            contentAlignment = Alignment.Center,
            transitionSpec = {
                (fadeIn(tween(140, delayMillis = 60)) togetherWith fadeOut(tween(90)))
                    .using(SizeTransform { _, _ -> tween(220) })
            },
            label = "Copy button label and size",
        ) { isCopied ->
            Text(
                text = if (isCopied) copiedLabel else copyLabel,
                color = if (isCopied) success else normalColors.textColor,
                style = ButtonDefaults.textStyleSmall(),
            )
        }
    }
}

@Composable
private fun AboutActionButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(
        text = label,
        onClick = onClick,
        enabled = enabled,
        minWidth = ButtonDefaults.MinWidthSmall,
        minHeight = ButtonDefaults.MinHeightSmall,
        cornerRadius = ButtonDefaults.CornerRadiusSmall,
        insideMargin = ButtonDefaults.InsideMarginSmall,
        textStyle = ButtonDefaults.textStyleSmall(),
    )
}

@Composable
private fun RestartSystemUiButton(enabled: Boolean, onClick: () -> Unit) {
    val colors = COUITheme.colorScheme
    val haptic = rememberCouiHaptic()
    IconButton(
        onClick = {
            haptic(CouiHapticEffect.Strength)
            onClick()
        },
        enabled = enabled,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_restart_rounded),
            contentDescription = stringResource(R.string.restart_system_ui),
            tint = if (enabled) colors.labelPrimary else colors.disabledNeutral,
            modifier = Modifier.size(22.dp),
        )
    }
}

internal val LocalSettingsTopClearance = androidx.compose.runtime.staticCompositionLocalOf { PaddingValues(0.dp) }

@Composable
internal fun SettingsList(
    modifier: Modifier,
    bottomClearance: Dp,
    horizontalPadding: Dp = 16.dp,
    topPadding: Dp = 12.dp,
    content: @Composable () -> Unit,
) {
    Column(
        modifier.scrollEndHaptic().overScrollVertical().verticalScroll(rememberScrollState())
            .padding(LocalSettingsTopClearance.current)
            .padding(start = horizontalPadding, end = horizontalPadding, top = topPadding, bottom = 12.dp + bottomClearance),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) { content() }
}

@Composable
internal fun SettingsPreferenceGroup(title: String?, content: PreferenceRowsScope.() -> Unit) {
    Column {
        if (title != null) PreferenceCategory(title = title)
        Card(modifier = Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
            PreferenceRows(content)
        }
    }
}

@Composable
internal fun SettingsGroup(title: String?, notice: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingSummary(title)
                if (notice != null) Text(notice, color = unavailableColor(), style = COUITheme.textStyles.bodyM)
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            insideMargin = PaddingValues(0.dp),
            colors = CardDefaults.defaultColors(color = COUITheme.colorScheme.cardBackground),
        ) { content() }
    }
}

@Composable
internal fun SettingSummary(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = COUITheme.colorScheme.labelSecondaryVariant, style = COUITheme.textStyles.bodyM)
}
