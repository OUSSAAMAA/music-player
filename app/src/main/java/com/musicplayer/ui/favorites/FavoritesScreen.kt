package com.musicplayer.ui.favorites

import com.musicplayer.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicplayer.domain.model.Song
import com.musicplayer.ui.components.EmptyState
import com.musicplayer.ui.components.PlayShuffleHeader
import com.musicplayer.ui.components.SongRow
import com.musicplayer.ui.theme.FavoriteRed
import com.musicplayer.ui.theme.Purple300
import com.musicplayer.ui.theme.Purple900
import com.musicplayer.ui.theme.TextSecondary

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoritesScreen(
    onSongClick: (song: Song, queue: List<Song>) -> Unit,
    onShuffleAll: (queue: List<Song>) -> Unit,
    currentSongId: Long?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    viewModel: FavoritesViewModel = hiltViewModel(),
) {
    val songs by viewModel.songs.collectAsStateWithLifecycle()
    val list = songs

    Column(modifier.fillMaxSize()) {
        // Hero header
        Box(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(FavoriteRed.copy(alpha = 0.22f), Purple900.copy(alpha = 0.25f), Color.Transparent)
                    )
                )
                .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(FavoriteRed, Purple300))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Favorite, null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        stringResource(R.string.tab_favorites),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        stringResource(R.string.favorites_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }

        when {
            list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Purple300)
            }
            list.isEmpty() -> EmptyState(
                icon = Icons.Default.Favorite,
                title = stringResource(R.string.favorites_empty_title),
                hint = stringResource(R.string.favorites_empty_hint),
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
                        isFavorite = true,
                        onToggleFavorite = { viewModel.toggleFavorite(song) },
                        isCurrent = song.id == currentSongId,
                        isPlaying = isPlaying,
                        modifier = Modifier
                            .animateItem()
                            .clickable { onSongClick(song, list) },
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}
