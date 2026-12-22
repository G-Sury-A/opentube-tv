package com.opentube.tv.ui.home.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.opentube.tv.data.auth.AuthState
import com.opentube.tv.ui.home.HomeTab
import com.opentube.tv.ui.theme.TvBorderSubtle
import com.opentube.tv.ui.theme.TvFocusRing
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSecondaryText
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated

enum class SideRailDestination {
    ACCOUNT,
    SEARCH,
    FOR_YOU,
    TRENDING,
    SHORTS,
    MUSIC,
    GAMING,
    SUBSCRIPTIONS,
    LIKED,
    HISTORY,
    REFRESH
}

fun HomeTab.toRailDestination(): SideRailDestination = when (this) {
    HomeTab.RECOMMENDED -> SideRailDestination.FOR_YOU
    HomeTab.TRENDING -> SideRailDestination.TRENDING
    HomeTab.MUSIC -> SideRailDestination.MUSIC
    HomeTab.GAMING -> SideRailDestination.GAMING
    HomeTab.SUBSCRIPTIONS -> SideRailDestination.SUBSCRIPTIONS
    HomeTab.LIKED -> SideRailDestination.LIKED
    HomeTab.HISTORY -> SideRailDestination.HISTORY
    HomeTab.SEARCH -> SideRailDestination.SEARCH
}

@Composable
fun TvSideNavRail(
    activeDestination: SideRailDestination,
    authState: AuthState,
    onSelectTab: (HomeTab) -> Unit,
    onSearchClick: () -> Unit,
    onShortsClick: () -> Unit,
    onAccountClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onMoveRightToContent: () -> Boolean,
    activeItemFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    onRailFocusChanged: (Boolean) -> Unit = {}
) {
    var isRailExpanded by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(
        targetValue = if (isRailExpanded) 216.dp else 68.dp,
        animationSpec = tween(durationMillis = 160),
        label = "rail_width"
    )

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(railWidth)
            .background(Color(0xFF0E1118))
            .onFocusChanged { focusState ->
                isRailExpanded = focusState.hasFocus
                onRailFocusChanged(focusState.hasFocus)
            }
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionRight) {
                    onMoveRightToContent()
                } else {
                    false
                }
            }
            .padding(horizontal = 10.dp, vertical = 12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        horizontalAlignment = Alignment.Start
    ) {
        // Brand mark
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 34.dp, height = 24.dp)
                    .background(TvPrimaryRed, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "OpenTube TV",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
            AnimatedVisibility(
                visible = isRailExpanded,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(80))
            ) {
                Row {
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "OpenTube",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TvPrimaryWhite,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Account entry
        RailAccountItem(
            authState = authState,
            expanded = isRailExpanded,
            selected = activeDestination == SideRailDestination.ACCOUNT,
            onClick = onAccountClick,
            modifier = if (activeDestination == SideRailDestination.ACCOUNT) {
                Modifier.focusRequester(activeItemFocusRequester)
            } else {
                Modifier
            }
        )

        Spacer(modifier = Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(TvBorderSubtle.copy(alpha = 0.6f))
        )
        Spacer(modifier = Modifier.height(2.dp))

        val entries = listOf(
            RailEntry(SideRailDestination.SEARCH, "Search", Icons.Filled.Search, onSearchClick),
            RailEntry(SideRailDestination.FOR_YOU, "For You", Icons.Filled.AutoAwesome) {
                onSelectTab(HomeTab.RECOMMENDED)
            },
            RailEntry(SideRailDestination.TRENDING, "Home", Icons.Filled.Home) {
                onSelectTab(HomeTab.TRENDING)
            },
            RailEntry(SideRailDestination.SHORTS, "Shorts", Icons.Filled.Whatshot, onShortsClick),
            RailEntry(SideRailDestination.MUSIC, "Music", Icons.Filled.LibraryMusic) {
                onSelectTab(HomeTab.MUSIC)
            },
            RailEntry(SideRailDestination.GAMING, "Gaming", Icons.Filled.SportsEsports) {
                onSelectTab(HomeTab.GAMING)
            },
            RailEntry(SideRailDestination.SUBSCRIPTIONS, "Subs", Icons.Filled.Subscriptions) {
                onSelectTab(HomeTab.SUBSCRIPTIONS)
            },
            RailEntry(SideRailDestination.LIKED, "Liked", Icons.Filled.ThumbUp) {
                onSelectTab(HomeTab.LIKED)
            },
            RailEntry(SideRailDestination.HISTORY, "History", Icons.Filled.History) {
                onSelectTab(HomeTab.HISTORY)
            }
        )

        entries.forEach { entry ->
            val isSelected = entry.destination == activeDestination
            RailNavItem(
                label = entry.label,
                icon = entry.icon,
                selected = isSelected,
                expanded = isRailExpanded,
                onClick = entry.onClick,
                modifier = if (isSelected) Modifier.focusRequester(activeItemFocusRequester) else Modifier
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(TvBorderSubtle.copy(alpha = 0.6f))
        )
        Spacer(modifier = Modifier.height(2.dp))

        RailNavItem(
            label = "Refresh",
            icon = Icons.Filled.Refresh,
            selected = false,
            expanded = isRailExpanded,
            onClick = onRefreshClick
        )
    }
}

private data class RailEntry(
    val destination: SideRailDestination,
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@Composable
private fun RailAccountItem(
    authState: AuthState,
    expanded: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = if (authState is AuthState.SignedIn) {
        authState.profile.displayName.ifBlank { "Account" }
    } else {
        "Sign In"
    }

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) TvPrimaryRed.copy(alpha = 0.25f) else TvSurface.copy(alpha = 0.7f),
            contentColor = TvPrimaryWhite,
            focusedContainerColor = TvPrimaryWhite,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(1.5.dp, TvFocusRing), shape = RoundedCornerShape(10.dp))
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (authState is AuthState.SignedIn && authState.profile.avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = authState.profile.avatarUrl,
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.AccountCircle,
                    contentDescription = label,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(80))
            ) {
                Row {
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun RailNavItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) TvPrimaryRed else Color.Transparent,
            contentColor = if (selected) Color.White else TvSecondaryText,
            focusedContainerColor = TvPrimaryWhite,
            focusedContentColor = Color.Black
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(1.5.dp, TvFocusRing), shape = RoundedCornerShape(10.dp))
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(20.dp)
            )
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(80))
            ) {
                Row {
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
