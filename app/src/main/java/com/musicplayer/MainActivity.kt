package com.musicplayer

import com.musicplayer.ui.playlists.SmartListScreen
import com.musicplayer.data.youtube.SharedLinkResult
import com.musicplayer.data.youtube.DownloadService
import com.musicplayer.ui.settings.LanguageSheet
import com.musicplayer.ui.player.PlayerMessage
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.annotation.StringRes
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.musicplayer.data.youtube.YouTubeDownloadRepository
import com.musicplayer.domain.model.Song
import com.musicplayer.ui.download.DownloadScreen
import com.musicplayer.ui.favorites.FavoritesScreen
import com.musicplayer.ui.library.LibraryScreen
import com.musicplayer.ui.library.LibraryViewModel
import com.musicplayer.ui.player.MiniPlayer
import com.musicplayer.ui.player.NowPlayingSheet
import com.musicplayer.ui.player.PlayerViewModel
import com.musicplayer.ui.player.QueueSheet
import com.musicplayer.ui.playlists.PlaylistDetailScreen
import com.musicplayer.ui.playlists.PlaylistsScreen
import com.musicplayer.ui.theme.MusicPlayerTheme
import com.musicplayer.ui.theme.NightBlack
import com.musicplayer.ui.theme.NightCard
import com.musicplayer.ui.theme.Purple300
import com.musicplayer.ui.theme.TextSecondary
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable object LibraryRoute
@Serializable object FavoritesRoute
@Serializable object PlaylistsRoute
@Serializable object DownloadRoute
@Serializable data class PlaylistDetailRoute(val playlistId: Long)
@Serializable data class SmartListRoute(val list: String) // SmartList name

private data class TopLevelTab(val route: Any, @StringRes val label: Int, val icon: ImageVector)

private val tabs = listOf(
    TopLevelTab(LibraryRoute, R.string.tab_library, Icons.Default.LibraryMusic),
    TopLevelTab(FavoritesRoute, R.string.tab_favorites, Icons.Default.Favorite),
    TopLevelTab(PlaylistsRoute, R.string.tab_playlists, Icons.AutoMirrored.Filled.PlaylistPlay),
    TopLevelTab(DownloadRoute, R.string.tab_download, Icons.Default.Download),
)

@AndroidEntryPoint
// AppCompatActivity (not ComponentActivity) so the in-app language switch works on every
// Android version via AppCompatDelegate.setApplicationLocales().
class MainActivity : AppCompatActivity() {

    // Activity-scoped so the permission callback can refresh the same instance
    // that LibraryScreen uses.
    private val libraryViewModel: LibraryViewModel by viewModels()

    @Inject lateinit var downloads: YouTubeDownloadRepository

    /** Set when a YouTube link is shared to the app; the UI switches to the Download tab. */
    private var openDownloadsRequest by mutableStateOf(0)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) libraryViewModel.loadSongs()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            Manifest.permission.READ_MEDIA_AUDIO
        else
            Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(permission)
        }

        // Only handle the share on a fresh launch, not when restoring after rotation.
        if (savedInstanceState == null) handleShareIntent(intent)

        setContent {
            MusicPlayerTheme {
                val navController = rememberNavController()
                val playerViewModel: PlayerViewModel = hiltViewModel()
                val playerState by playerViewModel.state.collectAsStateWithLifecycle()
                val favoriteIds by playerViewModel.favoriteIds.collectAsStateWithLifecycle()
                var showFullPlayer by rememberSaveable { mutableStateOf(false) }
                var showQueue by rememberSaveable { mutableStateOf(false) }
                var showLanguage by rememberSaveable { mutableStateOf(false) }
                val context = LocalContext.current
                val snackbarHostState = remember { SnackbarHostState() }

                val navBackStack by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStack?.destination

                LaunchedEffect(openDownloadsRequest) {
                    if (openDownloadsRequest > 0) {
                        showFullPlayer = false
                        navController.navigateToTab(DownloadRoute)
                    }
                }

                LaunchedEffect(playerState.error) {
                    playerState.error?.let { message ->
                        val text = when (message) {
                            is PlayerMessage.CantPlay -> context.getString(R.string.error_cant_play, message.title)
                            PlayerMessage.Unavailable -> context.getString(R.string.error_player_unavailable)
                        }
                        snackbarHostState.showSnackbar(text)
                        playerViewModel.clearError()
                    }
                }

                val currentSongId = playerState.currentSong?.id
                val onPlay: (Song, List<Song>) -> Unit =
                    { song, queue -> playerViewModel.playSong(song, queue); showFullPlayer = true }
                val onShuffle: (List<Song>) -> Unit =
                    { queue -> playerViewModel.shuffleAll(queue); showFullPlayer = true }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = NightBlack,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        Column {
                            AnimatedVisibility(
                                visible = playerState.currentSong != null,
                                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                            ) {
                                MiniPlayer(
                                    state = playerState,
                                    onOpen = { showFullPlayer = true },
                                    onTogglePlayPause = playerViewModel::togglePlayPause,
                                    onSkipNext = playerViewModel::skipNext,
                                )
                            }
                            NavigationBar(
                                containerColor = NightCard,
                                contentColor = Color.White,
                            ) {
                                tabs.forEach { tab ->
                                    val selected = currentDestination?.hierarchy
                                        ?.any { it.hasRoute(tab.route::class) } == true
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navController.navigateToTab(tab.route) },
                                        icon = { Icon(tab.icon, contentDescription = stringResource(tab.label)) },
                                        label = {
                                            Text(
                                                stringResource(tab.label),
                                                maxLines = 1,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = Purple300,
                                            selectedTextColor = Purple300,
                                            indicatorColor = Purple300.copy(alpha = 0.15f),
                                            unselectedIconColor = TextSecondary,
                                            unselectedTextColor = TextSecondary,
                                        ),
                                    )
                                }
                            }
                        }
                    },
                ) { padding ->
                    NavHost(
                        navController = navController,
                        startDestination = LibraryRoute,
                        modifier = Modifier.fillMaxSize().padding(padding),
                        enterTransition = { fadeIn() },
                        exitTransition = { fadeOut() },
                    ) {
                        composable<LibraryRoute> {
                            LibraryScreen(
                                viewModel = libraryViewModel,
                                onSongClick = onPlay,
                                onShuffleAll = onShuffle,
                                onOpenDownloads = { navController.navigateToTab(DownloadRoute) },
                                onOpenSettings = { showLanguage = true },
                                currentSongId = currentSongId,
                                isPlaying = playerState.isPlaying,
                            )
                        }
                        composable<FavoritesRoute> {
                            FavoritesScreen(
                                onSongClick = onPlay,
                                onShuffleAll = onShuffle,
                                currentSongId = currentSongId,
                                isPlaying = playerState.isPlaying,
                            )
                        }
                        composable<PlaylistsRoute> {
                            PlaylistsScreen(
                                onPlaylistClick = { id ->
                                    navController.navigate(PlaylistDetailRoute(id))
                                },
                                onSmartListClick = { list ->
                                    navController.navigate(SmartListRoute(list.name))
                                },
                            )
                        }
                        composable<DownloadRoute> {
                            DownloadScreen()
                        }
                        composable<SmartListRoute> {
                            SmartListScreen(
                                onBack = { navController.popBackStack() },
                                onSongClick = onPlay,
                                onShuffleAll = onShuffle,
                                currentSongId = currentSongId,
                                isPlaying = playerState.isPlaying,
                            )
                        }
                        composable<PlaylistDetailRoute> {
                            PlaylistDetailScreen(
                                onBack = { navController.popBackStack() },
                                onSongClick = onPlay,
                            )
                        }
                    }
                }

                val currentSong = playerState.currentSong
                if (showFullPlayer && currentSong != null) {
                    NowPlayingSheet(
                        state = playerState,
                        onDismiss = { showFullPlayer = false },
                        onTogglePlayPause = playerViewModel::togglePlayPause,
                        onSkipPrevious = playerViewModel::skipPrevious,
                        onSkipNext = playerViewModel::skipNext,
                        onSeek = playerViewModel::seekTo,
                        onToggleShuffle = playerViewModel::toggleShuffle,
                        onCycleRepeat = playerViewModel::cycleRepeat,
                        onOpenQueue = { showQueue = true },
                        isFavorite = currentSong.id in favoriteIds,
                        onToggleFavorite = { playerViewModel.toggleFavorite(currentSong) },
                        onSetSleepTimer = playerViewModel::setSleepTimer,
                    )
                }

                if (showLanguage) {
                    LanguageSheet(onDismiss = { showLanguage = false })
                }

                if (showQueue) {
                    QueueSheet(
                        state = playerState,
                        onDismiss = { showQueue = false },
                        onJumpTo = playerViewModel::jumpToQueueItem,
                        onRemove = playerViewModel::removeFromQueue,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /**
     * "Share → Music Player" from YouTube: start downloading (a playlist is shown on the
     * Download tab for confirmation). Also opens the Download tab from its notification.
     */
    private fun handleShareIntent(intent: Intent?) {
        when (intent?.action) {
            DownloadService.ACTION_OPEN_DOWNLOADS -> openDownloadsRequest++
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                when (downloads.handleSharedText(text)) {
                    SharedLinkResult.VIDEO_QUEUED ->
                        Toast.makeText(this, R.string.toast_downloading, Toast.LENGTH_SHORT).show()
                    SharedLinkResult.PLAYLIST -> Unit // the Download tab shows it
                    SharedLinkResult.NOT_SUPPORTED -> {
                        Toast.makeText(this, R.string.toast_only_youtube, Toast.LENGTH_LONG).show()
                        return
                    }
                }
                openDownloadsRequest++
            }
        }
    }
}

private fun NavHostController.navigateToTab(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
