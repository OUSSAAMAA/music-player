package com.musicplayer.ui.download

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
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
    val url by viewModel.url.collectAsStateWithLifecycle()
    val inputError by viewModel.inputError.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current

    // Android 9 and below need the legacy write permission to save into Music/.
    val needsLegacyWrite = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
    val writePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) viewModel.submit() }

    fun start() {
        focusManager.clearFocus()
        if (needsLegacyWrite && ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            writePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.submit()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                "Download",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.padding(start = 4.dp),
            )
            Text(
                "Save the audio of a YouTube video to your library",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 8.dp),
            )
        }

        // ── URL input card ──────────────────────────────────────────────────
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = NightCard),
            ) {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = viewModel::setUrl,
                        placeholder = { Text("https://youtu.be/…", color = TextSecondary) },
                        singleLine = true,
                        isError = inputError != null,
                        supportingText = inputError?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { start() }),
                        trailingIcon = {
                            if (url.isEmpty()) {
                                IconButton(onClick = {
                                    clipboard.getText()?.text?.let(viewModel::setUrl)
                                }) {
                                    Icon(Icons.Default.ContentPaste, "Paste", tint = Purple300)
                                }
                            } else {
                                IconButton(onClick = { viewModel.setUrl("") }) {
                                    Icon(Icons.Default.Close, "Clear", tint = TextSecondary)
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
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { start() },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Purple300, contentColor = Color(0xFF1A0040)),
                    ) {
                        Icon(Icons.Default.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Download audio", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Share, null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Tip: in the YouTube app tap Share → Music Player",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }

        if (downloads.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "DOWNLOADS",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    if (downloads.any { it.status == DownloadStatus.DONE || it.status == DownloadStatus.FAILED }) {
                        TextButton(onClick = viewModel::clearFinished) {
                            Text("Clear finished", color = Purple300)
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
                        StatusText(if (item.status == DownloadStatus.QUEUED) "Waiting…" else "Getting video info…", TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(2.dp)),
                            color = Purple300,
                            trackColor = Color.White.copy(alpha = 0.08f),
                        )
                    }
                    DownloadStatus.DOWNLOADING -> {
                        StatusText(
                            if (item.progress >= 0) "Downloading ${(item.progress * 100).toInt()}%" else "Downloading…",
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
                        StatusText("Saved to Music/${MediaStoreRepository.DOWNLOAD_FOLDER}", SuccessGreen)
                    }
                    DownloadStatus.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ErrorOutline, null, tint = ErrorRed, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        StatusText(item.error ?: "Failed", ErrorRed)
                    }
                }
            }
            when (item.status) {
                DownloadStatus.FAILED -> IconButton(onClick = onRetry) {
                    Icon(Icons.Default.Refresh, "Retry", tint = Purple300)
                }
                DownloadStatus.DONE -> Spacer(Modifier.width(4.dp))
                else -> IconButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, "Cancel", tint = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun StatusText(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
