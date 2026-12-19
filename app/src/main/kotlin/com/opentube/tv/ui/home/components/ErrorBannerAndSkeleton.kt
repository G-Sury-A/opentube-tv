package com.opentube.tv.ui.home.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.opentube.tv.ui.theme.TvErrorAccent
import com.opentube.tv.ui.theme.TvErrorBg
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated

@Composable
fun VideoGridSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "skeleton_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton_alpha"
    )

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        userScrollEnabled = false
    ) {
        items(6) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(TvSurface.copy(alpha = alpha))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(TvSurfaceElevated.copy(alpha = alpha))
                )
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.88f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(TvSurfaceElevated.copy(alpha = alpha))
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(TvSurfaceElevated.copy(alpha = alpha))
                    )
                }
            }
        }
    }
}

@Composable
fun ErrorBanner(
    message: String,
    isRateLimited: Boolean,
    onRetry: () -> Unit,
    retryFocusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(TvErrorBg)
            .border(BorderStroke(1.dp, TvErrorAccent.copy(alpha = 0.6f)), RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = TvErrorAccent
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (isRateLimited) {
                        "HTTP 403 / Rate-Limit Error"
                    } else {
                        "Unable to Load Videos"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = TvPrimaryWhite
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TvPrimaryWhite.copy(alpha = 0.85f)
                )
            }
        }

        Spacer(modifier = Modifier.width(16.dp))

        Button(
            onClick = onRetry,
            modifier = Modifier.focusRequester(retryFocusRequester),
            colors = ButtonDefaults.colors(
                containerColor = TvErrorAccent,
                contentColor = Color.Black,
                focusedContainerColor = TvPrimaryWhite,
                focusedContentColor = Color.Black
            ),
            scale = ButtonDefaults.scale(focusedScale = 1.06f)
        ) {
            Text("Retry", style = MaterialTheme.typography.titleMedium)
        }
    }
}
