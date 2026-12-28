package com.winlator.cmod.youri

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import com.winlator.cmod.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.os.Looper
import android.os.Handler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.winlator.cmod.MainActivity
import com.winlator.cmod.OnboardingActivity
import com.winlator.cmod.ui.theme.WinZTheme
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import java.io.File
import kotlin.concurrent.thread

private enum class State { Pending, Working, Done, Failed }

private class Item(val key: String, val title: String, val about: String, val repo: String, val asset: String, val required: Boolean) {
    var installed by mutableStateOf<String?>(null)
    var state by mutableStateOf(State.Pending)
    /** All releases, for the component manager; null until loaded. */
    var releases by mutableStateOf<List<Array<String>>?>(null)
    var loadError by mutableStateOf<String?>(null)
    var loading = false
}

/**
 * The downloads and their progress. They belong to the process, not to the screen: turning the phone or
 * closing the screen must neither lose sight of a running unpack nor allow a second one over the same files.
 */
private object Installs {
    val items = listOf(
        Item("winedroid", "Winedroid runtime", "Runs Windows programs", "youri-winedroid", "winedroid-${YouriInstaller.abi()}.tar.xz", true),
        Item("fex", "FEX", "x86 translation", "youri-FEX", "fex-arm64.tar.xz", false),
        Item("dxvk", "DXVK", "Direct3D 9 to 11 on Vulkan", "youri-dxvk", "dxvk-android.tar.xz", false),
        Item("vkd3d", "VKD3D-Proton", "Direct3D 12 on Vulkan", "youri-dxvk", "vkd3d-android.tar.xz", false),
        Item("zink", "Zink", "OpenGL on Vulkan", "youri-zink", "zink-android-arm64.zip", false),
        Item("drivers", "GPU driver", "Vulkan driver for your device", "youri-drivers", "manifest.json", false),
        Item("wrapper", "Vulkan wrapper", "Downloads separately from the GPU driver", "youri-wrapper", "youri-wrapper.zip", false),
        Item("wrapper-gamenative", "GameNative wrapper", "Optional, choose it per game or container", "youri-wrapper", "youri-wrapper-gamenative.zip", false),
    ).filter { it.key != "fex" && it.key != "zink" || YouriInstaller.arm64() }

    var working by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var progress by mutableStateOf(-1f)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** Counts the runs that ended well. */
    var finished by mutableStateOf(0)
        private set

    private val main = Handler(Looper.getMainLooper())

    private fun tagOf(files: File, i: Item): String? =
        if (i.key == "drivers") YouriInstaller.driversInstalled(files)?.lines()?.firstOrNull()
        else YouriInstaller.installedTag(files, i.key)

    fun refresh(files: File) = thread {
        items.forEach { i ->
            i.installed = tagOf(files, i)
            if (i.installed != null && !working) i.state = State.Done
        }
    }

    /** Called on the main thread. The list is kept for the life of the process: GitHub limits how often it is asked. */
    fun load(i: Item) {
        if (i.key == "drivers" || i.releases != null || i.loading) return
        i.loading = true
        i.loadError = null
        thread {
            val result = runCatching { YouriInstaller.releases(i.repo, i.asset) }
            main.post {
                i.loading = false
                result.onSuccess { i.releases = it }.onFailure { i.loadError = "Could not load the releases: ${it.message ?: it.javaClass.simpleName}" }
            }
        }
    }

    /** The release marked Recommended: the newest one that is not a pre-release, if there is one. */
    fun newest(list: List<Array<String>>) = list.firstOrNull { it[5].isEmpty() } ?: list.firstOrNull()

    /** The version being installed right now. */
    var workingVersion by mutableStateOf<String?>(null)
        private set

    /** Called on the main thread. A run already going makes this do nothing. */
    fun start(files: File, list: List<Item>, manager: Boolean, release: Array<String>? = null) {
        if (working) return
        workingVersion = release?.let { YouriInstaller.versionOf(list.first().repo, it) }
        working = true; error = null; status = "Preparing"; progress = -1f
        list.forEach { it.state = State.Pending }
        YouriInstaller.progress = YouriInstaller.Progress { mb, total ->
            main.post { progress = if (total > 0) mb.toFloat() / total else -1f; status = "Downloading $mb of $total MB" }
        }
        YouriInstaller.unpack = YouriInstaller.Unpack { p, _ ->
            main.post { progress = p / 100f; status = "Unpacking $p%" }
        }
        thread {
            var failure: String? = null
            try {
                for (i in list) {
                    main.post { i.state = State.Working; status = "Preparing"; progress = -1f }
                    try {
                        when (i.key) {
                            "winedroid" -> release?.let { YouriInstaller.installWinedroid(files, it) } ?: YouriInstaller.installWinedroid(files)
                            "fex" -> release?.let { YouriInstaller.installFex(files, it) } ?: YouriInstaller.installFex(files)
                            "dxvk" -> release?.let { YouriInstaller.installDxvk(files, it) } ?: YouriInstaller.installDxvk(files)
                            "vkd3d" -> release?.let { YouriInstaller.installVkd3d(files, it) } ?: YouriInstaller.installVkd3d(files)
                            "zink" -> release?.let { YouriInstaller.installZink(files, it) } ?: YouriInstaller.installZink(files)
                            "drivers" -> YouriInstaller.installDrivers(files)
                            "wrapper" -> release?.let { YouriInstaller.installWrapper(files, it) } ?: YouriInstaller.installWrapper(files)
                            "wrapper-gamenative" -> release?.let { YouriInstaller.installGameNativeWrapper(files, it) } ?: YouriInstaller.installGameNativeWrapper(files)
                        }
                        val tag = tagOf(files, i)
                        main.post { i.installed = tag; i.state = State.Done }
                    } catch (e: Exception) {
                        main.post { i.state = State.Failed }
                        if ((i.key != "drivers" && !i.key.startsWith("wrapper")) || manager) throw e
                    }
                }
            } catch (e: Throwable) {
                failure = "Failed: ${e.message ?: e.javaClass.simpleName}"
            }
            main.post {
                working = false
                error = failure
                if (failure == null) finished++
            }
        }
    }
}

/** First-run setup (welcome, then install everything) and the component manager (extra component_manager). */
@OptIn(ExperimentalMaterial3Api::class)
class YouriSetupActivity : ComponentActivity() {
    private var manager = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager = intent.getBooleanExtra(OnboardingActivity.EXTRA_COMPONENT_MANAGER, false)
        Installs.refresh(filesDir)
        val welcomeSeen = !manager && YouriInstaller.installed(filesDir) && !Installs.working
        val finishedBefore = Installs.finished
        setContent {
            WinZTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var welcome by rememberSaveable { mutableStateOf(!manager && !welcomeSeen && !Installs.working) }
                    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = 920.dp).fillMaxSize()) {
                            if (welcome) Welcome { welcome = false; installAll() }
                            else if (manager) Manager()
                            else Components()
                        }
                    }
                    LaunchedEffect(Installs.working) {
                        if (Installs.working) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    LaunchedEffect(Installs.finished) {
                        if (!manager && Installs.finished > finishedBefore) enter()
                    }
                }
            }
        }
        if (welcomeSeen) enter()
    }

    @Composable
    private fun Welcome(start: () -> Unit) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.youri_hello), contentDescription = null, modifier = Modifier.size(112.dp))
            Spacer(Modifier.height(12.dp))
            Text("Youri Hub", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Windows games on your phone", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            Text("We will download what the app needs. This happens once and needs a network connection.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            Button(onClick = start, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Get started") }
        }
    }

    /** The component manager: the components on the left, every release of the chosen one on the right. */
    @Composable
    private fun Manager() {
        var selected by rememberSaveable { mutableStateOf("winedroid") }
        val item = Installs.items.firstOrNull { it.key == selected } ?: Installs.items.first()
        LaunchedEffect(item.key) { Installs.load(item) }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Components", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Image(painterResource(R.drawable.youri_calm), contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { finish() }, shape = RoundedCornerShape(14.dp)) { Text("Close") }
            }
            Installs.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            BoxWithConstraints(Modifier.weight(1f)) {
                // a phone held upright: tabs on top and the whole width for the list
                if (maxWidth < 600.dp) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ScrollableTabRow(selectedTabIndex = Installs.items.indexOf(item), edgePadding = 0.dp,
                        containerColor = MaterialTheme.colorScheme.background) {
                        Installs.items.forEach { Tab(selected = it.key == item.key, onClick = { selected = it.key }, text = { Text(it.title) }) }
                    }
                    Releases(item, Modifier.weight(1f).fillMaxWidth())
                } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyColumn(Modifier.width(210.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(Installs.items) { SideTab(it, it.key == item.key) { selected = it.key } }
                    }
                    Releases(item, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }

    @Composable
    private fun SideTab(item: Item, selected: Boolean, choose: () -> Unit) {
        OutlinedCard(onClick = choose, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(if (Installs.working && item.state == State.Working) "Working" else if (item.installed == null) "Not installed" else "Installed",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    /** One card holding every version, a line each. */
    @Composable
    private fun Releases(item: Item, modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (item.key == "dxvk") Text("The version chosen here is used when a container's DXVK version is \"latest\".",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (item.key == "vkd3d") Text("Used by containers whose DXVK version is \"latest\".",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val list = item.releases
            OutlinedCard(Modifier.fillMaxWidth().weight(1f, fill = false), shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                when {
                    // the driver is chosen for this GPU from the manifest: there is one build to offer
                    item.key == "drivers" -> Release(item, item.installed ?: "nightly", "Matched to your GPU", recommended = true,
                        installed = item.installed != null, again = true) { Installs.start(filesDir, listOf(item), manager) }
                    list == null -> Column(Modifier.padding(16.dp)) {
                        val failed = item.loadError
                        if (failed == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else {
                            Text(failed, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { Installs.load(item) }, shape = RoundedCornerShape(14.dp)) { Text("Retry") }
                        }
                    }
                    list.isEmpty() -> Text("No releases yet", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
                    else -> {
                        val newest = Installs.newest(list)
                        LazyColumn {
                            items(list) { rel ->
                                val version = YouriInstaller.versionOf(item.repo, rel)
                                if (rel !== list.first()) HorizontalDivider(Modifier.padding(horizontal = 14.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant)
                                Release(item, version, "${rel[4]}  ·  ${(rel[2].toLongOrNull() ?: 0L) / (1024 * 1024)} MB",
                                    recommended = rel === newest, installed = item.installed == version, again = false) {
                                    Installs.start(filesDir, listOf(item), manager, rel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Release(item: Item, version: String, details: String, recommended: Boolean, installed: Boolean, again: Boolean, install: () -> Unit) {
        val active = Installs.working && item.state == State.Working && (again || Installs.workingVersion == version)
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(version, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (recommended) Text("Recommended", style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(10.dp))
                // one width for every button, so the lines stay even
                FilledTonalButton(enabled = !Installs.working && (again || !installed), shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.width(112.dp), contentPadding = PaddingValues(horizontal = 8.dp), onClick = install) {
                    Text(if (active) "Working" else if (!installed) "Install" else if (again) "Reinstall" else "Installed", maxLines = 1)
                }
            }
            if (active) Progress()
        }
    }

    @Composable
    private fun Progress() {
        Spacer(Modifier.height(8.dp))
        val p = Installs.progress
        if (p in 0f..1f) LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Text(Installs.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    /** First-run setup: the newest of everything, with its progress. */
    @Composable
    private fun Components() {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.youri_loading), contentDescription = null, modifier = Modifier.size(56.dp))
                Spacer(Modifier.width(12.dp))
                Text("Setting things up", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (Installs.error != null) Button(enabled = !Installs.working, onClick = { installAll() }, shape = RoundedCornerShape(14.dp)) { Text("Retry") }
            }
            Installs.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            // one column upright, two when the screen is wide
            LazyVerticalGrid(GridCells.Adaptive(330.dp), Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                gridItems(Installs.items) { Card(it) }
            }
        }
    }

    @Composable
    private fun Card(it: Item) {
        val active = Installs.working && it.state == State.Working
        OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (it.state) {
                        State.Done -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                        State.Failed -> Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                        State.Working -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                        else -> Icon(Icons.Outlined.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(it.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(it.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (active) Progress()
            }
        }
    }

    private fun installAll() =
        Installs.start(filesDir, Installs.items.filter { it.required || it.installed == null }, manager)

    private fun enter() {
        PreferenceManager.getDefaultSharedPreferences(this).edit()
            .putBoolean(OnboardingActivity.PREF_ONBOARDING_COMPLETE, true).apply()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
