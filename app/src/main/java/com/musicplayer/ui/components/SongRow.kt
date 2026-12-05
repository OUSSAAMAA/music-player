package com.musicplayer.ui.components

import com.musicplayer.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.musicplayer.domain.model.Song
import com.musicplayer.ui.player.formatDuration
import com.musicplayer.ui.theme.FavoriteRed
import com.musicplayer.ui.theme.Purple300
import com.musicplayer.ui.theme.TextSecondary

/** A song in a list: art, title/artist, duration, heart. Highlights the currently playing song. */
@Composable
fun SongRow(
    song: Song,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    isSelected: Boolean = false,
    isSelectionMode: Boolean = false,
) {
    val artist = song.displayArtist()
    val rowBg by animateColorAsState(
        targetValue = when {
            isSelected -> Purple300.copy(alpha = 0.14f)
            isCurrent -> Purple300.copy(alpha = 0.06f)
            else -> Color.Transparent
        },
        label = "row_bg",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(52.dp)) {
            AlbumArt(uri = song.albumArtUri, modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(10.dp))
            when {
                isSelected -> Overlay { Icon(Icons.Default.CheckCircle, null, tint = Purple300, modifier = Modifier.size(28.dp)) }
                isCurrent -> Overlay { PlayingBars(animate = isPlaying) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected || isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isSelected || isCurrent) Purple300 else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    append(artist)
                    if (song.duration > 0) append("  ·  ").append(formatDuration(song.duration))
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isSelectionMode) {
            HeartButton(isFavorite = isFavorite, onClick = onToggleFavorite)
        } else {
            Spacer(Modifier.width(12.dp))
        }
    }
}

@Composable
private fun Overlay(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.5f)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Heart toggle with a little pop animation. */
@Composable
fun HeartButton(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    inactiveTint: Color = TextSecondary,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        AnimatedContent(
            targetState = isFavorite,
            transitionSpec = {
                scaleIn(spring(dampingRatio = 0.4f, stiffness = 600f), initialScale = 0.5f) togetherWith
                    scaleOut(tween(90))
            },
            label = "heart",
        ) { fav ->
            Icon(
                imageVector = if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = stringResource(if (fav) R.string.remove_from_favorites else R.string.add_to_favorites),
                tint = if (fav) FavoriteRed else inactiveTint,
                modifier = Modifier.size(size),
            )
        }
    }
}

/** Three bouncing equalizer bars; frozen when paused. */
@Composable
fun PlayingBars(animate: Boolean, modifier: Modifier = Modifier, color: Color = Purple300) {
    val transition = rememberInfiniteTransition(label = "bars")
    val heights = listOf(0, 180, 360).map { offset ->
        transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420, delayMillis = offset),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bar",
        )
    }
    Row(
        modifier = modifier.size(20.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        heights.forEach { h ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(if (animate) h.value else 0.4f)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
            )
        }
    }
}

/** "N songs" + Play / Shuffle buttons shown above song lists. */
@Composable
fun PlayShuffleHeader(
    songCount: Int,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = songCountText(songCount),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = onShuffle,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            border = BorderStroke(1.dp, Purple300.copy(alpha = 0.5f)),
        ) {
            Icon(Icons.Default.Shuffle, null, tint = Purple300, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.shuffle), color = Purple300)
        }
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = onPlayAll,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Purple300, contentColor = Color(0xFF1A0040)),
        ) {
            Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.play), fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Centered icon + title + hint, for empty lists. */
@Composable
fun EmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Purple300.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = Purple300, modifier = Modifier.size(40.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White)
            if (hint != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            if (action != null) {
                Spacer(Modifier.height(18.dp))
                action()
            }
        }
    }
}
