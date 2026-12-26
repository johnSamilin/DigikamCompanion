package ru.example.ninexfifteen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.AlertDialog
import androidx.compose.material.Divider
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal interface LibraryPlatform {
    var savedFolder: String?
    var savedFilters: Filters
    suspend fun chooseFolder(title: String, initial: String?): String?
    suspend fun open(location: String): LibraryRepository
}

private enum class Screen { Gallery, Filters, Viewer, Settings }

@Composable
internal fun PhotoLibraryApp(platform: LibraryPlatform) {
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(Screen.Gallery) }
    var location by remember { mutableStateOf(platform.savedFolder) }
    var reload by remember { mutableStateOf(0) }
    var repository by remember { mutableStateOf<LibraryRepository?>(null) }
    var library by remember { mutableStateOf<Library?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var filters by remember { mutableStateOf(platform.savedFilters) }
    var startWithDates by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var session by remember { mutableStateOf(emptyList<Photo>()) }
    var viewerIndex by remember { mutableStateOf(0) }
    var pending by remember { mutableStateOf(emptyMap<Long, Long>()) }
    var writeErrors by remember { mutableStateOf(emptyMap<Long, String>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var sharing by remember { mutableStateOf(emptyList<Photo>()) }
    var choosingFolder by remember { mutableStateOf(false) }

    LaunchedEffect(location, reload) {
        library = null
        repository = null
        loadError = null
        val folder = location ?: return@LaunchedEffect
        try {
            val opened = platform.open(folder)
            library = opened.load()
            repository = opened
            platform.savedFolder = folder
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            loadError = error.message ?: "Could not open the library."
        }
    }

    suspend fun chooseFolder(title: String): String? {
        if (choosingFolder) return null
        choosingFolder = true
        return try {
            platform.chooseFolder(title, location)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            message = error.message ?: "Could not open the folder picker."
            null
        } finally {
            choosingFolder = false
        }
    }

    fun chooseLibrary() {
        scope.launch {
            val chosen = chooseFolder("Open a digiKam library") ?: return@launch
            if (chosen != location) {
                filters = Filters()
                platform.savedFilters = filters
            }
            location = chosen
            reload++
            screen = Screen.Gallery
            selecting = false
            selected = emptySet()
            session = emptyList()
            writeErrors = emptyMap()
            message = null
        }
    }

    MaterialTheme(colors = lightColors(primary = Ink, secondary = Acid, background = Paper, surface = Paper)) {
        androidx.compose.material.Surface(modifier = Modifier.fillMaxSize(), color = Paper) {
            val loaded = library
            val repo = repository
            if (loaded == null || repo == null) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("9×15", fontSize = 32.sp, fontWeight = FontWeight.Black)
                        Text(loadError ?: if (location == null) "Choose a folder containing digikam4.db and your photos." else "Loading library…")
                        if (location == null || loadError != null) {
                            PunkButton("Choose folder", primary = true, enabled = !choosingFolder, onClick = ::chooseLibrary)
                        }
                    }
                }
                return@Surface
            }
            val filtered = filters != Filters()
            val tagAssignments = if (filters.tags.isEmpty()) emptyMap() else loaded.assignments
            val visible = remember(loaded.photos, filters, tagAssignments) {
                if (!filtered) loaded.photos else loaded.photos.filter { filters.matches(it, tagAssignments[it.id].orEmpty()) }
            }
            val gridState = key(repo, filters) { rememberLazyGridState() }
            Column(Modifier.fillMaxSize()) {
                when (screen) {
                    Screen.Gallery -> GalleryScreen(
                        location = repo.location,
                        photos = visible,
                        gridState = gridState,
                        repository = repo,
                        selecting = selecting,
                        selected = selected,
                        filtered = filtered,
                        onFilters = { dates -> startWithDates = dates; screen = Screen.Filters },
                        onSettings = { screen = Screen.Settings },
                        onReset = { filters = Filters(); platform.savedFilters = filters; selected = emptySet() },
                        onSelect = { selecting = !selecting; selected = emptySet() },
                        onSelectAll = { selected = visible.mapTo(mutableSetOf(), Photo::id) },
                        onClear = { selected = emptySet() },
                        onPhoto = { photo ->
                            if (selecting) {
                                selected = if (photo.id in selected) selected - photo.id else selected + photo.id
                            } else {
                                session = visible
                                viewerIndex = visible.indexOf(photo)
                                screen = Screen.Viewer
                            }
                        },
                        onCopy = {
                            val ids = selected
                            scope.launch {
                                val target = chooseFolder("Choose copy destination") ?: return@launch
                                message = try {
                                    val result = repo.copy(visible.filter { it.id in ids }, target)
                                    "Copied ${result.copied}; skipped ${result.skipped}."
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    error.message ?: "Could not copy the selected photos."
                                }
                            }
                        },
                        onShare = { sharing = visible.filter { it.id in selected } },
                    )
                    Screen.Filters -> FilterScreen(loaded, filters, startWithDates, { screen = Screen.Gallery }) { next ->
                        filters = next
                        platform.savedFilters = next
                        selected = emptySet()
                        screen = Screen.Gallery
                    }
                    Screen.Viewer -> {
                        val photo = session[viewerIndex]
                        ViewerScreen(
                            photo = photo,
                            position = viewerIndex,
                            total = session.size,
                            repository = repo,
                            tags = loaded.tags,
                            pendingTag = pending[photo.id],
                            error = writeErrors[photo.id],
                            onBack = { screen = Screen.Gallery },
                            onMove = { delta -> viewerIndex = (viewerIndex + delta).coerceIn(session.indices) },
                            onShare = { sharing = listOf(photo) },
                            onReadTags = { stored ->
                                val current = library
                                if (repository === repo && current != null && photo.id !in pending) {
                                    library = current.copy(assignments = current.assignments + (photo.id to stored))
                                }
                            },
                            onTag = { tag, assigned ->
                                if (photo.id !in pending) {
                                    pending = pending + (photo.id to tag)
                                    writeErrors = writeErrors - photo.id
                                    scope.launch {
                                        try {
                                            repo.setPhotoTag(photo, tag, assigned)
                                            val current = library
                                            if (repository === repo && current != null) {
                                                val old = current.assignments[photo.id].orEmpty()
                                                val next = if (assigned) old + tag else old - tag
                                                library = current.copy(assignments = current.assignments + (photo.id to next))
                                            }
                                        } catch (error: CancellationException) {
                                            throw error
                                        } catch (error: Exception) {
                                            if (repository === repo) {
                                                writeErrors = writeErrors + (photo.id to (error.message ?: "Could not save the tag."))
                                            }
                                        } finally {
                                            pending = pending - photo.id
                                        }
                                    }
                                }
                            },
                            assignments = loaded.assignments[photo.id].orEmpty(),
                        )
                    }
                    Screen.Settings -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PunkButton("Back") { screen = Screen.Gallery }
                        Text("Library settings", fontSize = 24.sp, fontWeight = FontWeight.Black)
                        Text(repo.location)
                        Text("${loaded.photos.size} photos · ${loaded.albums.size} albums · ${loaded.tags.size} tags")
                        Text("Browsing reads the catalog. Viewer checkboxes save photo tags. Ubuntu does not scan for new files.")
                        PunkButton("Change folder", enabled = pending.isEmpty() && !choosingFolder, primary = true, onClick = ::chooseLibrary)
                    }
                }
            }
            if (sharing.isNotEmpty()) {
                AlertDialog(onDismissRequest = { sharing = emptyList() }, title = { Text("Share photos") },
                    text = { Text("Open the folders containing the selected photos to share them from your file manager.") },
                    dismissButton = { PunkButton("Cancel") { sharing = emptyList() } },
                    confirmButton = {
                        PunkButton("Open folders", primary = true) {
                            val photos = sharing
                            sharing = emptyList()
                            scope.launch {
                                try {
                                    repo.showContainingFolders(photos)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    message = error.message ?: "Could not open the photo folders."
                                }
                            }
                        }
                    })
            }
        }
        message?.let { text ->
            AlertDialog(onDismissRequest = { message = null }, text = { Text(text) },
                confirmButton = { PunkButton("OK") { message = null } })
        }
    }
}

@Composable
internal fun ScreenHeader(title: String, controls: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 8.dp), fontSize = 21.sp, fontWeight = FontWeight.Black)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { controls() }
    }
    Divider(color = Ink, thickness = 2.dp)
}
