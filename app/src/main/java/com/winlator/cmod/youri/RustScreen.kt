package com.winlator.cmod.youri

import android.app.Activity
import android.app.NativeActivity
import android.content.Intent
import android.os.Process
import androidx.compose.ui.graphics.toArgb
import com.winlator.cmod.R
import com.winlator.cmod.core.ActionsUpdates
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.winlatorColorScheme
import com.winlator.cmod.ui.uiStr
import java.io.File

/** The screens written in Rust (app/src/main/rust/youri-ui), shown in a process of their own. */
class RustScreen : NativeActivity() {
    override fun onDestroy() {
        super.onDestroy()
        // the screen library can be set up only once in a process
        Process.killProcess(Process.myPid())
    }

    companion object {
        /** Hands the texts and the colours of the theme to the Rust side and opens the About screen. */
        @JvmStatic
        fun openAbout(activity: Activity) {
            UiStrings.install(activity)
            val colors = winlatorColorScheme(WinlatorThemeManager.currentTheme(activity))
            val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
            val build = ActionsUpdates.installedBuild(activity)
            val lines = listOf(
                "version" to uiStr(R.string.version) + " " + version,
                "build" to (build?.let { "Build #" + it.number + " \u00b7 " + it.sha.take(7) } ?: ""),
                "report" to uiStr(R.string.app_info_report_issue),
                "developed" to uiStr(R.string.app_info_developed_by),
                "credits" to uiStr(R.string.credits_and_third_party_apps),
                "music" to uiStr(R.string.ui_big_picture_mode_music_by),
                "close" to uiStr(R.string.app_info_close),
            ) + listOf(
                "primary" to colors.primary,
                "surface" to colors.surface,
                "surfaceVariant" to colors.surfaceVariant,
                "onSurface" to colors.onSurface,
                "onSurfaceVariant" to colors.onSurfaceVariant,
                "outline" to colors.outline,
                "outlineVariant" to colors.outlineVariant,
            ).map { (name, color) -> name to "%08x".format(color.toArgb()) }
            File(activity.filesDir, "rust-screen.txt")
                .writeText(lines.joinToString("\n") { (key, value) -> "$key=$value" })
            activity.startActivity(Intent(activity, RustScreen::class.java))
        }
    }
}
