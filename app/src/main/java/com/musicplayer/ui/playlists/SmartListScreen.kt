package com.musicplayer.ui.playlists

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicplayer.R
import com.musicplayer.data.SmartList
import com.musicplayer.domain.model.Song
import com.musicplayer.ui.components.EmptyState
import com.musicplayer.ui.components.PlayShuffleHeader
import com.musicplayer.ui.components.SongRow
import com.musicplayer.ui.theme.NightBlack
import com.musicplayer.ui.theme.Purple300

@get:StringRes
val SmartList.title: Int
    get() = when (this) {
        SmartList.RECENTLY_ADDED -> R.string.smart_recently_added
        SmartList.MOST_PLAYED -> R.string.smart_most_played
        SmartList.RECENTLY_PLAYED -> R.string.smart_recently_played
    }

@get:StringRes
private val SmartList.emptyHint: Int
    get() = when (this) {
        SmartList.RECENTLY_ADDED -> R.string.smart_empty_added
        SmartList.MOST_PLAYED, SmartList.RECENTLY_PLAYED -> R.string.smart_empty_played
    }

val SmartList.icon: ImageVector
    get() = when (this) {
        SmartList.RECENTLY_ADDED -> Icons.Default.NewReleases
        SmartList.MOST_PLAYED -> Icons.Default.Whatshot
        SmartList.RECENTLY_PLAYED -> Icons.Default.History
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartListScreen(
    onBack: () -> Unit,
    onSongClick: (song: Song, queue: List<Song>) -> Unit,
    onShuffleAll: (List<Song>) -> Unit,
    currentSongId: Long?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    viewModel: SmartListViewModel = hiltViewModel(),
) {
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier,
        containerColor = NightBlack,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = { Text(stringResource(viewModel.list.title), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = NightBlack,
                    titleContentColor = Color.White,
                ),
            )
        },
    ) { padding ->
        val list = songs
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                list == null -> CircularProgressIndicator(color = Purple300, modifier = Modifier.align(Alignment.Center))
                list.isEmpty() -> EmptyState(
                    icon = viewModel.list.icon,
                    title = stringResource(R.string.smart_empty_title),
                    hint = stringResource(viewModel.list.emptyHint),
                )
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "header") {
                        PlayShuffleHeader(
                            songCount = list.size,
                            onPlayAll = { onSongClick(list.first(), list) },
                            onShuffle = { onShuffleAll(list) },
                        )
                    }
                    items(list, key = { it.id }) { song ->
                        SongRow(
                            song = song,
                            isFavorite = song.id in favoriteIds,
                            onToggleFavorite = { viewModel.toggleFavorite(song) },
                            isCurrent = song.id == currentSongId,
                            isPlaying = isPlaying,
                            modifier = Modifier
                                .animateItem()
                                .clickable { onSongClick(song, list) },
                        )
                    }
                }
            }
        }
    }
}
