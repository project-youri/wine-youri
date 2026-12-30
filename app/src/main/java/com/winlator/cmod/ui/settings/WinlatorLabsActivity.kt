package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.uiOptionLabel
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.theme.WinZTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign

class WinlatorLabsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyAppFullscreen(this)
        val root = FrameLayout(this).apply { id = View.generateViewId() }
        setContentView(root)
        root.addView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent { WinZTheme { LabsScreen { finish() } } }
        }, FrameLayout.LayoutParams(-1, -1))
    }
    override fun onResume() {
        super.onResume()
        applyAppFullscreen(this)
    }
}

@Immutable
private data class Capability(val key: String, val value: String)

@Immutable
private data class DriverReport(
    val driver: String,
    val sections: Map<String, List<Capability>>,
    val error: String? = null
) {
    private val maps by lazy { sections.mapValues { (_, rows) -> rows.associate { it.key to it.value } } }
    fun get(section: String): List<Capability> = sections[section].orEmpty()
    fun map(section: String): Map<String, String> = maps[section].orEmpty()
    fun supported(section: String) = get(section).count { it.value == "Supported" }
    fun export(): String = buildString {
        appendLine(uiStr(R.string.ui_labs_graphics_information))
        appendLine(uiStr(R.string.ui_text_64aff31ebf10) + driver)
        error?.let { appendLine("Error: " + it) }
        get("warning").forEach { appendLine("Warning: " + it.value) }
        listOf("overview", "feature", "extension", "limit", "format").forEach { section ->
            appendLine("\n[" + section + "]")
            get(section).forEach { entry -> appendLine(entry.key + ": " + entry.value) }
        }
        appendLine("\nReported capabilities, not features enabled in a running game.")
    }
}

private fun installedDrivers(context: Context): List<String> {
    val dir = File(context.filesDir, "contents/adrenotools")
    return (listOf("System") + dir.listFiles()
        .orEmpty()
        .filter { it.isDirectory && File(it, "meta.json").isFile }
        .map { it.name }
        .sortedWith(String.CASE_INSENSITIVE_ORDER)).distinct()
}

private fun queryDriver(context: Context, driver: String): DriverReport {
    val rows = mutableMapOf<String, MutableList<Capability>>()
    var error: String? = null
    try {
        GPUInformation.queryCapabilities(driver, context).forEach { encoded ->
            val fields = encoded.split('\t', limit = 3)
            if (fields.size == 3) {
                if (fields[0] == "error") error = fields[2]
                else rows.getOrPut(fields[0]) { mutableListOf() }.add(Capability(fields[1], fields[2]))
            }
        }
    } catch (e: Exception) {
        error = e.message ?: uiStr(R.string.ui_vulkan_probe_failed)
    } catch (e: LinkageError) {
        error = e.message ?: uiStr(R.string.ui_native_probe_unavailable)
    }
    return DriverReport(driver, rows,
        error ?: if (rows.isEmpty())
            uiStr(R.string.ui_the_driver_returned_no_vulkan_capabilities_it_may_have_failed_to_)
        else null)
}

private fun copyReport(context: Context, report: DriverReport) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(uiStr(R.string.ui_labs_report), report.export()))
    Toast.makeText(context, uiStr(R.string.ui_driver_report_copied), Toast.LENGTH_SHORT).show()
}

private val tabs = listOf("Overview", "Features", "Extensions", "Limits", "Formats")
private val sections = listOf("overview", "feature", "extension", "limit", "format")
private val compareTabs = listOf("Differences", "Features", "Extensions", "Formats", "Limits")
private val compareSections = listOf("feature", "extension", "format", "limit")
private val checks = listOf("storageBuffer16BitAccess", "descriptorIndexing", "timelineSemaphore", "dynamicRendering")

@Immutable
private data class Difference(val name: String, val a: String, val b: String)

private fun compare(a: DriverReport, b: DriverReport, tab: Int, changedOnly: Boolean, query: String): List<Difference> {
    val missing = uiStr(R.string.ui_not_reported)
    val wanted = if (tab == 0) compareSections else listOf(compareSections[tab - 1])
    return wanted.flatMap { section ->
        val left = a.map(section)
        val right = b.map(section)
        (left.keys + right.keys).toSortedSet()
            .filter { (tab != 0 && !changedOnly) || left[it] != right[it] }
            .map { key ->
                val name = if (tab == 0) section.uppercase() + " • " + key else key
                Difference(name, left[key] ?: missing, right[key] ?: missing)
            }
    }.filter { it.name.matches(query) || it.a.matches(query) || it.b.matches(query) }
}

private fun String.matches(query: String) = contains(query.trim(), ignoreCase = true)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LabsScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val drivers = remember { installedDrivers(context) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var driver by rememberSaveable { mutableStateOf("System") }
    var otherDriver by rememberSaveable { mutableStateOf(drivers.getOrElse(1) { "System" }) }
    var first by remember { mutableStateOf<DriverReport?>(null) }
    var second by remember { mutableStateOf<DriverReport?>(null) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var compareTab by rememberSaveable { mutableIntStateOf(0) }
    var changedOnly by rememberSaveable { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    val reports = remember { java.util.concurrent.ConcurrentHashMap<String, DriverReport>() }

    fun show(next: Int) { query = ""; page = next }
    fun back() { if (page == 0) onExit() else show(0) }
    BackHandler { back() }

    // The legacy Vulkan JNI loader shares instance and library handles.
    // Never run two driver probes simultaneously.
    LaunchedEffect(page, driver, otherDriver, refresh) {
        if (page != 0) {
            first = null
            second = null
            val result = withContext(Dispatchers.IO) {
                fun cached(name: String): DriverReport =
                    reports[name] ?: queryDriver(context.applicationContext, name).also {
                        if (it.error == null) reports[name] = it
                    }
                cached(driver) to if (page == 2) cached(otherDriver) else null
            }
            first = result.first
            second = result.second
        }
    }

    // worked out once per change, not on every frame of a scroll
    val entries = remember(first, tab, query) {
        first?.get(sections[tab]).orEmpty().filter { it.key.matches(query) || it.value.matches(query) }
    }
    val differences = remember(first, second, compareTab, changedOnly, query) {
        val a = first
        val b = second
        if (a == null || b == null) emptyList() else compare(a, b, compareTab, changedOnly, query)
    }
    val listState = remember(page, tab, compareTab) { LazyListState() }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.ui_back)) }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    uiStr(when (page) { 1 -> R.string.ui_graphics_information; 2 -> R.string.ui_compare_drivers; else -> R.string.ui_labs }),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold
                )
                Text(
                    uiStr(if (page == 0) R.string.ui_experimental_tools_and_diagnostics else R.string.ui_labs),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (page != 0) {
                IconButton(onClick = {
                    reports.remove(driver)
                    reports.remove(otherDriver)
                    refresh++
                }) { Icon(Icons.Outlined.Refresh, uiStr(R.string.ui_refresh_driver_information)) }
            }
            val report = first
            if (page == 1 && report != null) {
                IconButton(onClick = { copyReport(context, report) }) {
                    Icon(Icons.Outlined.ContentCopy, uiStr(R.string.ui_copy_report))
                }
            }
        }

        // One list owns the scrolling of every page: in landscape the pickers move out of the way,
        // and the tabs stay at the top.
        LazyColumn(
            state = listState,
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (page) {
                0 -> {
                    item { Title(uiStr(R.string.ui_graphics_drivers)) }
                    item {
                        LabsCard {
                            LabsLink(Icons.Outlined.Memory, uiStr(R.string.ui_graphics_information),
                                uiStr(R.string.ui_gpu_vulkan_features_extensions_limits_and_formats)) { show(1) }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            LabsLink(Icons.AutoMirrored.Outlined.CompareArrows, uiStr(R.string.ui_compare_drivers),
                                uiStr(R.string.ui_compare_capabilities_of_two_installed_drivers)) { show(2) }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            LabsLink(Icons.Outlined.Speed, uiStr(R.string.ui_gpu_tests),
                                uiStr(R.string.ui_validate_and_benchmark_compatible_vulkan_drivers)) {
                                context.startActivity(Intent(context, GpuTestsActivity::class.java))
                            }
                        }
                    }
                }
                1 -> {
                    item("drivers") {
                        LabsCard {
                            DriverPicker(uiStr(R.string.ui_selected_driver), driver, drivers) { driver = it; query = "" }
                        }
                    }
                    val report = first
                    when {
                        report == null -> item("loading") { Loading() }
                        report.error != null -> item("error") { ErrorCard(report.error) }
                        else -> {
                            stickyHeader("tabs") { Tabs(tabs, tab) { tab = it; query = "" } }
                            if (tab == 0) overview(report) { copyReport(context, report) }
                            else {
                                if (tab == 2) items(report.get("warning")) { LabsNote(it.value) }
                                if (tab == 4) item("sampled") { LabsNote(uiStr(R.string.ui_support_for_sampled_textures_using_optimal_tiling)) }
                                item("search") { Search(uiStr(R.string.ui_search) + tabs[tab].lowercase(), query) { query = it } }
                                item("count") {
                                    Count(entries.size.toString() + uiStr(R.string.ui_of) + report.get(sections[tab]).size + uiStr(R.string.ui_entries))
                                }
                                items(entries, key = { it.key }) { ValueRow(it.key, it.value) }
                            }
                        }
                    }
                }
                else -> {
                    item("drivers") {
                        LabsCard {
                            DriverPicker(uiStr(R.string.ui_driver_a), driver, drivers) { driver = it; query = "" }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            DriverPicker(uiStr(R.string.ui_driver_b), otherDriver, drivers) { otherDriver = it; query = "" }
                        }
                    }
                    val a = first
                    val b = second
                    val failure = listOfNotNull(a?.error, b?.error).joinToString("; ")
                    when {
                        a == null || b == null -> item("loading") { Loading() }
                        failure.isNotEmpty() -> item("error") { ErrorCard(failure) }
                        else -> {
                            item("summary") { ComparisonSummary(a, b) }
                            stickyHeader("tabs") { Tabs(compareTabs, compareTab) { compareTab = it; query = "" } }
                            item("search") {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Search(uiStr(R.string.ui_search_comparison), query, Modifier.weight(1f)) { query = it }
                                    if (compareTab != 0) {
                                        FilterChip(selected = changedOnly,
                                            onClick = { changedOnly = !changedOnly },
                                            label = { Text(uiStr(R.string.ui_changed)) })
                                    }
                                }
                            }
                            item("count") {
                                Count(differences.size.toString() +
                                    uiStr(if (compareTab == 0 || changedOnly) R.string.ui_differences else R.string.ui_entries))
                            }
                            if (differences.isEmpty()) item("empty") { LabsNote(uiStr(R.string.ui_no_differences_found_for_the_current_filter)) }
                            items(differences, key = { it.name }) { CompareValueRow(it) }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.overview(report: DriverReport, copy: () -> Unit) {
    items(report.get("warning")) { LabsNote(it.value) }
    item("current") {
        DetailsCard(uiStr(R.string.ui_current_driver)) {
            val source = if (report.driver == "System") uiStr(R.string.ui_android_system) else "Custom (AdrenoTools)"
            val details = report.get("overview") + Capability("Driver", report.driver) + Capability("Source", source)
            details.forEach {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SummaryRow(it.key, it.value)
            }
        }
    }
    item("totals") {
        DetailsCard(uiStr(R.string.ui_driver_summary)) {
            SummaryRow(uiStr(R.string.ui_features), report.supported("feature").toString() +
                " / " + report.get("feature").size + " supported")
            SummaryRow(uiStr(R.string.ui_extensions), report.get("extension").size.toString() + " available")
            SummaryRow(uiStr(R.string.ui_limits), report.get("limit").size.toString() + " queried")
            SummaryRow(uiStr(R.string.ui_formats), report.supported("format").toString() +
                " / " + report.get("format").size + uiStr(R.string.ui_sampled_textures_supported))
        }
    }
    item("checks") {
        DetailsCard(uiStr(R.string.ui_compatibility_checks)) {
            checks.forEach { SummaryRow(it, report.map("feature")[it] ?: uiStr(R.string.ui_not_queried)) }
            SummaryRow("VK_KHR_swapchain",
                if ("VK_KHR_swapchain" in report.map("extension")) "Available" else uiStr(R.string.ui_not_reported))
        }
    }
    item("caveat") {
        LabsNote(uiStr(R.string.ui_this_page_shows_driver_capabilities_not_features_enabled_by_a_run) +
            uiStr(R.string.ui_compatibility_checks_do_not_guarantee_dxvk_or_vkd3d_support))
    }
    item("copy") {
        FilledTonalButton(onClick = copy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(uiStr(R.string.ui_copy_driver_report))
        }
    }
}

@Composable
private fun Tabs(titles: List<String>, selected: Int, select: (Int) -> Unit) {
    ScrollableTabRow(
        selectedTabIndex = selected,
        edgePadding = 0.dp,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.primary
    ) {
        titles.forEachIndexed { index, title ->
            Tab(selected = selected == index, onClick = { select(index) }, text = { Text(title) })
        }
    }
}

@Composable
private fun Search(label: String, value: String, modifier: Modifier = Modifier, change: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = change,
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = if (value.isEmpty()) null else {
            { IconButton(onClick = { change("") }) { Icon(Icons.Outlined.Close, uiStr(R.string.ui_close)) } }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun DriverPicker(title: String, current: String, drivers: List<String>, select: (String) -> Unit) {
    var opened by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            TextButton(onClick = { opened = true }) {
                Text(uiOptionLabel(current))
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(expanded = opened, onDismissRequest = { opened = false }) {
                drivers.forEach { name ->
                    DropdownMenuItem(text = { Text(uiOptionLabel(name)) }, onClick = {
                        opened = false
                        select(name)
                    })
                }
            }
        }
    }
}

@Composable
private fun LabsCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) { Column { content() } }
}

@Composable
private fun DetailsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    LabsCard {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun LabsLink(icon: ImageVector, title: String, subtitle: String, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = click).padding(15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, null)
    }
}

@Composable
private fun Title(title: String) {
    Text(title, modifier = Modifier.padding(vertical = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Count(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LabsNote(message: String) {
    LabsCard {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(message, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun ErrorCard(message: String) {
    LabsCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(uiStr(R.string.ui_driver_query_failed),
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
            Text(uiStr(R.string.ui_try_the_system_driver_or_inspect_the_installed_driver_s_package_a),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun valueColor(value: String, plain: Color) = when (value) {
    "Unsupported", "Unavailable" -> MaterialTheme.colorScheme.error
    "Supported", "Available", "Sampled" -> MaterialTheme.colorScheme.primary
    else -> plain
}

@Composable
private fun ValueRow(label: String, value: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f))
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(10.dp))
            Text(value, style = MaterialTheme.typography.bodySmall,
                color = valueColor(value, MaterialTheme.colorScheme.onSurfaceVariant),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SummaryRow(label: String, result: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(result, color = valueColor(result, MaterialTheme.colorScheme.onSurfaceVariant),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 150.dp))
    }
}

@Composable
private fun ComparisonSummary(a: DriverReport, b: DriverReport) {
    val changed = remember(a, b) {
        compareSections.map { section ->
            val left = a.map(section)
            val right = b.map(section)
            (left.keys + right.keys).count { left[it] != right[it] }
        }
    }
    DetailsCard(uiStr(R.string.ui_summary)) {
        DriverSummaryLine("A", a)
        DriverSummaryLine("B", b)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf("Features", "Extensions", "Formats", "Limits").forEachIndexed { index, name ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(changed[index].toString(), style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    Text(name, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun DriverSummaryLine(label: String, report: DriverReport) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Text(uiOptionLabel(report.driver), style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(uiStr(R.string.ui_vk_1_s_2_s_ext, report.map("overview")["Vulkan API"] ?: "Unknown", report.get("extension").size),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CompareValueRow(entry: Difference) {
    LabsCard {
        Column(Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(entry.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompareSide("A", entry.a, Modifier.weight(1f))
                CompareSide("B", entry.b, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CompareSide(label: String, value: String, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(uiStr(R.string.ui_text_cda0c22ca700) + label, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.bodyMedium,
            color = valueColor(value, MaterialTheme.colorScheme.onSurface),
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
