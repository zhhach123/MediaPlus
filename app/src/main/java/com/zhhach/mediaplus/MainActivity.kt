package com.zhhach.mediaplus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zhhach.mediaplus.core.update.AppUpdateHost
import com.zhhach.mediaplus.feature.anime.ui.AnimeScreen
import com.zhhach.mediaplus.feature.anime.ui.AnimeViewModel
import com.zhhach.mediaplus.feature.catalog.ui.CatalogScreen
import com.zhhach.mediaplus.feature.catalog.ui.CatalogViewModel
import com.zhhach.mediaplus.feature.movie.ui.MovieScreen
import com.zhhach.mediaplus.feature.movie.ui.MovieViewModel
import com.zhhach.mediaplus.feature.music.ui.MiniAudioPlayerBar
import com.zhhach.mediaplus.feature.music.ui.MusicScreen
import com.zhhach.mediaplus.feature.music.ui.MusicViewModel
import com.zhhach.mediaplus.feature.player.VideoPlayRequest
import com.zhhach.mediaplus.feature.player.VideoPlayerScreen
import com.zhhach.mediaplus.feature.settings.ui.SettingsScreen
import com.zhhach.mediaplus.ui.theme.LocalIsTv
import com.zhhach.mediaplus.ui.theme.MediaPlusTheme
import com.zhhach.mediaplus.ui.theme.tvFocusRing

enum class MediaModule(
    val label: String,
    val icon: ImageVector
) {
    MOVIE("影视", Icons.Rounded.Movie),
    ANIME("动漫", Icons.Rounded.LiveTv),
    MUSIC("音乐", Icons.Rounded.MusicNote)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MediaPlusTheme {
                MediaPlusRoot()
            }
        }
    }
}

@Composable
private fun MediaPlusRoot() {
    var activeModule by rememberSaveable { mutableStateOf(MediaModule.MOVIE) }
    var activeVideoRequest by remember { mutableStateOf<VideoPlayRequest?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showLocalIndex by remember { mutableStateOf(false) }

    val animeViewModel: AnimeViewModel = viewModel()
    val movieViewModel: MovieViewModel = viewModel()
    val musicViewModel: MusicViewModel = viewModel()
    val catalogViewModel: CatalogViewModel = viewModel()
    val updateManager = remember { MediaPlusApp.getInstance().pgyerUpdateManager }
    val analytics = remember { MediaPlusApp.getInstance().umamiAnalytics }
    val isTvEdition = BuildConfig.IS_TV_EDITION
    val visibleModules = remember(isTvEdition) {
        if (isTvEdition) listOf(MediaModule.MOVIE, MediaModule.ANIME) else MediaModule.entries
    }
    if (isTvEdition && activeModule !in visibleModules) {
        activeModule = MediaModule.MOVIE
    }
    val isTv = LocalIsTv.current
    val density = LocalDensity.current
    val containerSize = LocalWindowInfo.current.containerSize
    val containerWidthDp = with(density) { containerSize.width.toDp() }
    val containerHeightDp = with(density) { containerSize.height.toDp() }
    val useSideRail = isTvEdition || isTv || (containerWidthDp >= 720.dp && containerWidthDp > containerHeightDp)

    LaunchedEffect(Unit) {
        analytics.trackAppLaunch()
        if (updateManager.isConfigured()) {
            updateManager.checkForUpdate(silent = true)
        }
    }

    LaunchedEffect(activeModule) {
        analytics.trackTabOncePerSession(activeModule.name)
    }

    if (activeVideoRequest != null) {
        BackHandler { activeVideoRequest = null }
        VideoPlayerScreen(
            request = activeVideoRequest!!,
            onBack = { activeVideoRequest = null }
        )
        return
    }

    if (showLocalIndex) {
        BackHandler { showLocalIndex = false }
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            CatalogScreen(
                viewModel = catalogViewModel,
                onBack = { showLocalIndex = false },
                onStreamMagnet = { magnet, title ->
                    showLocalIndex = false
                    showSettings = false
                    activeModule = MediaModule.MOVIE
                    movieViewModel.startOnlineStream(magnet, title)
                },
                onDownloadMagnet = { magnet, title ->
                    movieViewModel.startDownload(magnet, title)
                },
                onSearchMagnetByCode = { code ->
                    showLocalIndex = false
                    showSettings = false
                    activeModule = MediaModule.MOVIE
                    movieViewModel.search(customQuery = code)
                },
                modifier = Modifier.padding(innerPadding)
            )
        }
        return
    }

    if (showSettings) {
        BackHandler { showSettings = false }
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            SettingsScreen(
                onBack = { showSettings = false },
                onOnlineMovieSourceChanged = { movieViewModel.syncOnlineSourcesAndReload() },
                onAllowAdultChanged = { movieViewModel.syncAllowAdultSources() },
                onLibvioDomainChanged = { movieViewModel.syncLibvioDomainAndReload() },
                onAnimeDomainChanged = { animeViewModel.loadHome() },
                onOpenLocalIndex = { showLocalIndex = true },
                modifier = Modifier.padding(innerPadding)
            )
        }
        AppUpdateHost()
        return
    }

    if (useSideRail) {
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                NavigationRail(
                    modifier = Modifier
                        .fillMaxHeight()
                        .focusGroup(),
                    header = if (isTvEdition) {
                        {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp, start = 4.dp, end = 4.dp)
                            ) {
                                Text(
                                    text = when (activeModule) {
                                        MediaModule.MOVIE -> "在线影视"
                                        MediaModule.ANIME -> "在线动漫"
                                        MediaModule.MUSIC -> "音乐"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "TV",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    } else null
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    visibleModules.forEach { module ->
                        NavigationRailItem(
                            selected = activeModule == module,
                            onClick = { activeModule = module },
                            icon = { Icon(module.icon, contentDescription = module.label) },
                            label = { Text(module.label) },
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .tvFocusRing(
                                    shape = RoundedCornerShape(14.dp),
                                    includeChildFocus = true
                                )
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    NavigationRailItem(
                        selected = false,
                        onClick = { showSettings = true },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = "设置") },
                        label = { Text("设置") },
                        modifier = Modifier
                            .padding(bottom = 12.dp)
                            .tvFocusRing(
                                shape = RoundedCornerShape(14.dp),
                                includeChildFocus = true
                            )
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .focusGroup()
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                    ) {
                        ActiveModuleContent(
                            activeModule = activeModule,
                            animeViewModel = animeViewModel,
                            movieViewModel = movieViewModel,
                            musicViewModel = musicViewModel,
                            onPlayVideo = { activeVideoRequest = it },
                            onOpenSettings = { showSettings = true }
                        )
                    }
                    if (!isTvEdition) {
                        MiniAudioPlayerBar()
                    }
                }
            }
        }
    } else {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                Column {
                    MiniAudioPlayerBar()
                    NavigationBar(modifier = Modifier.focusGroup()) {
                        MediaModule.entries.forEach { module ->
                            NavigationBarItem(
                                selected = activeModule == module,
                                onClick = { activeModule = module },
                                icon = { Icon(module.icon, contentDescription = module.label) },
                                label = { Text(module.label) },
                                modifier = Modifier.tvFocusRing(
                                    shape = RoundedCornerShape(14.dp),
                                    includeChildFocus = true
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .focusGroup()
            ) {
                ActiveModuleContent(
                    activeModule = activeModule,
                    animeViewModel = animeViewModel,
                    movieViewModel = movieViewModel,
                    musicViewModel = musicViewModel,
                    onPlayVideo = { activeVideoRequest = it },
                    onOpenSettings = { showSettings = true }
                )
            }
        }
    }

    AppUpdateHost()
}

@Composable
private fun ActiveModuleContent(
    activeModule: MediaModule,
    animeViewModel: AnimeViewModel,
    movieViewModel: MovieViewModel,
    musicViewModel: MusicViewModel,
    onPlayVideo: (VideoPlayRequest) -> Unit,
    onOpenSettings: () -> Unit
) {
    when (activeModule) {
        MediaModule.ANIME -> AnimeScreen(
            viewModel = animeViewModel,
            onPlayVideo = onPlayVideo,
            onOpenSettings = onOpenSettings
        )

        MediaModule.MOVIE -> MovieScreen(
            viewModel = movieViewModel,
            onPlayVideo = onPlayVideo,
            onOpenSettings = onOpenSettings
        )

        MediaModule.MUSIC -> MusicScreen(
            viewModel = musicViewModel,
            onOpenSettings = onOpenSettings
        )
    }
}
