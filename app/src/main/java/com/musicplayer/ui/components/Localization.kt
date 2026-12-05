package com.musicplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.musicplayer.R
import com.musicplayer.domain.model.Song

/** Artist name, or a localized "Unknown artist". */
@Composable
fun Song.displayArtist(): String = artist.ifBlank { stringResource(R.string.unknown_artist) }

/** "1 song" / "12 songs" / "أغنيتان"… (Arabic has six plural forms). */
@Composable
fun songCountText(count: Int): String =
    pluralStringResource(R.plurals.songs_count, count, count.toString())

/** Localized name for an unnamed playlist: "Playlist 3" / "قائمة تشغيل 3". */
@Composable
fun defaultPlaylistName(): (Int) -> String {
    val format = stringResource(R.string.playlist_default_name)
    return { n -> String.format(format, n.toString()) }
}

/**
 * Keeps playback controls and seek bars left-to-right in Arabic: they represent time,
 * which Material's RTL guidelines (and YouTube/Spotify) never mirror.
 */
@Composable
fun ForceLtr(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/** Letter spacing for small caps labels — none in RTL, where it would break Arabic joining. */
@Composable
fun capsLetterSpacing(value: TextUnit = 1.5.sp): TextUnit =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else value
