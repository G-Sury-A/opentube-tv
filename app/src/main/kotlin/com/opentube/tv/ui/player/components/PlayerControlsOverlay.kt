package com.opentube.tv.ui.player.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.opentube.tv.data.model.QualityOption
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSecondaryText
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated
import java.util.Locale

@Composable
fun PlayerControlsOverlay(
    visible: Boolean,
    title: String,
    channelName: String,
    isPlaying: Boolean,
    currentPositionMs: Long,
    durationMs: Long,
    selectedQuality: QualityOption,
    activeStreamBadge: String,
    isQualityMenuOpen: Boolean,
    onPlayPause: () -> Unit,
    onSeekBackward: () -> Unit,
    onSeekForward: () -> Unit,
    onToggleQualityMenu: () -> Unit,
    onSelectQuality: (QualityOption) -> Unit,
    onAnyInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rewindFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val forwardFocus = remember { FocusRequester() }
    val qualityButtonFocus = remember { FocusRequester() }
    val firstQualityOptionFocus = remember { FocusRequester() }

    LaunchedEffect(visible, isQualityMenuOpen) {
        if (visible) {
            runCatching {
                if (isQualityMenuOpen) {
                    firstQualityOptionFocus.requestFocus()
                } else {
                    playPauseFocus.requestFocus()
                }
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xCC000000),
                            0.35f to Color(0x33000000),
                            0.65f to Color(0x44000000),
                            1.0f to Color(0xE6000000)
                        )
                    )
                )
                .padding(horizontal = 48.dp, vertical = 36.dp)
        ) {
            // Top bar: Video metadata & active stream badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = title.ifBlank { "Loading..." },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = TvPrimaryWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (channelName.isNotBlank()) {
                        Text(
                            text = channelName,
                            style = MaterialTheme.typography.titleMedium,
                            color = TvSecondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (activeStreamBadge.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(TvSurfaceElevated.copy(alpha = 0.9f))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = activeStreamBadge,
                            style = MaterialTheme.typography.labelMedium,
                            color = TvPrimaryWhite
                        )
                    }
                }
            }

            // Bottom bar: Quality picker (optional), Timeline, and Transport Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                if (isQualityMenuOpen) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(TvSurface.copy(alpha = 0.95f))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Quality:",
                            style = MaterialTheme.typography.titleMedium,
                            color = TvSecondaryText
                        )
                        QualityOption.entries.forEachIndexed { idx, option ->
                            val isSelected = option == selectedQuality
                            Button(
                                onClick = {
                                    onAnyInteraction()
                                    onSelectQuality(option)
                                },
                                modifier = if (idx == 0) {
                                    Modifier
                                        .focusRequester(firstQualityOptionFocus)
                                        .focusProperties { down = qualityButtonFocus }
                                } else {
                                    Modifier.focusProperties { down = qualityButtonFocus }
                                },
                                colors = ButtonDefaults.colors(
                                    containerColor = if (isSelected) TvPrimaryRed else TvSurfaceElevated,
                                    contentColor = TvPrimaryWhite,
                                    focusedContainerColor = TvPrimaryWhite,
                                    focusedContentColor = Color.Black
                                ),
                                scale = ButtonDefaults.scale(focusedScale = 1.07f)
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                }

                // Timeline progress bar
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val progress = if (durationMs > 0L) {
                        (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White.copy(alpha = 0.28f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(TvPrimaryRed)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatMillis(currentPositionMs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TvPrimaryWhite
                        )
                        Text(
                            text = formatMillis(durationMs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TvSecondaryText
                        )
                    }
                }

                // Transport + Quality Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                onAnyInteraction()
                                onSeekBackward()
                            },
                            modifier = Modifier
                                .focusRequester(rewindFocus)
                                .focusProperties { right = playPauseFocus },
                            colors = ButtonDefaults.colors(
                                containerColor = TvSurfaceElevated,
                                contentColor = TvPrimaryWhite,
                                focusedContainerColor = TvPrimaryWhite,
                                focusedContentColor = Color.Black
                            ),
                            scale = ButtonDefaults.scale(focusedScale = 1.08f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Button(
                            onClick = {
                                onAnyInteraction()
                                onPlayPause()
                            },
                            modifier = Modifier
                                .focusRequester(playPauseFocus)
                                .focusProperties {
                                    left = rewindFocus
                                    right = forwardFocus
                                },
                            colors = ButtonDefaults.colors(
                                containerColor = TvPrimaryRed,
                                contentColor = Color.White,
                                focusedContainerColor = TvPrimaryWhite,
                                focusedContentColor = Color.Black
                            ),
                            scale = ButtonDefaults.scale(focusedScale = 1.08f)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isPlaying) "Pause" else "Play",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        Button(
                            onClick = {
                                onAnyInteraction()
                                onSeekForward()
                            },
                            modifier = Modifier
                                .focusRequester(forwardFocus)
                                .focusProperties {
                                    left = playPauseFocus
                                    right = qualityButtonFocus
                                },
                            colors = ButtonDefaults.colors(
                                containerColor = TvSurfaceElevated,
                                contentColor = TvPrimaryWhite,
                                focusedContainerColor = TvPrimaryWhite,
                                focusedContentColor = Color.Black
                            ),
                            scale = ButtonDefaults.scale(focusedScale = 1.08f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Forward10,
                                contentDescription = "Forward 10 seconds",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onAnyInteraction()
                            onToggleQualityMenu()
                        },
                        modifier = Modifier
                            .focusRequester(qualityButtonFocus)
                            .focusProperties {
                                left = forwardFocus
                                if (isQualityMenuOpen) up = firstQualityOptionFocus
                            },
                        colors = ButtonDefaults.colors(
                            containerColor = TvSurfaceElevated,
                            contentColor = TvPrimaryWhite,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        ),
                        scale = ButtonDefaults.scale(focusedScale = 1.06f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = "Quality",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Quality: ${selectedQuality.label}",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}

private fun formatMillis(millis: Long): String {
    if (millis <= 0L) return "0:00"
    val totalSeconds = millis / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}
