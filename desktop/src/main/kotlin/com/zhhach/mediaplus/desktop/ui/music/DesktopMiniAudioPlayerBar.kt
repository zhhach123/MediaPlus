package com.zhhach.mediaplus.desktop.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.zhhach.mediaplus.core.util.FormatUtil
import com.zhhach.mediaplus.desktop.core.DesktopAppContainer
import com.zhhach.mediaplus.desktop.core.DesktopAudioPlayMode

@Composable
fun DesktopMiniAudioPlayerBar(modifier: Modifier = Modifier) {
    val player = DesktopAppContainer.audioPlayerManager
    val state by player.state.collectAsState()
    val track = state.currentTrack ?: return

    var showLyricsDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp
    ) {
        Column {
            if (state.error != null) {
                Text(
                    state.error!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Cover + Track Info (clickable for full lyrics view)
                Row(
                    modifier = Modifier.width(240.dp).clickable { showLyricsDialog = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (track.picUrl.isNotBlank()) {
                            AsyncImage(
                                model = track.picUrl,
                                contentDescription = track.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(track.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(track.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // Controls
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { player.previousTrack() }) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "上一首")
                    }
                    FilledIconButton(onClick = { player.togglePlayPause() }) {
                        if (state.isLoading) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = "播放/暂停")
                        }
                    }
                    IconButton(onClick = { player.nextTrack() }) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "下一首")
                    }
                }

                // Progress slider
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(FormatUtil.formatDuration(state.positionMs), style = MaterialTheme.typography.labelSmall)
                    val dur = state.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = (state.positionMs.toFloat() / dur).coerceIn(0f, 1f),
                        onValueChange = { frac -> player.seekTo((frac * dur).toLong()) },
                        modifier = Modifier.weight(1f)
                    )
                    Text(FormatUtil.formatDuration(state.durationMs), style = MaterialTheme.typography.labelSmall)
                }

                // Play mode + lyrics + queue + volume
                IconButton(onClick = { player.cyclePlayMode() }) {
                    val icon = when (state.playMode) {
                        DesktopAudioPlayMode.ORDER -> Icons.Rounded.Repeat
                        DesktopAudioPlayMode.REPEAT_ONE -> Icons.Rounded.RepeatOne
                        DesktopAudioPlayMode.SHUFFLE -> Icons.Rounded.Shuffle
                    }
                    Icon(icon, contentDescription = state.playMode.label)
                }
                IconButton(onClick = { showLyricsDialog = true }) {
                    Icon(Icons.Rounded.Lyrics, contentDescription = "歌词")
                }
                IconButton(onClick = { showQueueDialog = true }) {
                    Icon(Icons.Rounded.QueueMusic, contentDescription = "播放队列")
                }
                Row(modifier = Modifier.width(120.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Slider(
                        value = state.volume / 100f,
                        onValueChange = { player.setVolume((it * 100).toInt()) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showLyricsDialog) {
        val listState = rememberLazyListState()
        val activeLineIdx = remember(state.lyrics, state.positionMs) {
            state.lyrics.indexOfLast { it.timeMs <= state.positionMs + 250L }
        }
        LaunchedEffect(activeLineIdx) {
            if (activeLineIdx >= 0) {
                runCatching { listState.animateScrollToItem((activeLineIdx - 2).coerceAtLeast(0)) }
            }
        }
        AlertDialog(
            onDismissRequest = { showLyricsDialog = false },
            modifier = Modifier.widthIn(min = 520.dp, max = 660.dp).heightIn(max = 580.dp),
            title = {
                Column {
                    Text(track.name, fontWeight = FontWeight.Bold)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            text = {
                if (state.lyrics.isEmpty()) {
                    Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                        Text(state.rawLyric.ifBlank { "暂无同步歌词" }, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().height(380.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(state.lyrics) { idx, line ->
                            val isActive = idx == activeLineIdx
                            Text(
                                text = line.text,
                                textAlign = TextAlign.Center,
                                style = if (isActive) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable { player.seekTo(line.timeMs) }.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLyricsDialog = false }) { Text("关闭") } }
        )
    }

    if (showQueueDialog) {
        AlertDialog(
            onDismissRequest = { showQueueDialog = false },
            modifier = Modifier.widthIn(min = 480.dp, max = 600.dp).heightIn(max = 540.dp),
            title = { Text("当前播放队列 (${state.queue.size})") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(state.queue, key = { idx, t -> "${t.id}_$idx" }) { idx, item ->
                        val isCurrent = idx == state.currentIndex
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                                .clickable { player.playAtIndex(idx) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.artist, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { player.removeFromQueue(idx) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "移除", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showQueueDialog = false }) { Text("关闭") } }
        )
    }
}
