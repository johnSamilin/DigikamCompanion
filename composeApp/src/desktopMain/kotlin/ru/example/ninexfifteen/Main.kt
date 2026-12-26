package ru.example.ninexfifteen

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.awt.Dimension
import java.io.File
import java.util.prefs.Preferences
import javax.swing.JFileChooser

fun main() = application {
    val state = rememberWindowState(width = 1080.dp, height = 720.dp)
    Window(onCloseRequest = ::exitApplication, state = state, title = "9x15") {
        val platform = remember(window) {
            window.minimumSize = Dimension(520, 480)
            DesktopPlatform(window)
        }
        CompositionLocalProvider(LocalDensity provides desktopDensity(), LocalEmulatedTouch provides isLinux) {
            PhotoLibraryApp(platform)
        }
    }
}

private class DesktopPlatform(private val owner: java.awt.Window) : LibraryPlatform {
    private val preferences = Preferences.userRoot().node("ru/example/ninexfifteen")

    override var savedFolder: String?
        get() = preferences.get("libraryFolder", null)
        set(value) { if (value == null) preferences.remove("libraryFolder") else preferences.put("libraryFolder", value) }

    override var savedFilters: Filters
        get() = Filters(
            preferences.get("tagFilters", "").split(',').mapNotNull(String::toLongOrNull).toSet(),
            preferences.get("albumFilters", "").split(',').mapNotNull(String::toLongOrNull).toSet(),
            preferences.get("fromDate", ""), preferences.get("toDate", ""),
        )
        set(value) {
            preferences.put("tagFilters", value.tags.joinToString(","))
            preferences.put("albumFilters", value.albums.joinToString(","))
            preferences.put("fromDate", value.from)
            preferences.put("toDate", value.to)
        }

    // AWT repaints synchronously when disabling the owner. Leave Compose's input dispatch first.
    override suspend fun chooseFolder(title: String, initial: String?): String? = withContext(Dispatchers.Swing) {
        if (isLinux) {
            owner.isEnabled = false
            return@withContext try {
                chooseLinuxFolder(title, initial)
            } finally {
                owner.isEnabled = true
                owner.toFront()
            }
        }
        val chooser = JFileChooser(initial?.let(::File)).apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.absolutePath else null
    }

    override suspend fun open(location: String): DesktopLibrary = withContext(Dispatchers.IO) {
        DesktopLibrary.open(File(location))
    }
}

private suspend fun chooseLinuxFolder(title: String, initial: String?): String? = runInterruptible(Dispatchers.IO) {
    val command = mutableListOf("zenity", "--file-selection", "--directory", "--modal", "--title=$title")
    initial?.let(::File)?.takeIf(File::isDirectory)?.let { command.add("--filename=${it.absolutePath.trimEnd('/')}/") }
    val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    try {
        when (process.waitFor()) {
            0 -> process.inputStream.bufferedReader().use { it.readText().removeSuffix("\n") }
                .takeIf { it.isNotEmpty() && File(it).isDirectory }
            1 -> null
            else -> error("The system folder picker could not be opened.")
        }
    } finally {
        process.inputStream.close()
        process.destroyForcibly()
    }
}
