package com.musicplayer.player

import android.os.Bundle
import androidx.media3.session.SessionCommand

/**
 * Sleep timer protocol between the UI (MediaController) and [MusicService].
 * The timer lives in the service so it keeps running with the app closed.
 */
object SleepTimer {
    /** Custom session command; [ARG_MINUTES] > 0 sets a timer, [OFF] cancels, [END_OF_SONG]. */
    const val ACTION = "com.musicplayer.SLEEP_TIMER"
    const val ARG_MINUTES = "minutes"
    const val OFF = 0
    const val END_OF_SONG = -1

    /** Session extras published by the service. */
    const val EXTRA_END_AT = "sleep_end_at"          // epoch ms, 0 = no timed stop
    const val EXTRA_END_OF_SONG = "sleep_end_of_song"

    val command = SessionCommand(ACTION, Bundle.EMPTY)

    fun args(minutes: Int) = Bundle().apply { putInt(ARG_MINUTES, minutes) }

    /** Volume fade-out length before pausing. */
    const val FADE_MS = 8_000L
}

/** What the UI shows about the sleep timer. */
sealed interface SleepTimerState {
    data object Off : SleepTimerState
    data object EndOfSong : SleepTimerState
    data class At(val endAtMillis: Long) : SleepTimerState

    companion object {
        fun from(extras: Bundle?): SleepTimerState = when {
            extras == null -> Off
            extras.getBoolean(SleepTimer.EXTRA_END_OF_SONG) -> EndOfSong
            extras.getLong(SleepTimer.EXTRA_END_AT) > 0 -> At(extras.getLong(SleepTimer.EXTRA_END_AT))
            else -> Off
        }
    }
}
