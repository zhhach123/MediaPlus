package com.zhhach.mediaplus.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.zhhach.mediaplus.desktop.core.DesktopAppContainer
import com.zhhach.mediaplus.desktop.core.DesktopVideoPlayRequest
import com.zhhach.mediaplus.desktop.ui.anime.DesktopAnimeScreen
import com.zhhach.mediaplus.desktop.ui.catalog.DesktopCatalogScreen
import com.zhhach.mediaplus.desktop.ui.movie.DesktopMovieScreen
import com.zhhach.mediaplus.desktop.ui.music.DesktopMiniAudioPlayerBar
import com.zhhach.mediaplus.desktop.ui.music.DesktopMusicScreen
import com.zhhach.mediaplus.desktop.ui.music.DesktopPlaylistRepository
import com.zhhach.mediaplus.desktop.ui.player.DesktopVideoPlayerScreen
import com.zhhach.mediaplus.desktop.ui.settings.DesktopSettingsScreen
import com.zhhach.mediaplus.desktop.ui.theme.MediaPlusDesktopTheme
import kotlinx.coroutines.launch

private enum class DesktopMainTab(val label: String, val icon: ImageVector) {
    MOVIE("影视", Icons.Rounded.Movie),
    ANIME("动漫", Icons.Rounded.Tv),
    MUSIC("音乐", Icons.Rounded.MusicNote),
    SETTINGS("设置", Icons.Rounded.Settings)
}

fun main() {
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        runCatching {
            val logFile = java.io.File(com.zhhach.mediaplus.desktop.core.DesktopPaths.appDataRoot, "crash.log")
            logFile.appendText("\n[${java.time.LocalDateTime.now()}] Thread=${thread.name}\n${throwable.stackTraceToString()}\n")
        }
    }
    DesktopAppContainer.initImageLoader()

    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 820.dp))
        var darkTheme by remember { mutableStateOf(true) }

    Window(
        onCloseRequest = {
            DesktopAppContainer.shutdown()
            exitApplication()
        },
        state = windowState,
        title = "MediaPlus PC"
    ) {
        MediaPlusDesktopTheme(darkTheme = darkTheme) {
            val scope = rememberCoroutineScope()
            val snackbarHostState = remember { SnackbarHostState() }
            val playlistRepo = remember { DesktopPlaylistRepository() }

            var activeTab by remember { mutableStateOf(DesktopMainTab.MOVIE) }
            var activeVideoRequest by remember { mutableStateOf<DesktopVideoPlayRequest?>(null) }
            var showHiddenCatalog by remember { mutableStateOf(false) }
            var pendingMagnetQuery by remember { mutableStateOf<String?>(null) }

            fun showMessage(msg: String) {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
                }
            }

            val isFullscreen = windowState.placement == WindowPlacement.Fullscreen
            fun toggleFullscreen() {
                windowState.placement = if (isFullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
            }

            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    // Main PC Workspace (Sidebar + Content + Persistent Bottom Audio Player Bar)
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            NavigationRail(
                                header = {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(vertical = 12.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.PlayCircleFilled,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text("Media+", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    }
                                }
                            ) {
                                Spacer(Modifier.height(8.dp))
                                DesktopMainTab.entries.forEach { tab ->
                                    NavigationRailItem(
                                        selected = activeTab == tab,
                                        onClick = { activeTab = tab },
                                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                                        label = { Text(tab.label) }
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(
                                    onClick = { darkTheme = !darkTheme },
                                    modifier = Modifier.padding(bottom = 12.dp)
                                ) {
                                    Icon(
                                        if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                        contentDescription = "切换深浅主题"
                                    )
                                }
                            }

                            VerticalDivider()

                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                when (activeTab) {
                                    DesktopMainTab.MOVIE -> DesktopMovieScreen(
                                        pendingMagnetQuery = pendingMagnetQuery,
                                        onConsumePendingMagnetQuery = { pendingMagnetQuery = null },
                                        onPlayVideo = { activeVideoRequest = it },
                                        onShowMessage = ::showMessage
                                    )
                                    DesktopMainTab.ANIME -> DesktopAnimeScreen(
                                        onPlayVideo = { activeVideoRequest = it },
                                        onShowMessage = ::showMessage
                                    )
                                    DesktopMainTab.MUSIC -> DesktopMusicScreen(
                                        playlistRepo = playlistRepo,
                                        onShowMessage = ::showMessage
                                    )
                                    DesktopMainTab.SETTINGS -> DesktopSettingsScreen(
                                        onOpenHiddenCatalog = { showHiddenCatalog = true },
                                        onShowMessage = ::showMessage
                                    )
                                }
                            }
                        }

                        // Persistent bottom music bar
                        DesktopMiniAudioPlayerBar()
                    }

                    // Hidden Local Catalog Full-Window Overlay
                    if (showHiddenCatalog) {
                        DesktopCatalogScreen(
                            onClose = { showHiddenCatalog = false },
                            onJumpToMagnetSearch = { query ->
                                showHiddenCatalog = false
                                activeTab = DesktopMainTab.MOVIE
                                pendingMagnetQuery = query
                            },
                            onPlayVideo = { activeVideoRequest = it },
                            onShowMessage = ::showMessage
                        )
                    }

                    // Full-Window Video Player Overlay
                    activeVideoRequest?.let { req ->
                        DesktopVideoPlayerScreen(
                            request = req,
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = ::toggleFullscreen,
                            onClose = {
                                if (isFullscreen) windowState.placement = WindowPlacement.Floating
                                activeVideoRequest = null
                            },
                            onShowMessage = ::showMessage
                        )
                    }
                }
            }
        }
    }
    }
}
