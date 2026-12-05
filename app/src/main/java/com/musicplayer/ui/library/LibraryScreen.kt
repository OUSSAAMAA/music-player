package com.musicplayer.ui.library

import androidx.compose.material.icons.filled.Language
import com.musicplayer.ui.components.defaultPlaylistName
import com.musicplayer.ui.components.songCountText
import com.musicplayer.R
import androidx.compose.ui.res.stringResource
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicplayer.data.Playlist
import com.musicplayer.domain.model.Song
import com.musicplayer.ui.components.EmptyState
import com.musicplayer.ui.components.PlayShuffleHeader
import com.musicplayer.ui.components.SongRow
import com.musicplayer.ui.playlists.PlaylistsViewModel
import com.musicplayer.ui.theme.NightBlack
import com.musicplayer.ui.theme.NightCard
import com.musicplayer.ui.theme.Purple300
import com.musicplayer.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    onSongClick: (song: Song, queue: List<Song>) -> Unit,
    onShuffleAll: (queue: List<Song>) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    currentSongId: Long?,
    isPlaying: Boolean,
    viewModel: LibraryViewModel,
    modifier: Modifier = Modifier,
    playlistsViewModel: PlaylistsViewModel = hiltViewModel(),
) {
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val isSelectionMode by viewModel.isSelectionMode.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val playlists by playlistsViewModel.playlists.collectAsStateWithLifecycle()

    var searchActive by rememberSaveable { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.onSystemDeleteConfirmed()
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is LibraryEvent.RequestSystemDelete ->
                    deleteLauncher.launch(IntentSenderRequest.Builder(event.intentSender).build())
            }
        }
    }

    LaunchedEffect(searchActive) {
        if (searchActive) searchFocusRequester.requestFocus()
    }

    // Back exits selection / search before leaving the screen.
    BackHandler(enabled = isSelectionMode) { viewModel.clearSelection() }
    BackHandler(enabled = searchActive && !isSelectionMode) {
        searchActive = false
        viewModel.setSearchQuery("")
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0),
            navigationIcon = {
                when {
                    isSelectionMode -> IconButton(onClick = viewModel::clearSelection) {
                        Icon(Icons.Default.Close, stringResource(R.string.cancel_selection))
                    }
                    searchActive -> IconButton(onClick = {
                        searchActive = false
                        viewModel.setSearchQuery("")
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_search), tint = Color.White)
                    }
                }
            },
            title = {
                when {
                    isSelectionMode -> Text(stringResource(R.string.n_selected, selectedIds.size.toString()), fontWeight = FontWeight.SemiBold)
                    searchActive -> TextField(
                        value = searchQuery,
                        onValueChange = viewModel::setSearchQuery,
                        placeholder = { Text(stringResource(R.string.search_hint), color = TextSecondary) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = Purple300,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester),
                    )
                    else -> Text(
                        stringResource(R.string.tab_library),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            actions = {
                when {
                    isSelectionMode -> {
                        IconButton(onClick = viewModel::selectAll) {
                            Icon(Icons.Default.SelectAll, stringResource(R.string.select_all))
                        }
                        IconButton(onClick = viewModel::addSelectedToFavorites) {
                            Icon(Icons.Default.FavoriteBorder, stringResource(R.string.add_to_favorites))
                        }
                        IconButton(onClick = { showAddToPlaylist = true }) {
                            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, stringResource(R.string.add_to_playlist))
                        }
                        IconButton(onClick = viewModel::requestDelete) {
                            Icon(Icons.Default.Delete, stringResource(R.string.delete), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    searchActive -> if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                            Icon(Icons.Default.Close, stringResource(R.string.clear_search), tint = Color.White)
                        }
                    }
                    else -> {
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Default.Language, stringResource(R.string.language), tint = Color.White)
                        }
                        IconButton(onClick = { searchActive = true }) {
                            Icon(Icons.Default.Search, stringResource(R.string.search), tint = Color.White)
                        }
                        Box {
                            IconButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.sort), tint = Color.White)
                            }
                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                            ) {
                                Text(
                                    stringResource(R.string.sort_by),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                                for (order in SortOrder.entries) {
                                    DropdownMenuItem(
                                        text = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    stringResource(order.label),
                                                    color = if (sortOrder == order) Purple300 else Color.White,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (sortOrder == order) {
                                                    Icon(Icons.Default.Check, null, tint = Purple300, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        },
                                        onClick = {
                                            viewModel.setSortOrder(order)
                                            showSortMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (isSelectionMode) NightCard else NightBlack,
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White,
            ),
        )

        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Purple300)
            }
            songs.isEmpty() && searchQuery.isBlank() -> EmptyState(
                icon = Icons.Default.LibraryMusic,
                title = stringResource(R.string.library_empty_title),
                hint = stringResource(R.string.library_empty_hint),
                action = {
                    TextButton(onClick = onOpenDownloads) {
                        Text(stringResource(R.string.download_from_youtube), color = Purple300, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
            songs.isEmpty() -> EmptyState(
                icon = Icons.Default.SearchOff,
                title = stringResource(R.string.no_results),
                hint = stringResource(R.string.no_results_hint, searchQuery),
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (!isSelectionMode) {
                    item(key = "header") {
                        PlayShuffleHeader(
                            songCount = songs.size,
                            onPlayAll = { onSongClick(songs.first(), songs) },
                            onShuffle = { onShuffleAll(songs) },
                        )
                    }
                }
                items(songs, key = { it.id }) { song ->
                    SongRow(
                        song = song,
                        isFavorite = song.id in favoriteIds,
                        onToggleFavorite = { viewModel.toggleFavorite(song) },
                        isCurrent = song.id == currentSongId,
                        isPlaying = isPlaying,
                        isSelected = song.id in selectedIds,
                        isSelectionMode = isSelectionMode,
                        modifier = Modifier
                            .animateItem()
                            .combinedClickable(
                                onClick = {
                                    if (isSelectionMode) viewModel.toggleSelection(song.id)
                                    else onSongClick(song, songs)
                                },
                                onLongClick = { viewModel.toggleSelection(song.id) },
                            ),
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    val newPlaylistName = defaultPlaylistName()
    if (showAddToPlaylist) {
        AddToPlaylistSheet(
            playlists = playlists,
            onCreateNew = { playlistsViewModel.createPlaylist(defaultName = newPlaylistName) },
            onSelect = { playlist ->
                viewModel.addSelectedToPlaylist(playlist.id)
                showAddToPlaylist = false
            },
            onDismiss = { showAddToPlaylist = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddToPlaylistSheet(
    playlists: List<Playlist>,
    onCreateNew: () -> Unit,
    onSelect: (Playlist) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NightCard,
    ) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.add_to_playlist),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.07f))
            TextButton(
                onClick = onCreateNew,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null, tint = Purple300)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.new_playlist), color = Purple300, modifier = Modifier.weight(1f))
            }
            if (playlists.isNotEmpty()) {
                HorizontalDivider(color = Color.White.copy(alpha = 0.07f), modifier = Modifier.padding(horizontal = 16.dp))
                playlists.forEach { playlist ->
                    TextButton(
                        onClick = { onSelect(playlist) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                            Text(playlist.name, color = Color.White)
                            Text(songCountText(playlist.songCount), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }
            }
        }
    }
}
