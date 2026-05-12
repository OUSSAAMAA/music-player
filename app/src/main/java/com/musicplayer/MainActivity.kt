package com.musicplayer

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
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

@Serializable object LibraryRoute
@Serializable object PlaylistsRoute
@Serializable data class PlaylistDetailRoute(val playlistId: Long)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Activity-scoped so the permission callback can call loadSongs() on the same instance
    // that LibraryScreen uses.
    private val libraryViewModel: LibraryViewModel by viewModels()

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
        permissionLauncher.launch(permission)

        setContent {
            MusicPlayerTheme {
                val navController = rememberNavController()
                val playerViewModel: PlayerViewModel = hiltViewModel()
                val playerState by playerViewModel.state.collectAsStateWithLifecycle()
                var showFullPlayer by rememberSaveable { mutableStateOf(false) }
                var showQueue by rememberSaveable { mutableStateOf(false) }

                val navBackStack by navController.currentBackStackEntryAsState()
                val currentDestination = navBackStack?.destination

                val topLevelRoutes = listOf(
                    Triple(LibraryRoute, "Library", Icons.Default.LibraryMusic),
                    Triple(PlaylistsRoute, "Playlists", Icons.AutoMirrored.Filled.PlaylistPlay),
                )

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = NightBlack,
                    bottomBar = {
                        Column {
                            AnimatedVisibility(
                                visible = playerState.currentSong != null,
                                enter = slideInVertically(initialOffsetY = { it }),
                                exit  = slideOutVertically(targetOffsetY = { it }),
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
                                topLevelRoutes.forEach { (route, label, icon) ->
                                    val selected = currentDestination?.hierarchy
                                        ?.any { it.hasRoute(route::class) } == true
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = {
                                            navController.navigate(route) {
                                                popUpTo(navController.graph.findStartDestination().id) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                        },
                                        icon = { Icon(icon, contentDescription = label) },
                                        label = {
                                            Text(
                                                label,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor   = Purple300,
                                            selectedTextColor   = Purple300,
                                            indicatorColor      = Purple300.copy(alpha = 0.15f),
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
                    ) {
                        composable<LibraryRoute> {
                            LibraryScreen(
                                viewModel = libraryViewModel,
                                onSongClick = { song ->
                                    playerViewModel.playSong(song)
                                    showFullPlayer = true
                                },
                            )
                        }
                        composable<PlaylistsRoute> {
                            PlaylistsScreen(
                                onPlaylistClick = { id ->
                                    navController.navigate(PlaylistDetailRoute(id))
                                },
                            )
                        }
                        composable<PlaylistDetailRoute> {
                            PlaylistDetailScreen(
                                onBack = { navController.popBackStack() },
                                onSongClick = { song, queue ->
                                    playerViewModel.playSong(song, queue)
                                    showFullPlayer = true
                                },
                            )
                        }
                    }
                }

                if (showFullPlayer && playerState.currentSong != null) {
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
                    )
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
}
