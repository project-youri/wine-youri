package com.winlator.cmod.youri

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
import androidx.compose.foundation.lazy.grid.items
import java.io.File
import kotlin.concurrent.thread

private enum class State { Pending, Working, Done, Failed }

private class Item(val key: String, val title: String, val about: String, val repo: String, val asset: String, val required: Boolean) {
    var latest by mutableStateOf<String?>(null)
    var installed by mutableStateOf<String?>(null)
    var state by mutableStateOf(State.Pending)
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
        Item("zink", "Zink", "OpenGL on Vulkan", "youri-zink", "zink-android-arm64.zip", false),
        Item("drivers", "GPU driver", "Vulkan driver for your device", "youri-drivers", "manifest.json", false),
        Item("wrapper", "Vulkan wrapper", "Downloads separately from the GPU driver", "youri-wrapper", "youri-wrapper.zip", false),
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
            i.latest = if (i.key == "drivers") "nightly" else YouriInstaller.latestVersion(i.repo, i.asset)
        }
    }

    /** Called on the main thread. A run already going makes this do nothing. */
    fun start(files: File, list: List<Item>, manager: Boolean) {
        if (working) return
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
                            "winedroid" -> YouriInstaller.installWinedroid(files)
                            "fex" -> YouriInstaller.installFex(files)
                            "dxvk" -> YouriInstaller.installDxvk(files)
                            "zink" -> YouriInstaller.installZink(files)
                            "drivers" -> YouriInstaller.installDrivers(files)
                            "wrapper" -> YouriInstaller.installWrapper(files)
                        }
                        val tag = tagOf(files, i)
                        main.post { i.installed = tag; i.state = State.Done }
                    } catch (e: Exception) {
                        main.post { i.state = State.Failed }
                        if ((i.key != "drivers" && i.key != "wrapper") || manager) throw e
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
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Tono-Youri", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Windows games on your phone", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            Text("We will download what the app needs. This happens once and needs a network connection.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            Button(onClick = start, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("Get started") }
        }
    }

    @Composable
    private fun Components() {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (manager) "Components" else "Setting things up", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (manager) OutlinedButton(onClick = { finish() }, shape = RoundedCornerShape(14.dp)) { Text("Close") }
                else if (Installs.error != null) Button(enabled = !Installs.working, onClick = { installAll() }, shape = RoundedCornerShape(14.dp)) { Text("Retry") }
            }
            Installs.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            // one column upright, two when the screen is wide
            LazyVerticalGrid(GridCells.Adaptive(330.dp), Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(Installs.items) { Card(it) }
            }
        }
    }

    @Composable
    private fun Card(it: Item) {
        val active = Installs.working && it.state == State.Working
        val updatable = it.installed != null && it.key != "drivers" && it.latest != null && it.installed != it.latest
        OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!manager) {
                        when (it.state) {
                            State.Done -> Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                            State.Failed -> Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                            State.Working -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                            else -> Icon(Icons.Outlined.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
                        }
                        Spacer(Modifier.width(14.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(it.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(it.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (manager) {
                            Text(it.installed ?: "Not installed", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (updatable) Text("New: ${it.latest}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (manager) {
                        // the driver has no version to compare with, so it can always be fetched again
                        val upToDate = it.installed != null && it.key != "drivers" && !updatable
                        Spacer(Modifier.width(10.dp))
                        FilledTonalButton(enabled = !Installs.working && it.latest != null && !upToDate,
                            shape = RoundedCornerShape(14.dp), onClick = { Installs.start(filesDir, listOf(it), manager) }) {
                            Text(when {
                                active -> "Working"
                                it.installed == null -> "Install"
                                updatable -> "Update"
                                it.key == "drivers" -> "Reinstall"
                                else -> "Up to date"
                            })
                        }
                    }
                }
                if (active) {
                    Spacer(Modifier.height(12.dp))
                    val p = Installs.progress
                    if (p in 0f..1f) LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(Installs.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
