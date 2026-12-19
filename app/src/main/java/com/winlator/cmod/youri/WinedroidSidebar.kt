package com.winlator.cmod.youri

import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.theme.dividerColor
import com.winlator.cmod.ui.theme.hairlineColor

/** Ludashi's in-game sidebar, driven by the Winedroid screen instead of the old X server activity. */
class WinedroidSidebar private constructor(private val host: SidebarHost, private val view: ComposeView) {
    internal val openState = mutableStateOf(false)
    val isOpen: Boolean get() = openState.value
    fun open() { openState.value = true }
    fun close() { openState.value = false }
    fun toggle() { openState.value = !openState.value }

    companion object {
        @JvmStatic fun attach(parent: FrameLayout, host: SidebarHost): WinedroidSidebar {
            val ctx = parent.context
            lateinit var holder: WinedroidSidebar
            val view = ComposeView(ctx).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            }
            holder = WinedroidSidebar(host, view)
            view.setContent { WinZOverlayTheme { Overlay(holder, host) } }
            parent.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
            return holder
        }
    }
}

private data class Page(val icon: Int, val label: String)
private val pages = listOf(
    Page(R.drawable.ic_sidebar_gpu, "Rendering"),
    Page(R.drawable.ic_sidebar_effects, "Screen"),
    Page(R.drawable.icon_mouse, "Input"),
    Page(R.drawable.ic_sidebar_performance, "HUD")
)

@Composable
private fun Overlay(state: WinedroidSidebar, host: SidebarHost) {
    val shown = state.openState.value
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)).clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { state.close() })
        }
        AnimatedVisibility(shown, enter = slideInHorizontally { -it } + fadeIn(), exit = slideOutHorizontally { -it } + fadeOut()) {
            Panel(host)
        }
    }
}

@Composable
private fun Panel(host: SidebarHost) {
    var selected by remember { mutableIntStateOf(0) }
    val width = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.66f).coerceAtMost(470f).dp
    Surface(Modifier.width(width).fillMaxHeight().padding(start = 6.dp, top = 10.dp, end = 10.dp, bottom = 10.dp).pointerInput(Unit) { },
        shape = WinZShapes.ExtraLarge, color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, hairlineColor()), shadowElevation = 8.dp) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(58.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                pages.forEachIndexed { i, p ->
                    RailButton(selected == i, { selected = i }) { Icon(painterResource(p.icon), p.label, Modifier.size(23.dp)) }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = dividerColor())
                RailButton(false, { host.exitWine() }) { Icon(Icons.Outlined.PowerSettingsNew, "Exit", tint = MaterialTheme.colorScheme.error) }
            }
            VerticalDivider(color = dividerColor())
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(pages[selected].label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                when (selected) {
                    0 -> RenderingPage(host)
                    1 -> ScreenPage(host)
                    2 -> InputPage(host)
                    else -> HudPage(host)
                }
            }
        }
    }
}

@Composable
private fun RailButton(selected: Boolean, click: () -> Unit, icon: @Composable () -> Unit) {
    val fill by animateColorAsState(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, label = "rail")
    Surface(click, Modifier.size(44.dp), shape = WinZShapes.Medium, color = fill,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface) {
        Box(contentAlignment = Alignment.Center) { icon() }
    }
}

@Composable
private fun SwitchRow(label: String, initial: Boolean, change: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(initial) }
    Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch) { on = it; change(it) }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(on, null)
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun SliderRow(label: String, min: Float, max: Float, initial: Int, show: (Int) -> String = { it.toString() }, change: (Int) -> Unit) {
    var v by remember { mutableFloatStateOf(initial.toFloat()) }
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(show(v.toInt()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(v, { v = it }, valueRange = min..max, onValueChangeFinished = { change(v.toInt()) })
    }
}

@Composable
private fun RenderingPage(host: SidebarHost) {
    val rows = remember { host.runtimeRows() }
    Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant, border = BorderStroke(1.dp, hairlineColor())) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Runtime Status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            rows.forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(r[0], Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text(r[1], Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall,
                        color = if (r[2] == "active") Color(0xFF81C995) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    SwitchRow("DXVK (Direct3D on Vulkan)", host.dxvkOn()) { host.setDxvkOn(it) }
    SwitchRow("Zink (OpenGL on Vulkan)", host.zinkOn()) { host.setZinkOn(it) }
    Note("Both apply the next time a game starts.")
    SliderRow("FPS limit", 0f, 144f, host.fpsLimit(), { if (it == 0) "Off" else it.toString() }) { host.setFpsLimit(it) }
    Note("Caps the frames per second sent to the screen. Off means as fast as the game draws.")
}

@Composable
private fun ScreenPage(host: SidebarHost) {
    Text("Orientation", style = MaterialTheme.typography.labelLarge)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Landscape" to 0, "Portrait" to 1, "Auto" to 2).forEach { (t, m) ->
            OutlinedButton({ host.setOrientationMode(m) }, Modifier.weight(1f), shape = WinZShapes.Small, contentPadding = PaddingValues(4.dp)) { Text(t, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
        }
    }
    Note("The display scale is set in the app settings and applies when Wine starts.")
}

@Composable
private fun InputPage(host: SidebarHost) {
    if (host.touchControlsAvailable()) SwitchRow("On-screen controls", host.touchControlsShown()) { host.showTouchControls(it) }
    SwitchRow("Keyboard opens on text fields", host.autoKeyboard()) { host.setAutoKeyboard(it) }
    SwitchRow("Touch haptic feedback", host.hapticOn()) { host.setHapticOn(it) }
    OutlinedButton({ host.toggleKeyboard() }, Modifier.fillMaxWidth(), shape = WinZShapes.Medium) { Text("Show / hide keyboard") }
    Note("Touch works as a touchpad: tap to click, drag to move. Four fingers tap opens this menu.")
}

@Composable
private fun HudPage(host: SidebarHost) {
    SwitchRow("Enable HUD", host.hudShown()) { host.showHud(it) }
    val keys = listOf("fps" to "FPS", "graph" to "FPS graph", "ram" to "RAM", "cpu" to "CPU (Wine)", "gpu" to "GPU", "bat" to "Battery temp", "pwr" to "Power (W)")
    val defs = mapOf("fps" to true, "graph" to true, "ram" to true)
    keys.forEach { (k, label) -> SwitchRow(label, host.hudOpt(k, defs[k] ?: false)) { host.setHudOpt(k, it) } }
    SliderRow("HUD size", 8f, 24f, host.hudInt("size", 11)) { host.setHudInt("size", it) }
    SliderRow("HUD opacity", 20f, 100f, host.hudInt("opacity", 100)) { host.setHudInt("opacity", it) }
    OutlinedButton({ host.resetHud() }, Modifier.fillMaxWidth(), shape = WinZShapes.Medium) { Text("Reset HUD") }
    Note("Drag the HUD anywhere on the screen.")
}
