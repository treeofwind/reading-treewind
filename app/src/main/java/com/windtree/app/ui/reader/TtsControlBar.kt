package com.windtree.app.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.windtree.app.data.model.TtsEngineType
import com.windtree.app.tts.TtsPlaybackState
import com.windtree.app.util.Formatters

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TtsControlBar(
    state: TtsPlaybackState,
    onTogglePause: () -> Unit,
    onPrevParagraph: () -> Unit,
    onNextParagraph: () -> Unit,
    onSwitchEngine: (TtsEngineType) -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onStop: () -> Unit
) {
    var showTimerRow by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "朗读中 · 第 ${state.paragraphIndex + 1}/${state.totalParagraphs.coerceAtLeast(1)} 段",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = state.errorMessage ?: state.chapterTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (state.errorMessage != null) 3 else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onPrevParagraph, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "上一段")
                }
                IconButton(onClick = onTogglePause, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = if (state.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = if (state.isPaused) "继续" else "暂停",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onNextParagraph, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.SkipNext, contentDescription = "下一段")
                }
                IconButton(onClick = { showTimerRow = !showTimerRow }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Timer, contentDescription = "朗读定时")
                }
                IconButton(onClick = onStop, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "关闭朗读")
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TtsEngineType.entries.forEach { type ->
                    FilterChip(
                        selected = state.engineType == type,
                        onClick = { onSwitchEngine(type) },
                        label = {
                            Text(
                                when (type) {
                                    TtsEngineType.SYSTEM -> "系统TTS"
                                    TtsEngineType.EDGE_TTS -> "Edge人声"
                                    TtsEngineType.CUSTOM_API -> "自定义API"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    )
                }
                state.sleepTimerRemainingMs?.let { rem ->
                    Text(
                        text = Formatters.formatDuration(rem),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }

            if (showTimerRow) {
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(0 to "关闭", 15 to "15分", 30 to "30分", 60 to "60分").forEach { (mins, label) ->
                        FilterChip(
                            selected = (mins == 0 && state.sleepTimerRemainingMs == null),
                            onClick = {
                                onSetSleepMinutes(mins)
                                showTimerRow = false
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) }
                        )
                    }
                }
            }
        }
    }
}
