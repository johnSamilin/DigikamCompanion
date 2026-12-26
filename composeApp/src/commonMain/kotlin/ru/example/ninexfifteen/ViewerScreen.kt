package ru.example.ninexfifteen

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

@Composable
internal fun ViewerScreen(
    photo: Photo,
    position: Int,
    total: Int,
    repository: LibraryRepository,
    tags: List<Tag>,
    assignments: Set<Long>,
    pendingTag: Long?,
    error: String?,
    onBack: () -> Unit,
    onMove: (Int) -> Unit,
    onShare: () -> Unit,
    onReadTags: (Set<Long>) -> Unit,
    onTag: (Long, Boolean) -> Unit,
) {
    var zoom by remember(photo) { mutableFloatStateOf(1f) }
    var pan by remember(photo) { mutableStateOf(Offset.Zero) }
    var full by remember { mutableStateOf(false) }
    var readable by remember(repository, photo) { mutableStateOf<PhotoTagSelection?>(null) }
    var readError by remember(repository, photo) { mutableStateOf<String?>(null) }
    val movePhoto by rememberUpdatedState(onMove)
    val swipeToBrowse = LocalEmulatedTouch.current && zoom == 1f
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(repository, photo, pendingTag) {
        if (pendingTag != null) return@LaunchedEffect
        try {
            val stored = repository.loadPhotoTags(photo)
            onReadTags(stored.assignedIds)
            readable = stored
            readError = null
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            readable = null
            readError = failure.message ?: "Could not load photo tags."
        }
    }

    Column(Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionLeft -> onMove(-1)
            Key.DirectionRight -> onMove(1)
            Key.Escape -> if (full) full = false else onBack()
            else -> return@onPreviewKeyEvent false
        }
        true
    }.focusable()) {
        ScreenHeader(photo.relativePath.substringAfterLast('/') + "  ·  ${position + 1} / $total") {
            PunkButton("Back", onClick = onBack)
            PunkButton("Share", primary = true, onClick = onShare)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxWidth < 630.dp
            val photoPane: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier.background(Ink).clipToBounds().pointerInput(photo, swipeToBrowse) {
                    if (swipeToBrowse) {
                        var distance = 0f
                        val threshold = 64.dp.toPx()
                        detectHorizontalDragGestures(
                            onDragStart = { distance = 0f },
                            onDragEnd = {
                                if (distance <= -threshold) movePhoto(1)
                                if (distance >= threshold) movePhoto(-1)
                            },
                        ) { _, delta -> distance += delta }
                    } else {
                        detectTransformGestures { _, delta, factor, _ ->
                            zoom = (zoom * factor).coerceIn(1f, 4f)
                            val x = size.width * (zoom - 1f) / 2f
                            val y = size.height * (zoom - 1f) / 2f
                            pan = Offset((pan.x + delta.x).coerceIn(-x, x), (pan.y + delta.y).coerceIn(-y, y))
                        }
                    }
                }) {
                    LibraryImage(repository, photo, large = true, modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    }, scale = ContentScale.Fit)
                    Row(Modifier.fillMaxWidth().align(Alignment.Center).padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        PunkButton("‹ Previous", enabled = position > 0) { onMove(-1) }
                        PunkButton("Next ›", enabled = position + 1 < total) { onMove(1) }
                    }
                }
            }
            val tagPane: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier.background(Panel).padding(10.dp)) {
                    val rows = remember(tags) { tagRows(tags) }
                    Text("Photo tags", fontWeight = FontWeight.Black)
                    Text("Changes save immediately. Concurrent Syncthing edits can conflict.")
                    val status = error ?: readError ?: when {
                        pendingTag != null -> "Saving tag…"
                        readable == null -> "Loading tags…"
                        readable?.writable == false -> "This catalog is read-only."
                        rows.isEmpty() -> "No tags in this catalog."
                        else -> null
                    }
                    if (status != null) Text(status, color = if (error != null || readError != null) Brick else Ink)
                    val listState = rememberLazyListState()
                    LazyColumn(Modifier.scrollWithEmulatedTouch(listState), state = listState) {
                        items(rows, key = TreeRow::id) { row ->
                            TreeCheckbox(row, row.id in assignments, enabled = readable?.writable == true && pendingTag == null) {
                                onTag(row.id, it)
                            }
                        }
                    }
                }
            }
            if (full) {
                photoPane(Modifier.fillMaxSize())
            } else if (compact) {
                val panelHeight = maxHeight * .43f
                Column(Modifier.fillMaxSize()) {
                    photoPane(Modifier.weight(1f).fillMaxWidth())
                    tagPane(Modifier.fillMaxWidth().heightIn(max = panelHeight))
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    photoPane(Modifier.weight(1f).fillMaxSize())
                    tagPane(Modifier.width(235.dp).fillMaxSize())
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${(zoom * 100).roundToInt()}%", Modifier.weight(1f))
            PunkButton("−", enabled = zoom > 1f) { zoom = (zoom - .5f).coerceAtLeast(1f); pan = Offset.Zero }
            PunkButton("Fit") { zoom = 1f; pan = Offset.Zero }
            PunkButton("+", enabled = zoom < 4f) { zoom = (zoom + .5f).coerceAtMost(4f) }
            PunkButton(if (full) "Show tags" else "Full view") { full = !full; pan = Offset.Zero }
        }
    }
}
