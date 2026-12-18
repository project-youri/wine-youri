package com.winlator.cmod.youri

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.OnboardingActivity
import com.winlator.cmod.ui.theme.WinZTheme
import kotlin.concurrent.thread

private class Item(val key: String, val title: String, val repo: String, val asset: String, val required: Boolean) {
    var latest by mutableStateOf<String?>(null)
    var installed by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
}

/** Setup (first run) and component manager (extra component_manager) for Tono-Youri. */
class YouriSetupActivity : ComponentActivity() {
    private val items = listOf(
        Item("winedroid", "Winedroid runtime", "youri-winedroid", "winedroid-${YouriInstaller.abi()}.tar.xz", true),
        Item("fex", "FEX", "youri-FEX", "fex-arm64.tar.xz", false),
        Item("dxvk", "DXVK", "youri-dxvk", "dxvk-android.tar.xz", false),
        Item("drivers", "GPU driver", "youri-drivers", "manifest.json", false),
        Item("zink", "Zink", "youri-zink", "zink-android-arm64.zip", false),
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
            runOnUiThread { progress = if (total > 0) mb.toFloat() / total else -1f; status = "Downloading $mb / $total MB" }
        }
        YouriInstaller.unpack = YouriInstaller.Unpack { p, _ ->
            runOnUiThread { progress = p / 100f; status = "Unpacking $p%" }
        }
        refresh()
        setContent {
            WinZTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp).widthIn(max = 560.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(if (manager) "Components" else "Welcome to Tono-Youri", style = MaterialTheme.typography.headlineMedium)
                        Text(if (manager) "Runtime and components from Project Youri." else "Let's download the runtime. This only happens once.")
                        items.forEach { item -> ComponentCard(item) }
                        if (working) {
                            if (progress in 0f..1f) LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth())
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(status)
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (manager) Button(onClick = { finish() }) { Text("Close") }
                            else {
                                Button(enabled = !working, onClick = { installAll() }) { Text(if (error != null) "Retry" else "Download") }
                                OutlinedButton(enabled = !working && YouriInstaller.installed(filesDir), onClick = { enter() }) { Text("Continue") }
                            }
                        }
                    }
                }
            }
        }
        if (!manager && !YouriInstaller.installed(filesDir)) installAll()
        else if (!manager) enter()
    }

    @Composable
    private fun ComponentCard(it: Item) {
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(it.title, style = MaterialTheme.typography.titleMedium)
                    Text("Installed: ${it.installed ?: "no"}  Latest: ${it.latest ?: "..."}", style = MaterialTheme.typography.bodySmall)
                }
                if (manager) {
                    val upToDate = it.installed != null && (it.key == "drivers" || it.installed == it.latest)
                    Button(enabled = !working && it.latest != null && !upToDate, onClick = { install(listOf(it)) }) {
                        Text(if (it.installed == null) "Install" else if (upToDate) "Up to date" else "Update")
                    }
                }
            }
        }
    }

    private fun refresh() = thread {
        items.forEach { i ->
            i.installed = tagOf(i)
            i.latest = if (i.key == "drivers") "nightly" else YouriInstaller.latest(i.repo, i.asset)[0]
        }
    }

    private fun tagOf(i: Item): String? =
        if (i.key == "drivers") org.projectyouri.winehost.Launch.driversInstalled(filesDir)?.lineSequence()?.firstOrNull()
        else YouriInstaller.installedTag(filesDir, i.key)

    private fun installAll() = install(items.filter { it.required || it.installed == null })

    private fun install(list: List<Item>) {
        if (working) return
        working = true; error = null
        thread {
            try {
                for (i in list) {
                    runOnUiThread { status = "Preparing ${i.title}"; progress = -1f }
                    try { when (i.key) {
                        "winedroid" -> YouriInstaller.installWinedroid(filesDir)
                        "fex" -> YouriInstaller.installFex(filesDir)
                        "dxvk" -> YouriInstaller.installDxvk(filesDir)
                        "zink" -> YouriInstaller.installZink(filesDir)
                        "drivers" -> org.projectyouri.winehost.Launch.installDrivers(filesDir)
                    } } catch (e: Exception) { if (i.key != "drivers" || manager) throw e }
                    i.installed = tagOf(i)
                }
                runOnUiThread { working = false; if (!manager) enter() }
            } catch (e: Exception) {
                runOnUiThread { working = false; error = "Failed: ${e.message ?: e.javaClass.simpleName}" }
            }
        }
    }

    private fun enter() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).edit()
            .putBoolean(OnboardingActivity.PREF_ONBOARDING_COMPLETE, true).apply()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
