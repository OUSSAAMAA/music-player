package com.musicplayer.ui.download

import com.musicplayer.ui.player.formatDuration
import com.musicplayer.ui.components.songCountText
import com.musicplayer.data.youtube.YouTubeVideo
import com.musicplayer.data.youtube.YouTubeAudioSource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.Context
import com.musicplayer.data.youtube.DownloadError
import com.musicplayer.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.musicplayer.data.MediaStoreRepository
import com.musicplayer.data.youtube.DownloadItem
import com.musicplayer.data.youtube.DownloadStatus
import com.musicplayer.ui.theme.ErrorRed
import com.musicplayer.ui.theme.NightBorder
import com.musicplayer.ui.theme.NightCard
import com.musicplayer.ui.theme.Purple300
import com.musicplayer.ui.theme.Purple900
import com.musicplayer.ui.theme.SuccessGreen
import com.musicplayer.ui.theme.TextSecondary

@Composable
fun DownloadScreen(
    modifier: Modifier = Modifier,
    viewModel: DownloadViewModel = hiltViewModel(),
) {
    val input by viewModel.input.collectAsStateWithLifecycle()
    val inputError by viewModel.inputError.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val songsOnly by viewModel.songsOnly.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val inputKind = remember(input) { viewModel.inputKind(input) }

    // Newest download of each video, to show its state next to search results.
    val byVideo = remember(downloads) { downloads.asReversed().associateBy { it.videoId } }

    // Before the first download: Android 9 and below need the legacy write permission to
    // save into Music/; Android 13+ asks to show the download progress notification.
    var pendingDownload by remember { mutableStateOf<(() -> Unit)?>(null) }
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val writeDenied = results[Manifest.permission.WRITE_EXTERNAL_STORAGE] == false
        if (!writeDenied) pendingDownload?.invoke()
        pendingDownload = null
    }
    fun missingPermissions(): List<String> = buildList {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && !context.hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotifications &&
            !context.hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun withDownloadPermissions(action: () -> Unit) {
        val missing = missingPermissions()
        if (missing.isEmpty()) return action()
        askedNotifications = true
        pendingDownload = action
        permissions.launch(missing.toTypedArray())
    }
    // Downloads started from a shared link skip the button above: ask for notifications then.
    val hasActiveDownloads = downloads.any { it.isActive }
    LaunchedEffect(hasActiveDownloads) {
        if (hasActiveDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedNotifications &&
            !context.hasPermission(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            askedNotifications = true
            permissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    fun submit() {
        focusManager.clearFocus()
        if (inputKind == InputKind.VIDEO_LINK) withDownloadPermissions(viewModel::submit) else viewModel.submit()
    }

    playlist?.let { sheet ->
        PlaylistDownloadSheet(
            sheet = sheet,
            onDownloadAll = { save -> withDownloadPermissions { viewModel.downloadPlaylist(save) } },
            onRetry = viewModel::retryPlaylist,
            onDismiss = viewModel::dismissPlaylist,
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                stringResource(R.string.download_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(start = 4.dp),
            )
            Text(
                stringResource(R.string.download_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 8.dp),
            )
        }

        // ── Search / link card ──────────────────────────────────────────────
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = NightCard),
            ) {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = viewModel::setInput,
                        placeholder = { Text(stringResource(R.string.search_or_paste), color = TextSecondary) },
                        leadingIcon = {
                            Icon(
                                if (inputKind == InputKind.VIDEO_LINK || inputKind == InputKind.PLAYLIST_LINK) Icons.Default.Link else Icons.Default.Search,
                                null,
                                tint = TextSecondary,
                            )
                        },
                        singleLine = true,
                        isError = inputError != null,
                        supportingText = inputError?.let { res -> { Text(stringResource(res)) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit() }),
                        trailingIcon = {
                            if (input.isEmpty()) {
                                IconButton(onClick = {
                                    clipboard.getText()?.text?.let(viewModel::setInput)
                                }) {
                                    Icon(Icons.Default.ContentPaste, stringResource(R.string.paste), tint = Purple300)
                                }
                            } else {
                                IconButton(onClick = { viewModel.setInput("") }) {
                                    Icon(Icons.Default.Close, stringResource(R.string.clear), tint = TextSecondary)
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Purple300,
                            unfocusedBorderColor = NightBorder,
                            cursorColor = Purple300,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SearchFilterChip(stringResource(R.string.filter_songs), Icons.Default.MusicNote, songsOnly) { viewModel.setSongsOnly(true) }
                        SearchFilterChip(stringResource(R.string.filter_videos), Icons.Default.SmartDisplay, !songsOnly) { viewModel.setSongsOnly(false) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { submit() },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Purple300, contentColor = Color(0xFF1A0040)),
                    ) {
                        val (icon, label) = when (inputKind) {
                            InputKind.VIDEO_LINK -> Icons.Default.Download to R.string.download_audio
                            InputKind.PLAYLIST_LINK -> Icons.AutoMirrored.Filled.PlaylistPlay to R.string.open_playlist
                            else -> Icons.Default.Search to R.string.search
                        }
                        Icon(icon, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(label), fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Share, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.download_tip, stringResource(R.string.app_name)),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }

        // ── Search results ──────────────────────────────────────────────────
        when (val s = search) {
            SearchState.Idle -> Unit
            SearchState.Loading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Purple300)
                }
            }
            is SearchState.Failed -> item {
                Text(
                    stringResource(s.message),
                    color = ErrorRed,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            is SearchState.Results -> {
                item {
                    SectionHeader(stringResource(R.string.search_results)) {
                        TextButton(onClick = viewModel::clearSearch) {
                            Text(stringResource(R.string.clear), color = Purple300)
                        }
                    }
                }
                if (s.videos.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.no_results),
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
                items(s.videos, key = { "r_" + it.url }) { video ->
                    SearchResultRow(
                        video = video,
                        download = byVideo[YouTubeAudioSource.videoId(video.url)],
                        onDownload = { withDownloadPermissions { viewModel.download(video) } },
                        onRetry = { id -> viewModel.retry(id) },
                    )
                }
                if (s.page.hasMore) {
                    item {
                        // Loads the next page as soon as the end of the list comes into view.
                        LaunchedEffect(s.videos.size) { viewModel.loadMore() }
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Purple300, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
                    }
                }
            }
        }

        // ── Download queue ──────────────────────────────────────────────────
        if (downloads.isNotEmpty()) {
            item {
                SectionHeader(stringResource(R.string.downloads_header)) {
                    if (downloads.any { !it.isActive }) {
                        TextButton(onClick = viewModel::clearFinished) {
                            Text(stringResource(R.string.clear_finished), color = Purple300)
                        }
                    }
                }
            }
            items(downloads, key = { it.id }) { item ->
                DownloadCard(
                    item = item,
                    onRetry = { viewModel.retry(item.id) },
                    onCancel = { viewModel.cancel(item.id) },
                )
            }
        }
    }
}

private fun Context.hasPermission(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

@Composable
private fun SectionHeader(title: String, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            modifier = Modifier.weight(1f),
        )
        action()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchFilterChip(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, null, modifier = Modifier.size(18.dp)) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = Purple300.copy(alpha = 0.18f),
            selectedLabelColor = Purple300,
            selectedLeadingIconColor = Purple300,
            labelColor = TextSecondary,
            iconColor = TextSecondary,
        ),
    )
}

@Composable
private fun SearchResultRow(
    video: YouTubeVideo,
    download: DownloadItem?,
    onDownload: () -> Unit,
    onRetry: (Long) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = download == null, onClick = onDownload)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(Purple900),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.MusicNote, null, tint = Purple300.copy(alpha = 0.6f))
            if (video.thumbnailUrl != null) {
                AsyncImage(
                    model = video.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                video.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                buildString {
                    append(video.artist)
                    if (video.durationSeconds > 0) append("  ·  ").append(formatDuration(video.durationSeconds * 1000))
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            when (download?.status) {
                null -> IconButton(onClick = onDownload) {
                    Icon(Icons.Default.Download, stringResource(R.string.download_audio), tint = Purple300)
                }
                DownloadStatus.DONE ->
                    Icon(Icons.Default.CheckCircle, stringResource(R.string.downloaded), tint = SuccessGreen)
                DownloadStatus.FAILED -> IconButton(onClick = { onRetry(download.id) }) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.retry), tint = ErrorRed)
                }
                DownloadStatus.DOWNLOADING -> if (download.progress > 0f) {
                    CircularProgressIndicator(
                        progress = { download.progress },
                        color = Purple300,
                        trackColor = Color.White.copy(alpha = 0.08f),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(26.dp),
                    )
                } else {
                    CircularProgressIndicator(color = Purple300, strokeWidth = 3.dp, modifier = Modifier.size(26.dp))
                }
                else -> CircularProgressIndicator(color = TextSecondary, strokeWidth = 3.dp, modifier = Modifier.size(26.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistDownloadSheet(
    sheet: PlaylistSheet,
    onDownloadAll: (saveAsPlaylist: Boolean) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NightCard,
    ) {
        when (sheet) {
            is PlaylistSheet.Loading -> Column(
                Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = Purple300)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.loading_playlist), color = TextSecondary)
            }
            is PlaylistSheet.Failed -> Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.ErrorOutline, null, tint = ErrorRed, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(8.dp))
                Text(stringResource(sheet.message), color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.retry), color = Purple300) }
            }
            is PlaylistSheet.Loaded -> {
                val playlist = sheet.playlist
                var saveAsPlaylist by rememberSaveable { mutableStateOf(true) }
                Column(Modifier.navigationBarsPadding()) {
                    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(72.dp).clip(RoundedCornerShape(14.dp)).background(Purple900)) {
                            AsyncImage(
                                model = playlist.thumbnailUrl ?: playlist.videos.firstOrNull()?.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                playlist.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(playlist.uploader, songCountText(playlist.videos.size)).joinToString("  ·  "),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { saveAsPlaylist = !saveAsPlaylist }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = saveAsPlaylist,
                            onCheckedChange = { saveAsPlaylist = it },
                            colors = CheckboxDefaults.colors(checkedColor = Purple300, checkmarkColor = Color(0xFF1A0040)),
                        )
                        Text(stringResource(R.string.save_as_app_playlist), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                    Button(
                        onClick = { onDownloadAll(saveAsPlaylist) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Purple300, contentColor = Color(0xFF1A0040)),
                    ) {
                        Icon(Icons.Default.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.download_all, playlist.videos.size.toString()),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        itemsIndexed(playlist.videos, key = { i, v -> "$i${v.url}" }) { index, video ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    (index + 1).toString(),
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.width(28.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(video.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                    Text(video.artist, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                }
                                if (video.durationSeconds > 0) {
                                    Text(formatDuration(video.durationSeconds * 1000), color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = NightCard),
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 72.dp, height = 54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Purple900),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Download, null, tint = Purple300.copy(alpha = 0.6f))
                if (item.thumbnailUrl != null) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title ?: item.url,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                item.artist?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                when (item.status) {
                    DownloadStatus.QUEUED, DownloadStatus.FETCHING_INFO -> {
                        StatusText(stringResource(if (item.status == DownloadStatus.QUEUED) R.string.status_waiting else R.string.status_fetching), TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)),
                            color = Purple300,
                            trackColor = Color.White.copy(alpha = 0.08f),
                        )
                    }
                    DownloadStatus.DOWNLOADING -> {
                        StatusText(
                            if (item.progress >= 0) stringResource(R.string.status_downloading_percent, (item.progress * 100).toInt().toString())
                            else stringResource(R.string.status_downloading),
                            Purple300,
                        )
                        Spacer(Modifier.height(6.dp))
                        if (item.progress >= 0) {
                            LinearProgressIndicator(
                                progress = { item.progress },
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)),
                                color = Purple300,
                                trackColor = Color.White.copy(alpha = 0.08f),
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)),
                                color = Purple300,
                                trackColor = Color.White.copy(alpha = 0.08f),
                            )
                        }
                    }
                    DownloadStatus.DONE -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, null, tint = SuccessGreen, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        StatusText(stringResource(R.string.status_saved, MediaStoreRepository.DOWNLOAD_FOLDER), SuccessGreen)
                    }
                    DownloadStatus.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ErrorOutline, null, tint = ErrorRed, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        StatusText(downloadErrorText(item), ErrorRed)
                    }
                }
            }
            when (item.status) {
                DownloadStatus.FAILED -> IconButton(onClick = onRetry) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.retry), tint = Purple300)
                }
                DownloadStatus.DONE -> Spacer(Modifier.width(4.dp))
                else -> IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, stringResource(R.string.cancel), tint = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun downloadErrorText(item: DownloadItem): String = when (item.error) {
    DownloadError.AGE_RESTRICTED -> stringResource(R.string.err_age_restricted)
    DownloadError.GEO_BLOCKED -> stringResource(R.string.err_geo_blocked)
    DownloadError.UNAVAILABLE -> stringResource(R.string.err_unavailable)
    DownloadError.RATE_LIMITED -> stringResource(R.string.err_rate_limited)
    DownloadError.NETWORK -> item.errorDetail?.let { stringResource(R.string.err_network_detail, it) }
        ?: stringResource(R.string.err_network)
    DownloadError.OTHER, null -> item.errorDetail ?: stringResource(R.string.err_generic)
}

@Composable
private fun StatusText(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
