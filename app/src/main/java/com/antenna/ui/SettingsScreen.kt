package com.antenna.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.core.net.toUri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.antenna.data.Backup
import com.antenna.data.Prefs
import com.antenna.sponsorblock.SponsorCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val QUALITIES = listOf(360, 480, 720, 1080, 1440, 2160)
private val METERED_QUALITIES = listOf(360, 480, 720, 1080, Prefs.SAME_AS_WIFI)

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }
    var categories by remember { mutableStateOf(prefs.skipCategories) }
    var maxHeight by remember { mutableIntStateOf(prefs.maxHeight) }
    var maxHeightMetered by remember { mutableIntStateOf(prefs.maxHeightMetered) }
    var hideWatched by remember { mutableStateOf(prefs.hideWatched) }
    var reportSkips by remember { mutableStateOf(prefs.reportSkips) }

    // Backing up to a file, and restoring from one: Android's file picker says where.
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var backingUp by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    /** A backup read and checked, while it's asked whether to restore it. */
    var restoring by remember { mutableStateOf<Backup.Contents?>(null) }
    val backUpTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Backup.MIME)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backingUp = true
        scope.launchToEnd {
            val done = runCatching {
                withContext(Dispatchers.IO) {
                    val backup = Backup.make(context) // before the file's opened, which empties it
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(backup) }
                        ?: throw IOException("the file couldn't be opened")
                }
            }
            backingUp = false
            GlassToast.show(done.fold(onSuccess = { "Backed up" }, onFailure = { "Couldn't back up: ${it.message}" }))
        }
    }
    val restoreFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        reading = true
        scope.launch {
            val read = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { Backup.read(it) }
                        ?: throw IOException("the file couldn't be opened")
                }
            }
            reading = false
            ensureActive() // you left Settings meanwhile: that's not the backup's fault
            read.onSuccess { restoring = it }.onFailure { GlassToast.show(it.message ?: "Couldn't read the backup") }
        }
    }
    restoring?.let { backup ->
        FrostedDialog(
            onDismissRequest = { restoring = null },
            title = { Text("Restore this backup?") },
            text = {
                Text(
                    "${backup.made()}: ${backup.summary()}. It takes the place of everything on this phone: your " +
                        "subscriptions, watch history and analytics, Watch later, For you and settings. Antenna " +
                        "starts again with it.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    restoring = null
                    scope.launchToEnd {
                        val staged = runCatching { withContext(Dispatchers.IO) { Backup.stage(context, backup) } }
                        staged.onSuccess { activity?.let(::restart) }
                            .onFailure { GlassToast.show("Couldn't restore: ${it.message}") }
                    }
                }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { restoring = null }) { Text("Cancel") }
            },
        )
    }

    GlassScaffold(
        fields = Fields.ForYou,
        topBar = { backdrop, covered ->
            GlassTopBar(
                backdrop,
                covered,
                start = {
                    GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = onBack)
                    Text("Settings", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 12.dp))
                },
            )
        },
        // room for the mini player while a video plays
        bottomBar = { MiniPlayerSlot(Modifier.navigationBarsPadding()) },
    ) {
        val list = rememberLazyListState()
        CoversTopBar(list)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = barsPadding()) {
            item { Header("SponsorBlock: auto-skip") }
            items(SponsorCategory.entries) { cat ->
                val on = cat.key in categories
                SettingRow(cat.label, onClick = {
                    categories = if (on) categories - cat.key else categories + cat.key
                    prefs.skipCategories = categories
                }) {
                    Switch(checked = on, onCheckedChange = null)
                }
            }

            item {
                SettingRow(
                    "Count my skips on SponsorBlock",
                    detail = "Adds to the segment's public view count. The report names the " +
                        "segment, so SponsorBlock learns which video you watched.",
                    onClick = {
                        reportSkips = !reportSkips
                        prefs.reportSkips = reportSkips
                    },
                ) {
                    Switch(checked = reportSkips, onCheckedChange = null)
                }
            }

            item { Header("Subscriptions") }
            item {
                SettingRow("Hide watched videos", onClick = {
                    hideWatched = !hideWatched
                    prefs.hideWatched = hideWatched
                }) {
                    Switch(checked = hideWatched, onCheckedChange = null)
                }
            }

            item { Header("Max video quality") }
            items(QUALITIES) { q ->
                SettingRow("${q}p", onClick = {
                    maxHeight = q
                    prefs.maxHeight = q
                }) {
                    RadioButton(selected = maxHeight == q, onClick = null)
                }
            }

            item { Header("Max video quality on mobile data") }
            item {
                Text(
                    "Also on other metered networks, like a phone's hotspot. Video is nearly all the data " +
                        "the app uses: 480p is several times less than 1080p.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            items(METERED_QUALITIES) { q ->
                SettingRow(if (q == Prefs.SAME_AS_WIFI) "Same as on Wi-Fi" else "${q}p", onClick = {
                    maxHeightMetered = q
                    prefs.maxHeightMetered = q
                }) {
                    RadioButton(selected = maxHeightMetered == q, onClick = null)
                }
            }

            item { Header("Backup") }
            item {
                SettingRow(
                    "Back up to a file",
                    detail = "Your subscriptions, watch history and analytics, Watch later, For you and settings, in one file.",
                    onClick = { if (!backingUp) backUpTo.launch(Backup.fileName()) },
                ) {
                    if (backingUp) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                }
            }
            item {
                SettingRow(
                    "Restore from a file",
                    detail = "Replaces what's on this phone with a backup's.",
                    // Some file managers don't say a ZIP is one.
                    onClick = { if (!reading) restoreFrom.launch(arrayOf(Backup.MIME, "application/octet-stream")) },
                ) {
                    if (reading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                }
            }

            item { Header("About") }
            item { InfoRow("Version", remember(context) { appVersion(context) }) }
            item { InfoRow("Source code", "github.com/amreshh/antenna", onClick = { openLink(context, REPO) }) }
            item { InfoRow("Releases", "The latest version, and what changed", onClick = { openLink(context, "$REPO/releases") }) }
            item { InfoRow("License", "GNU GPL 3.0 or later", onClick = { openLink(context, "$REPO/blob/main/LICENSE") }) }
            item {
                Text(
                    "Videos come from YouTube through NewPipeExtractor, and play straight from their stream " +
                        "URLs, so YouTube's ads are never loaded. Sponsor segments are crowdsourced by " +
                        "sponsor.ajay.app (CC BY-NC-SA 4.0). Your history, subscriptions and stats stay on " +
                        "this device. Not affiliated with YouTube or Google.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

private const val REPO = "https://github.com/amreshh/antenna"

/** "Made on Dec 16, 2026", or with the version that made it when it doesn't say when. */
private fun Backup.Contents.made(): String =
    if (createdAt > 0) {
        "Made on " + DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()))
    } else {
        "Made by Antenna $version"
    }

/** "58 subscriptions, 412 watched videos and 12 in Watch later". */
private fun Backup.Contents.summary(): String =
    "${formatCount(subscriptions.toLong(), "subscription")}, ${formatCount(watched.toLong(), "watched video")} " +
        "and $watchLater in Watch later"

/**
 * Runs [block] to its end, also when you leave the screen meanwhile. Cancelled halfway, a backup
 * put aside to restore would stay there, said to have failed, and take the place of everything
 * whenever the app next started. All of [block] is kept from being cancelled, not only its slow
 * part: that would still be taken for failed as it came back to a screen that's gone.
 */
internal fun CoroutineScope.launchToEnd(block: suspend () -> Unit): Job =
    launch(start = CoroutineStart.UNDISPATCHED) { withContext(NonCancellable) { block() } }

/**
 * Starts the app again in a new process, which restores the backup put aside (App, at its
 * start) before anything reads what it replaces.
 */
private fun restart(activity: Activity) {
    val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName) ?: return
    activity.startActivity(Intent.makeRestartActivityTask(launch.component))
    Runtime.getRuntime().exit(0)
}

/** "0.4.2 (4002)", with " · debug build" for one that isn't a release. */
private fun appVersion(context: Context): String {
    val info = runCatching { context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0)) }
        .getOrNull() ?: return "Unknown"
    val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    return "${info.versionName} (${info.longVersionCode})" + if (debug) " · debug build" else ""
}

/** Opens [url] in the browser. */
private fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (_: ActivityNotFoundException) {
        GlassToast.show("No app can open this link")
    }
}

/** A line of information: what it is, and its value under it; with [onClick], a link. */
@Composable
private fun InfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(label)
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Header(text: String) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
)

@Composable
private fun SettingRow(
    label: String,
    onClick: () -> Unit,
    detail: String? = null,
    trailing: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing()
    }
}
