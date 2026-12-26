package ru.example.ninexfifteen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Checkbox
import androidx.compose.material.CheckboxDefaults
import androidx.compose.material.OutlinedTextField
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

internal val Ink = Color(0xFF1A1A1A)
internal val Paper = Color.White
internal val Acid = Color(0xFF00FF00)
internal val Panel = Color(0xFFF1F1E9)
internal val Brick = Color(0xFFB44A35)

@Composable
internal fun PunkButton(text: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, enabled = enabled, shape = RectangleShape, border = BorderStroke(1.dp, Ink), elevation = null,
        colors = ButtonDefaults.buttonColors(backgroundColor = if (primary) Acid else Paper, contentColor = Ink)) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun GalleryScreen(
    location: String,
    photos: List<Photo>,
    gridState: LazyGridState,
    repository: LibraryRepository,
    selecting: Boolean,
    selected: Set<Long>,
    filtered: Boolean,
    onFilters: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onReset: () -> Unit,
    onSelect: () -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onPhoto: (Photo) -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    ScreenHeader("9×15  ·  ${photos.size} photos") {
        PunkButton("Date") { onFilters(true) }
        PunkButton("Filters", primary = true) { onFilters(false) }
        PunkButton("Library", onClick = onSettings)
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(location, Modifier.weight(1f), maxLines = 1)
            if (filtered) PunkButton("Reset filters", onClick = onReset)
            PunkButton(if (selecting) "Done" else "Select", onClick = onSelect)
        }
        if (photos.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(if (filtered) "No photos match these filters." else "There are no photos in this library.")
            }
        } else {
            val groups = remember(photos) { photos.groupBy { it.date?.take(7) ?: "Date unknown" } }
            LazyVerticalGrid(GridCells.Adaptive(128.dp), Modifier.weight(1f).scrollWithEmulatedTouch(gridState),
                state = gridState, contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.forEach { (month, group) ->
                    item(key = month, span = { GridItemSpan(maxLineSpan) }, contentType = "month") {
                        Text("$month  ·  ${group.size} photos", Modifier.background(Panel).padding(6.dp), fontWeight = FontWeight.Bold)
                    }
                    items(group, key = Photo::id, contentType = { "thumbnail" }) { photo ->
                        val checked = photo.id in selected
                        Box(Modifier.aspectRatio(1.1f).background(Panel).clickable { onPhoto(photo) }) {
                            LibraryImage(repository, photo, large = false, modifier = Modifier.fillMaxSize(), scale = ContentScale.Crop)
                            if (selecting) {
                                Text(if (checked) "✓" else "□", Modifier.align(Alignment.TopStart).padding(4.dp)
                                    .background(if (checked) Acid else Paper).border(1.dp, Ink).padding(horizontal = 4.dp))
                                if (checked) Box(Modifier.fillMaxSize().border(3.dp, Acid))
                            }
                        }
                    }
                }
            }
        }
        if (selecting) {
            Row(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selected", Modifier.weight(1f))
                PunkButton("Select all", enabled = photos.isNotEmpty(), onClick = onSelectAll)
                PunkButton("Clear", enabled = selected.isNotEmpty(), onClick = onClear)
                PunkButton("Copy", enabled = selected.isNotEmpty(), onClick = onCopy)
                PunkButton("Share", primary = true, enabled = selected.isNotEmpty(), onClick = onShare)
            }
        }
    }
}

private enum class FilterTab(val label: String) { Tags("Tags"), Albums("Albums"), Dates("Dates") }

@Composable
internal fun FilterScreen(library: Library, current: Filters, dates: Boolean, back: () -> Unit, apply: (Filters) -> Unit) {
    var draft by remember { mutableStateOf(current) }
    var tab by remember { mutableStateOf(if (dates) FilterTab.Dates else FilterTab.Tags) }
    var search by remember(tab) { mutableStateOf("") }
    val dateIsValid = listOf(draft.from, draft.to).all { it.isEmpty() || validDate(it) } &&
        (draft.from.isEmpty() || draft.to.isEmpty() || draft.from <= draft.to)
    val count = remember(library, draft) { library.photos.count { draft.matches(it, library.assignments[it.id].orEmpty()) } }
    ScreenHeader("Filters") {
        PunkButton("Back", onClick = back)
        PunkButton("Clear all") { draft = Filters() }
    }
    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterTab.entries.forEach { category -> PunkButton(category.label, primary = tab == category) { tab = category } }
        }
        if (tab == FilterTab.Dates) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(draft.from, { draft = draft.copy(from = it) }, label = { Text("From (YYYY-MM-DD)") }, singleLine = true)
                OutlinedTextField(draft.to, { draft = draft.copy(to = it) }, label = { Text("To (YYYY-MM-DD)") }, singleLine = true)
                if (!dateIsValid) Text("Enter a valid date range.", color = Brick)
            }
        } else {
            val tags = tab == FilterTab.Tags
            val rows = remember(library, tags) { if (tags) tagRows(library.tags) else albumRows(library.albums) }
            val shown = remember(rows, search) { matchingRows(rows, search.trim()) }
            val checked = if (tags) draft.tags else draft.albums
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Search ${tab.label.lowercase()}") }, singleLine = true)
            val listState = rememberLazyListState()
            LazyColumn(Modifier.weight(1f).fillMaxWidth().scrollWithEmulatedTouch(listState), state = listState) {
                items(shown, key = TreeRow::id) { row ->
                    TreeCheckbox(row, row.id in checked, enabled = true) { add ->
                        val next = if (add) checked + row.branch else checked - row.branch
                        draft = if (tags) draft.copy(tags = next) else draft.copy(albums = next)
                    }
                }
                if (shown.isEmpty()) item { Text("No matches.", Modifier.padding(8.dp)) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("$count matching photos")
            PunkButton("Show results", enabled = dateIsValid, primary = true) { apply(draft) }
        }
    }
}

@Composable
internal fun TreeCheckbox(row: TreeRow, checked: Boolean, enabled: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = (row.depth * 14).dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = onChecked, enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = Ink, checkmarkColor = Acid))
        Text(row.label, Modifier.clickable(enabled) { onChecked(!checked) })
    }
}

@Composable
internal fun LibraryImage(repository: LibraryRepository, photo: Photo, large: Boolean, modifier: Modifier, scale: ContentScale) {
    val tilePixels = if (large) 0f else with(LocalDensity.current) { 150.dp.toPx() }
    val thumbnailSize = when {
        tilePixels <= 192 -> 192
        tilePixels <= 320 -> 320
        else -> 480
    }
    val image by produceState<ImageBitmap?>(null, repository, photo, large, thumbnailSize) {
        value = null
        value = try {
            repository.image(photo, large, thumbnailSize)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }
    val name = photo.relativePath.substringAfterLast('/')
    image?.let { Image(it, contentDescription = name, modifier = modifier, contentScale = scale) }
        ?: Box(modifier, contentAlignment = Alignment.Center) { Text(name, color = Color.Gray, maxLines = 1) }
}

private fun matchingRows(rows: List<TreeRow>, search: String): List<TreeRow> {
    if (search.isEmpty()) return rows
    val matching = rows.filter { it.label.contains(search, ignoreCase = true) }
    val branches = matching.flatMapTo(mutableSetOf(), TreeRow::branch)
    return rows.filter { row -> row.id in branches || matching.any { it.id in row.branch } }
}

private fun validDate(text: String): Boolean {
    if (!text.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return false
    val (year, month, day) = text.split('-').map(String::toInt)
    val maxDay = when (month) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        in 1..12 -> 31
        else -> 0
    }
    return year > 0 && day in 1..maxDay
}
