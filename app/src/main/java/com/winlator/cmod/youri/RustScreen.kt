package com.winlator.cmod.youri

import android.app.Activity
import android.app.NativeActivity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.toArgb
import com.winlator.cmod.R
import com.winlator.cmod.core.ActionsUpdates
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.settings.GpuTestsActivity
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.winlatorColorScheme
import com.winlator.cmod.ui.uiOptionLabel
import com.winlator.cmod.ui.uiStr
import java.io.File

/** The screens written in Rust (app/src/main/rust/youri-ui), shown in a process of their own. */
class RustScreen : NativeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // started with `am start` by the test on the emulator: nobody has written the file yet
        if (intent.getBooleanExtra("prepare", false)) {
            write(this, intent.getStringExtra("screen") ?: ABOUT,
                intent.getIntExtra("page", 0), intent.getIntExtra("tab", 0))
        }
        super.onCreate(savedInstanceState)
    }

    override fun onDestroy() {
        super.onDestroy()
        // the screen library can be set up only once in a process
        Process.killProcess(Process.myPid())
    }

    /** What the Rust side asks for while a screen is open, from any of its threads. */
    @Keep
    fun request(what: String): String = try {
        val name = what.substringBefore(':')
        val value = what.substringAfter(':', "")
        when (name) {
            "driver" -> GPUInformation.queryCapabilities(value, this).joinToString("\n") { it.replace('\n', ' ') }
            "copy" -> {
                runOnUiThread {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(uiStr(R.string.ui_labs_report), value))
                    Toast.makeText(this, uiStr(R.string.ui_driver_report_copied), Toast.LENGTH_SHORT).show()
                }
                ""
            }
            "gputests" -> {
                runOnUiThread { startActivity(Intent(this, GpuTestsActivity::class.java)) }
                ""
            }
            else -> ""
        }
    } catch (failure: Exception) {
        "error\t\t" + (failure.message ?: uiStr(R.string.ui_vulkan_probe_failed))
    } catch (failure: LinkageError) {
        "error\t\t" + (failure.message ?: uiStr(R.string.ui_native_probe_unavailable))
    }

    companion object {
        private const val ABOUT = "about"

        @JvmStatic
        fun openAbout(activity: Activity) = open(activity, ABOUT)

        /** Device Information: what the Vulkan drivers report, and a comparison of two. */
        @JvmStatic
        fun openDeviceInfo(activity: Activity) = open(activity, "device")

        private fun open(activity: Activity, screen: String) {
            write(activity, screen)
            activity.startActivity(Intent(activity, RustScreen::class.java))
        }

        /** Hands the texts and the colours of the theme to the Rust side. */
        private fun write(activity: Activity, screen: String, page: Int = 0, tab: Int = 0) {
            UiStrings.install(activity)
            val lines = mutableListOf("screen" to screen, "page" to page.toString(), "tab" to tab.toString())
            if (screen == ABOUT) about(activity, lines) else device(activity, lines)
            val colors = winlatorColorScheme(WinlatorThemeManager.currentTheme(activity))
            listOf(
                "primary" to colors.primary,
                "error" to colors.error,
                "surface" to colors.surface,
                "surfaceVariant" to colors.surfaceVariant,
                "onSurface" to colors.onSurface,
                "onSurfaceVariant" to colors.onSurfaceVariant,
                "outline" to colors.outline,
                "outlineVariant" to colors.outlineVariant,
                "primaryContainer" to colors.primaryContainer,
                "secondaryContainer" to colors.secondaryContainer,
                "onSecondaryContainer" to colors.onSecondaryContainer,
            ).forEach { (name, color) -> lines.add("colour.$name" to "%08x".format(color.toArgb())) }
            File(activity.filesDir, "rust-screen.txt")
                .writeText(lines.joinToString("\n") { (key, value) -> "$key=${value.replace('\n', ' ')}" })
        }

        private fun about(activity: Activity, lines: MutableList<Pair<String, String>>) {
            val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
            val build = ActionsUpdates.installedBuild(activity)
            lines += listOf(
                "version" to uiStr(R.string.version) + " " + version,
                "build" to (build?.let { "Build #" + it.number + " \u00b7 " + it.sha.take(7) } ?: ""),
                "report" to uiStr(R.string.app_info_report_issue),
                "developed" to uiStr(R.string.app_info_developed_by),
                "credits" to uiStr(R.string.credits_and_third_party_apps),
                "music" to uiStr(R.string.ui_big_picture_mode_music_by),
                "close" to uiStr(R.string.app_info_close),
            )
        }

        private fun device(activity: Activity, lines: MutableList<Pair<String, String>>) {
            fun add(key: String, @StringRes id: Int) = lines.add(key to uiStr(id))
            add("labs", R.string.ui_labs)
            add("experimental", R.string.ui_experimental_tools_and_diagnostics)
            add("graphics_drivers", R.string.ui_graphics_drivers)
            add("information", R.string.ui_graphics_information)
            add("information_about", R.string.ui_gpu_vulkan_features_extensions_limits_and_formats)
            add("compare", R.string.ui_compare_drivers)
            add("compare_about", R.string.ui_compare_capabilities_of_two_installed_drivers)
            add("tests", R.string.ui_gpu_tests)
            add("tests_about", R.string.ui_validate_and_benchmark_compatible_vulkan_drivers)
            add("selected", R.string.ui_text_64aff31ebf10)
            add("driver_word", R.string.ui_text_cda0c22ca700)
            add("driver_a", R.string.ui_driver_a)
            add("driver_b", R.string.ui_driver_b)
            add("search", R.string.ui_search)
            add("search_compare", R.string.ui_search_comparison)
            add("changed", R.string.ui_changed)
            add("of", R.string.ui_of)
            add("entries", R.string.ui_entries)
            add("differences", R.string.ui_differences)
            add("no_differences", R.string.ui_no_differences_found_for_the_current_filter)
            add("query_failed", R.string.ui_driver_query_failed)
            add("try_system", R.string.ui_try_the_system_driver_or_inspect_the_installed_driver_s_package_a)
            add("nothing", R.string.ui_the_driver_returned_no_vulkan_capabilities_it_may_have_failed_to_)
            add("current_driver", R.string.ui_current_driver)
            add("android_system", R.string.ui_android_system)
            add("summary_title", R.string.ui_driver_summary)
            add("summary", R.string.ui_summary)
            add("features", R.string.ui_features)
            add("extensions", R.string.ui_extensions)
            add("limits", R.string.ui_limits)
            add("formats", R.string.ui_formats)
            add("sampled", R.string.ui_sampled_textures_supported)
            add("sampled_note", R.string.ui_support_for_sampled_textures_using_optimal_tiling)
            add("checks", R.string.ui_compatibility_checks)
            add("not_queried", R.string.ui_not_queried)
            add("not_reported", R.string.ui_not_reported)
            add("copy", R.string.ui_copy_driver_report)
            add("export_title", R.string.ui_labs_graphics_information)
            lines.add("caveat" to uiStr(R.string.ui_this_page_shows_driver_capabilities_not_features_enabled_by_a_run) +
                uiStr(R.string.ui_compatibility_checks_do_not_guarantee_dxvk_or_vkd3d_support))
            lines.add("vk_ext" to uiStr(R.string.ui_vk_1_s_2_s_ext, "{api}", "{ext}"))
            val folder = File(activity.filesDir, "contents/adrenotools")
            val installed = folder.listFiles().orEmpty()
                .filter { it.isDirectory && File(it, "meta.json").isFile }
                .map { it.name }
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
            (listOf("System") + installed).distinct().forEach { lines.add("installed" to it + "\t" + uiOptionLabel(it)) }
        }
    }
}
