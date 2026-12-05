package com.musicplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.musicplayer.R
import com.musicplayer.player.SleepTimer
import com.musicplayer.player.SleepTimerState
import com.musicplayer.ui.theme.NightCard
import com.musicplayer.ui.theme.Purple300
import com.musicplayer.ui.theme.TextSecondary
import kotlinx.coroutines.delay

private val PRESET_MINUTES = listOf(5, 15, 30, 45, 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    state: SleepTimerState,
    onSet: (minutes: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NightCard,
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(
                Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Bedtime, null, tint = Purple300)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        stringResource(R.string.sleep_timer),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    sleepTimerLabel(state)?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = Purple300)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            fun choose(minutes: Int) {
                onSet(minutes)
                onDismiss()
            }
            PRESET_MINUTES.forEach { minutes ->
                Option(
                    text = pluralStringResource(R.plurals.minutes_count, minutes, minutes.toString()),
                    onClick = { choose(minutes) },
                )
            }
            Option(
                text = stringResource(R.string.sleep_timer_end_of_song),
                selected = state == SleepTimerState.EndOfSong,
                onClick = { choose(SleepTimer.END_OF_SONG) },
            )
            if (state != SleepTimerState.Off) {
                Option(
                    text = stringResource(R.string.sleep_timer_off),
                    color = TextSecondary,
                    onClick = { choose(SleepTimer.OFF) },
                )
            }
        }
    }
}

@Composable
private fun Option(
    text: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    color: Color = Color.White,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) Purple300 else color,
            modifier = Modifier.weight(1f),
        )
        if (selected) Icon(Icons.Default.Check, null, tint = Purple300)
    }
}

/** "Stops in 12:34" / "Stops after this song", ticking every second; null when off. */
@Composable
fun sleepTimerLabel(state: SleepTimerState): String? {
    val now by produceState(System.currentTimeMillis(), state) {
        while (state is SleepTimerState.At) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }
    return when (state) {
        SleepTimerState.Off -> null
        SleepTimerState.EndOfSong -> stringResource(R.string.sleep_timer_after_song)
        is SleepTimerState.At -> stringResource(
            R.string.sleep_timer_remaining,
            formatDuration((state.endAtMillis - now).coerceAtLeast(0L) + 999),
        )
    }
}

/** Small pill under the player header while a timer is set. */
@Composable
fun SleepTimerChip(state: SleepTimerState, onClick: () -> Unit) {
    val label = sleepTimerLabel(state) ?: return
    Row(
        Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(50))
            .background(Purple300.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.Bedtime, null, tint = Purple300, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Purple300)
    }
}
