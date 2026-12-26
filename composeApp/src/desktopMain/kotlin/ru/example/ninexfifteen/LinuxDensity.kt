package ru.example.ninexfifteen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import java.awt.Toolkit
import java.beans.PropertyChangeListener
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SCALED_DPI = "gnome.Xft/DPI"
private const val UNSCALED_DPI = "gnome.Gdk/UnscaledDPI"

internal val isLinux: Boolean get() = System.getProperty("os.name") == "Linux"

@Composable
internal fun desktopDensity(): Density {
    val native = LocalDensity.current
    if (!isLinux) return native

    val toolkit = remember { Toolkit.getDefaultToolkit() }
    var scaledDpi by remember { mutableStateOf(toolkit.xsettingDpi(SCALED_DPI)) }
    var unscaledDpi by remember { mutableStateOf(toolkit.xsettingDpi(UNSCALED_DPI)) }
    var resourceDpi by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(toolkit) {
        val listener = PropertyChangeListener {
            scaledDpi = toolkit.xsettingDpi(SCALED_DPI)
            unscaledDpi = toolkit.xsettingDpi(UNSCALED_DPI)
        }
        toolkit.addPropertyChangeListener(SCALED_DPI, listener)
        toolkit.addPropertyChangeListener(UNSCALED_DPI, listener)
        onDispose {
            toolkit.removePropertyChangeListener(SCALED_DPI, listener)
            toolkit.removePropertyChangeListener(UNSCALED_DPI, listener)
        }
    }
    LaunchedEffect(scaledDpi == null) {
        if (scaledDpi == null) resourceDpi = withContext(Dispatchers.IO) { readXresourcesDpi() }
    }
    return linuxDensity(native, scaledDpi ?: resourceDpi, unscaledDpi)
}

internal fun linuxDensity(native: Density, scaledDpi: Float?, unscaledDpi: Float? = null): Density {
    if (scaledDpi == null || !scaledDpi.isFinite() || scaledDpi <= 0) return native
    val textScale = unscaledDpi?.takeIf { it.isFinite() && it > 0 }?.div(96f) ?: 1f
    return Density(maxOf(native.density, scaledDpi / (96f * textScale)), native.fontScale * textScale)
}

internal fun parseXdpi(resources: String): Float? = resources.lineSequence()
    .firstOrNull { it.substringBefore(':').trim() == "Xft.dpi" }
    ?.substringAfter(':')?.trim()?.toFloatOrNull()

private fun Toolkit.xsettingDpi(key: String): Float? = (getDesktopProperty(key) as? Number)
    ?.toFloat()?.div(1024f)?.takeIf { it > 0 }

private fun readXresourcesDpi(): Float? = runCatching {
    val process = ProcessBuilder("xrdb", "-query").redirectError(ProcessBuilder.Redirect.DISCARD).start()
    try {
        if (!process.waitFor(1, TimeUnit.SECONDS) || process.exitValue() != 0) return null
        process.inputStream.bufferedReader().use { parseXdpi(it.readText()) }
    } finally {
        process.destroyForcibly()
    }
}.getOrNull()
