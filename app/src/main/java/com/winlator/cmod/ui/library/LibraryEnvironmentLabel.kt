package com.winlator.cmod.ui.library

import android.content.Context
import androidx.compose.runtime.Composable
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.WineInfo

// Reuse shortcut metadata from the loader; do not reopen and decode every shortcut again.
internal fun resolveLibraryEnvironmentLabels(context: Context, items: List<LibraryItem>): List<LibraryItem> =
    items.map { it.copy(containerName = "Winedroid · ${it.renderer ?: "Vulkan"}") }

@Composable internal fun libraryEnvironmentLabel(item: LibraryItem): String = item.containerName
