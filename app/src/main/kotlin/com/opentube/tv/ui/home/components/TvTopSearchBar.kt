package com.opentube.tv.ui.home.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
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
import com.opentube.tv.ui.theme.TvMutedText
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSecondaryText
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated

private val NavTabs = listOf(
    HomeTab.RECOMMENDED,
    HomeTab.TRENDING,
    HomeTab.MUSIC,
    HomeTab.GAMING,
    HomeTab.SUBSCRIPTIONS,
    HomeTab.LIKED,
    HomeTab.HISTORY
)

@Composable
fun TvTopSearchBar(
    activeTab: HomeTab,
    authState: AuthState,
    query: String,
    onSelectTab: (HomeTab) -> Unit,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onRefreshClick: () -> Unit,
    onAccountClick: () -> Unit,
    searchPillFocusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    var isEditing by remember { mutableStateOf(false) }
    val textFieldFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isEditing) {
        if (isEditing) {
            runCatching { textFieldFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Row 1: Brand + Search + Refresh + Google Account button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(width = 38.dp, height = 26.dp)
                        .background(TvPrimaryRed, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "OpenTube TV",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TvPrimaryWhite
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!isEditing) {
                    Surface(
                        onClick = { isEditing = true },
                        modifier = Modifier
                            .width(340.dp)
                            .height(44.dp)
                            .focusRequester(searchPillFocusRequester),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(22.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = TvSurface,
                            contentColor = TvSecondaryText,
                            focusedContainerColor = TvSurfaceElevated,
                            focusedContentColor = TvPrimaryWhite
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = Border(BorderStroke(1.dp, TvBorderSubtle), shape = RoundedCornerShape(22.dp)),
                            focusedBorder = Border(BorderStroke(2.dp, TvFocusRing), shape = RoundedCornerShape(22.dp))
                        ),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "Search",
                                tint = TvSecondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = query.ifBlank { "Search YouTube..." },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (query.isBlank()) TvMutedText else TvPrimaryWhite,
                                maxLines = 1
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .width(340.dp)
                            .height(44.dp)
                            .background(TvSurfaceElevated, RoundedCornerShape(22.dp))
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = TvPrimaryWhite,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "Type search query...",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = TvMutedText
                                    )
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = onQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = TvPrimaryWhite),
                                    cursorBrush = SolidColor(TvPrimaryRed),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            isEditing = false
                                            keyboardController?.hide()
                                            onSubmitSearch()
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(textFieldFocusRequester)
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                            when (keyEvent.key) {
                                                Key.Back, Key.Escape, Key.DirectionDown -> {
                                                    isEditing = false
                                                    keyboardController?.hide()
                                                    true
                                                }
                                                Key.Enter, Key.NumPadEnter -> {
                                                    isEditing = false
                                                    keyboardController?.hide()
                                                    onSubmitSearch()
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                )
                            }
                        }
                    }
                }

                if (query.isNotBlank()) {
                    Button(
                        onClick = {
                            isEditing = false
                            keyboardController?.hide()
                            onQueryChange("")
                            onSelectTab(HomeTab.TRENDING)
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.colors(
                            containerColor = TvSurface,
                            contentColor = TvSecondaryText,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Clear search",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Button(
                    onClick = onRefreshClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    colors = ButtonDefaults.colors(
                        containerColor = TvSurface,
                        contentColor = TvSecondaryText,
                        focusedContainerColor = TvPrimaryWhite,
                        focusedContentColor = Color.Black
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh",
                        modifier = Modifier.size(18.dp)
                    )
                }

                Button(
                    onClick = onAccountClick,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    colors = ButtonDefaults.colors(
                        containerColor = if (authState is AuthState.SignedIn) TvSurfaceElevated else TvPrimaryRed,
                        contentColor = Color.White,
                        focusedContainerColor = TvPrimaryWhite,
                        focusedContentColor = Color.Black
                    )
                ) {
                    if (authState is AuthState.SignedIn && authState.profile.avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = authState.profile.avatarUrl,
                            contentDescription = authState.profile.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = authState.profile.displayName.take(14),
                            style = MaterialTheme.typography.titleMedium
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.AccountCircle,
                            contentDescription = "Account",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (authState is AuthState.SignedIn) authState.profile.displayName.take(14) else "Sign In",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }

        // Row 2: Smooth horizontal TV category & account tabs (natural D-pad traversal)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(NavTabs, key = { it.name }) { tab ->
                val isSelected = tab == activeTab
                Button(
                    onClick = { onSelectTab(tab) },
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    colors = ButtonDefaults.colors(
                        containerColor = if (isSelected) TvPrimaryRed else TvSurface,
                        contentColor = if (isSelected) Color.White else TvSecondaryText,
                        focusedContainerColor = TvPrimaryWhite,
                        focusedContentColor = Color.Black
                    ),
                    scale = ButtonDefaults.scale(focusedScale = 1.06f)
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}
