package ru.example.ninexfifteen

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.DragScope
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.draggable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

// AWT exposes touchscreen drags as primary mouse drags, which Compose's scrollable ignores.
internal val LocalEmulatedTouch = staticCompositionLocalOf { false }

@Composable
internal fun Modifier.scrollWithEmulatedTouch(state: ScrollableState): Modifier {
    if (!LocalEmulatedTouch.current) return this
    val dragState = remember(state) { ScrollDragState(state) }
    val fling = ScrollableDefaults.flingBehavior()
    return draggable(
        state = dragState,
        orientation = Orientation.Vertical,
        reverseDirection = true,
        onDragStopped = { velocity -> state.scroll { with(fling) { performFling(velocity) } } },
    )
}

private class ScrollDragState(private val state: ScrollableState) : DraggableState {
    override suspend fun drag(dragPriority: MutatePriority, block: suspend DragScope.() -> Unit) {
        state.scroll(dragPriority) {
            block(object : DragScope {
                override fun dragBy(pixels: Float) {
                    scrollBy(pixels)
                }
            })
        }
    }

    override fun dispatchRawDelta(delta: Float) {
        state.dispatchRawDelta(delta)
    }
}
