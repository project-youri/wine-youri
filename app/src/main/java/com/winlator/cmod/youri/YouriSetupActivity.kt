package com.winlator.cmod.youri

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import kotlin.concurrent.thread

private enum class State { Pending, Working, Done, Failed }

private class Item(val key: String, val title: String, val about: String, val repo: String, val asset: String, val required: Boolean) {
    var latest by mutableStateOf<String?>(null)
    var installed by mutableStateOf<String?>(null)
    var state by mutableStateOf(State.Pending)
}

/** First-run setup (welcome, then install everything) and the component manager (extra component_manager). */
class YouriSetupActivity : ComponentActivity() {
    private val items = listOf(
        Item("winedroid", "Winedroid runtime", "Runs Windows programs", "youri-winedroid", "winedroid-${YouriInstaller.abi()}.tar.xz", true),
        Item("fex", "FEX", "x86 translation", "youri-FEX", "fex-arm64.tar.xz", false),
        Item("dxvk", "DXVK", "Direct3D 9 to 11 on Vulkan", "youri-dxvk", "dxvk-android.tar.xz", false),
        Item("zink", "Zink", "OpenGL on Vulkan", "youri-zink", "zink-android-arm64.zip", false),
        Item("drivers", "GPU driver", "Vulkan driver for your device", "youri-drivers", "manifest.json", false),
        Item("wrapper", "Vulkan wrapper", "Downloads separately from the GPU driver", "youri-wrapper", "youri-wrapper.zip", false),
    ).filter { it.key != "fex" && it.key != "zink" || YouriInstaller.arm64() }

    private var status by mutableStateOf("")
    private var error by mutableStateOf<String?>(null)
    private var progress by mutableStateOf(-1f)
    private var working by mutableStateOf(false)
    private var manager = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        manager = intent.getBooleanExtra(OnboardingActivity.EXTRA_COMPONENT_MANAGER, false)
        YouriInstaller.progress = YouriInstaller.Progress { mb, total ->
            runOnUiThread { progress = if (total > 0) mb.toFloat() / total else -1f; status = "Downloading $mb of $total MB" }
        }
        YouriInstaller.unpack = YouriInstaller.Unpack { p, _ ->
            runOnUiThread { progress = p / 100f; status = "Unpacking $p%" }
        }
        refresh()
        val welcomeSeen = !manager && YouriInstaller.installed(filesDir)
        setContent {
            WinZTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var welcome by rememberSaveable { mutableStateOf(!manager && !welcomeSeen) }
                    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 16.dp), contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                            if (welcome) Welcome { welcome = false; installAll() }
                            else Components()
                        }
                    }
                }
            }
        }
        if (welcomeSeen && !manager) enter()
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
            Text(if (manager) "Components" else "Setting things up", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items) { Card(it) }
            }
            if (working) {
                if (progress in 0f..1f) LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (manager) OutlinedButton(onClick = { finish() }, shape = RoundedCornerShape(14.dp)) { Text("Close") }
                else if (error != null) Button(enabled = !working, onClick = { installAll() }, shape = RoundedCornerShape(14.dp)) { Text("Retry") }
            }
        }
    }

    @Composable
    private fun Card(it: Item) {
        OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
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
                    if (manager) Text("Installed: ${it.installed ?: "no"}   Latest: ${it.latest ?: "..."}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (manager) {
                    val upToDate = it.installed != null && (it.key == "drivers" || it.installed == it.latest)
                    FilledTonalButton(enabled = !working && it.latest != null && !upToDate, shape = RoundedCornerShape(14.dp), onClick = { install(listOf(it)) }) {
                        Text(if (it.installed == null) "Install" else if (upToDate) "Up to date" else "Update")
                    }
                }
            }
        }
    }

    private fun tagOf(i: Item): String? =
        if (i.key == "drivers") YouriInstaller.driversInstalled(filesDir)?.lines()?.firstOrNull()
        else YouriInstaller.installedTag(filesDir, i.key)

    private fun refresh() = thread {
        items.forEach { i ->
            i.installed = tagOf(i)
            if (i.installed != null) i.state = State.Done
            i.latest = if (i.key == "drivers") "nightly" else YouriInstaller.latestVersion(i.repo, i.asset)
        }
    }

    private fun installAll() = install(items.filter { it.required || it.installed == null })

    private fun install(list: List<Item>) {
        if (working) return
        working = true; error = null
        list.forEach { it.state = State.Pending }
        thread {
            try {
                for (i in list) {
                    i.state = State.Working
                    runOnUiThread { status = "Preparing ${i.title}"; progress = -1f }
                    try {
                        when (i.key) {
                            "winedroid" -> YouriInstaller.installWinedroid(filesDir)
                            "fex" -> YouriInstaller.installFex(filesDir)
                            "dxvk" -> YouriInstaller.installDxvk(filesDir)
                            "zink" -> YouriInstaller.installZink(filesDir)
                            "drivers" -> YouriInstaller.installDrivers(filesDir)
                            "wrapper" -> YouriInstaller.installWrapper(filesDir)
                        }
                        i.installed = tagOf(i)
                        i.state = State.Done
                    } catch (e: Exception) {
                        i.state = State.Failed
                        if ((i.key != "drivers" && i.key != "wrapper") || manager) throw e
                    }
                }
                runOnUiThread { working = false; if (!manager) enter() }
            } catch (e: Exception) {
                runOnUiThread { working = false; error = "Failed: ${e.message ?: e.javaClass.simpleName}" }
            }
        }
    }

    private fun enter() {
        PreferenceManager.getDefaultSharedPreferences(this).edit()
            .putBoolean(OnboardingActivity.PREF_ONBOARDING_COMPLETE, true).apply()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
