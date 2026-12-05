package com.musicplayer.ui.player

import com.musicplayer.player.SleepTimerState
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.filled.Bedtime
import com.musicplayer.ui.components.displayArtist
import com.musicplayer.ui.components.capsLetterSpacing
import com.musicplayer.ui.components.ForceLtr
import com.musicplayer.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.musicplayer.ui.components.AlbumArt
import com.musicplayer.ui.components.HeartButton
import com.musicplayer.ui.theme.NightBlack
import com.musicplayer.ui.theme.NightCard
import com.musicplayer.ui.theme.Purple300
import com.musicplayer.ui.theme.TextSecondary

// ─── Full-screen Now Playing sheet ───────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    state: PlayerState,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenQueue: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSetSleepTimer: (Int) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NightBlack,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 14.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .background(Color.White.copy(alpha = 0.18f), CircleShape)
            )
        },
    ) {
        FullPlayerContent(
            state = state,
            onDismiss = onDismiss,
            onTogglePlayPause = onTogglePlayPause,
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            onSeek = onSeek,
            onToggleShuffle = onToggleShuffle,
            onCycleRepeat = onCycleRepeat,
            onOpenQueue = onOpenQueue,
            isFavorite = isFavorite,
            onToggleFavorite = onToggleFavorite,
            onSetSleepTimer = onSetSleepTimer,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullPlayerContent(
    state: PlayerState,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenQueue: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSetSleepTimer: (Int) -> Unit,
) {
    // Vinyl rotation — continues from where it stopped when paused
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(state.isPlaying) {
        if (state.isPlaying) {
            while (true) {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(durationMillis = 20_000, easing = LinearEasing),
                )
            }
        }
    }

    var showSleepTimer by remember { mutableStateOf(false) }
    if (showSleepTimer) {
        SleepTimerSheet(
            state = state.sleepTimer,
            onSet = onSetSleepTimer,
            onDismiss = { showSleepTimer = false },
        )
    }

    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    val sliderProgress = when {
        isDragging -> dragProgress
        state.duration > 0 -> state.currentPosition / state.duration.toFloat()
        else -> 0f
    }
    val displayPosition =
        if (isDragging) (dragProgress * state.duration).toLong() else state.currentPosition

    Box(Modifier.fillMaxWidth()) {
    // Blurred album art behind everything (blur is a no-op before Android 12,
    // the dark gradient keeps it readable either way).
    AlbumArt(
        uri = state.currentSong?.albumArtUri,
        shape = RoundedCornerShape(0.dp),
        modifier = Modifier
            .matchParentSize()
            .blur(60.dp)
            .graphicsLayer { alpha = 0.55f },
    )
    Box(
        Modifier
            .matchParentSize()
            .background(
                Brush.verticalGradient(
                    listOf(NightBlack.copy(alpha = 0.35f), NightBlack.copy(alpha = 0.85f), NightBlack)
                )
            )
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top row — close + label
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.ExpandMore, contentDescription = stringResource(R.string.close), tint = TextSecondary)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.now_playing_header),
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = capsLetterSpacing(2.sp),
                    color = TextSecondary,
                )
                SleepTimerChip(state.sleepTimer, onClick = { showSleepTimer = true })
            }
            IconButton(onClick = { showSleepTimer = true }) {
                Icon(
                    if (state.sleepTimer == SleepTimerState.Off) Icons.Outlined.Bedtime else Icons.Default.Bedtime,
                    contentDescription = stringResource(R.string.sleep_timer),
                    tint = if (state.sleepTimer == SleepTimerState.Off) TextSecondary else Purple300,
                )
            }
            IconButton(onClick = onOpenQueue) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = stringResource(R.string.queue), tint = TextSecondary)
            }
        }

        Spacer(Modifier.height(20.dp))

        // ── Vinyl record ────────────────────────────────────────────────────
        Box(contentAlignment = Alignment.Center) {
            // Glow ring behind the disc
            Box(
                modifier = Modifier
                    .size(304.dp)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Purple300.copy(alpha = 0.28f),
                                Color.Transparent,
                            )
                        ),
                        shape = CircleShape,
                    )
            )
            // Spinning disc
            Box(
                modifier = Modifier
                    .size(272.dp)
                    .graphicsLayer { rotationZ = rotation.value }
                    .clip(CircleShape),
            ) {
                AlbumArt(
                    uri = state.currentSong?.albumArtUri,
                    modifier = Modifier.fillMaxSize(),
                    shape = CircleShape,
                )
                // Vinyl groove overlay
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension / 2f
                    for (i in 1..6) {
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.07f),
                            radius = r * (0.30f + i * 0.09f),
                            center = c,
                            style = Stroke(width = 1.2f),
                        )
                    }
                    // Centre label area
                    drawCircle(Color.Black.copy(alpha = 0.30f), radius = r * 0.18f, center = c)
                    // Centre hole
                    drawCircle(Color(0xFF080810), radius = r * 0.045f, center = c)
                }
            }
        }

        Spacer(Modifier.height(36.dp))

        // ── Song info ───────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = state.currentSong?.title ?: "",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = state.currentSong?.displayArtist().orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            HeartButton(
                isFavorite = isFavorite,
                onClick = onToggleFavorite,
                size = 28.dp,
                inactiveTint = Color.White.copy(alpha = 0.7f),
            )
        }

        Spacer(Modifier.height(28.dp))

        // Seek bar + controls stay left-to-right in Arabic (time runs left → right).
        ForceLtr {
        // ── Seek bar ────────────────────────────────────────────────────────
        Slider(
            value = sliderProgress.coerceIn(0f, 1f),
            onValueChange = { isDragging = true; dragProgress = it },
            onValueChangeFinished = {
                onSeek((dragProgress * state.duration).toLong())
                isDragging = false
            },
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Purple300,
                inactiveTrackColor = Color.White.copy(alpha = 0.15f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatDuration(displayPosition), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(formatDuration(state.duration),  style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }

        Spacer(Modifier.height(20.dp))

        // ── Controls ────────────────────────────────────────────────────────
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Shuffle
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    Icons.Default.Shuffle,
                    contentDescription = stringResource(R.string.shuffle),
                    tint = if (state.shuffleEnabled) Purple300 else TextSecondary,
                )
            }
            // Skip previous
            IconButton(onClick = onSkipPrevious, enabled = state.hasPrevious, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Default.SkipPrevious,
                    contentDescription = stringResource(R.string.previous),
                    tint = if (state.hasPrevious) Color.White else TextSecondary,
                    modifier = Modifier.size(36.dp),
                )
            }
            // Play / Pause — big filled circle
            FilledIconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(72.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Purple300,
                    contentColor = Color(0xFF1A0040),
                ),
            ) {
                if (state.isBuffering && !state.isPlaying) {
                    CircularProgressIndicator(
                        color = Color(0xFF1A0040),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(30.dp),
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(if (state.isPlaying) R.string.pause else R.string.play),
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            // Skip next
            IconButton(onClick = onSkipNext, enabled = state.hasNext, modifier = Modifier.size(52.dp)) {
                Icon(
                    Icons.Default.SkipNext,
                    contentDescription = stringResource(R.string.next),
                    tint = if (state.hasNext) Color.White else TextSecondary,
                    modifier = Modifier.size(36.dp),
                )
            }
            // Repeat
            IconButton(onClick = onCycleRepeat) {
                Icon(
                    imageVector = if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    contentDescription = stringResource(R.string.repeat),
                    tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) Purple300 else TextSecondary,
                )
            }
        }
        } // ForceLtr

        Spacer(Modifier.height(32.dp))
    }
    }
}

// ─── Mini player bar ─────────────────────────────────────────────────────────

@Composable
fun MiniPlayer(
    state: PlayerState,
    onOpen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        color = NightCard,
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 12.dp,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen)
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Album art thumbnail
                AlbumArt(
                    uri = state.currentSong?.albumArtUri,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(10.dp),
                )
                Spacer(Modifier.width(12.dp))
                // Song info
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.currentSong?.title ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.currentSong?.displayArtist().orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Controls — clicks don't propagate to the row's clickable
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(if (state.isPlaying) R.string.pause else R.string.play),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
                IconButton(onClick = onSkipNext, enabled = state.hasNext) {
                    Icon(
                        Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.next),
                        tint = if (state.hasNext) Color.White else TextSecondary,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            // Thin progress line along the bottom edge (left-to-right in every language)
            ForceLtr {
            LinearProgressIndicator(
                progress = {
                    if (state.duration > 0) (state.currentPosition / state.duration.toFloat()).coerceIn(0f, 1f)
                    else 0f
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp)),
                color = Purple300,
                trackColor = Color.White.copy(alpha = 0.08f),
            )
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
