package com.opentube.tv.ui.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.opentube.tv.data.auth.AuthState
import com.opentube.tv.ui.theme.TvBackground
import com.opentube.tv.ui.theme.TvBorderSubtle
import com.opentube.tv.ui.theme.TvErrorAccent
import com.opentube.tv.ui.theme.TvMutedText
import com.opentube.tv.ui.theme.TvPrimaryRed
import com.opentube.tv.ui.theme.TvPrimaryWhite
import com.opentube.tv.ui.theme.TvSecondaryText
import com.opentube.tv.ui.theme.TvSurface
import com.opentube.tv.ui.theme.TvSurfaceElevated

@Composable
fun AccountScreen(
    viewModel: AccountViewModel,
    onBack: () -> Unit
) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val clientId by viewModel.clientIdInput.collectAsStateWithLifecycle()
    val clientSecret by viewModel.clientSecretInput.collectAsStateWithLifecycle()
    val isEditingCredentials by viewModel.isEditingCredentials.collectAsStateWithLifecycle()

    val primaryFocus = remember { FocusRequester() }

    LaunchedEffect(authState::class, isEditingCredentials) {
        runCatching { primaryFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(TvBackground)
            .padding(horizontal = 48.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Button(
                    onClick = {
                        viewModel.cancelSignIn()
                        onBack()
                    },
                    colors = ButtonDefaults.colors(
                        containerColor = TvSurfaceElevated,
                        contentColor = TvPrimaryWhite,
                        focusedContainerColor = TvPrimaryWhite,
                        focusedContentColor = Color.Black
                    )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Back", style = MaterialTheme.typography.titleMedium)
                }

                Text(
                    text = "Google Account",
                    style = MaterialTheme.typography.displaySmall,
                    color = TvPrimaryWhite
                )
            }
        }

        // Main card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(TvSurface)
                .border(1.dp, TvBorderSubtle, RoundedCornerShape(20.dp))
                .padding(horizontal = 36.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isEditingCredentials || authState is AuthState.NeedsOAuthConfig) {
                OAuthSetupCard(
                    clientId = clientId,
                    clientSecret = clientSecret,
                    onClientIdChange = viewModel::onClientIdChange,
                    onClientSecretChange = viewModel::onClientSecretChange,
                    onSave = viewModel::saveCredentialsAndContinue,
                    onCancel = {
                        if (isEditingCredentials) viewModel.closeCredentialsEditor() else onBack()
                    },
                    primaryFocus = primaryFocus
                )
            } else {
                when (val state = authState) {
                    is AuthState.SignedIn -> {
                        SignedInCard(
                            activeProfile = state.profile,
                            allAccounts = state.allAccounts,
                            onSwitchAccount = viewModel::switchAccount,
                            onAddAccount = viewModel::startDeviceSignIn,
                            onRemoveAccount = viewModel::removeAccount,
                            onConfigureOAuth = viewModel::openCredentialsEditor,
                            primaryFocus = primaryFocus
                        )
                    }

                    is AuthState.SignedOut -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AccountCircle,
                                contentDescription = null,
                                tint = TvSecondaryText,
                                modifier = Modifier.size(72.dp)
                            )
                            Text(
                                text = "Sign in to sync Subscriptions & Liked Videos",
                                style = MaterialTheme.typography.headlineMedium,
                                color = TvPrimaryWhite
                            )
                            Text(
                                text = "Uses Google's secure TV Device Code flow — scan a QR code on your phone, no password typed on TV.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = TvSecondaryText
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Button(
                                    onClick = viewModel::startDeviceSignIn,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    colors = ButtonDefaults.colors(
                                        containerColor = TvPrimaryRed,
                                        contentColor = Color.White,
                                        focusedContainerColor = TvPrimaryWhite,
                                        focusedContentColor = Color.Black
                                    )
                                ) {
                                    Text("Sign In with Google", style = MaterialTheme.typography.titleMedium)
                                }
                                Button(
                                    onClick = viewModel::openCredentialsEditor,
                                    colors = ButtonDefaults.colors(
                                        containerColor = TvSurfaceElevated,
                                        contentColor = TvPrimaryWhite,
                                        focusedContainerColor = TvPrimaryWhite,
                                        focusedContentColor = Color.Black
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Key,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("OAuth Settings", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }

                    is AuthState.RequestingCode -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            CircularProgressIndicator(color = TvPrimaryRed, modifier = Modifier.size(48.dp))
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.titleLarge,
                                color = TvPrimaryWhite
                            )
                        }
                    }

                    is AuthState.WaitingForUser -> {
                        val qrBitmap = remember(state.deviceCode.verificationUrl) {
                            QrCodeGenerator.generate(state.deviceCode.verificationUrl, 340)
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(48.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.White)
                                        .padding(14.dp)
                                ) {
                                    Image(
                                        bitmap = qrBitmap,
                                        contentDescription = "QR code to sign in",
                                        modifier = Modifier.size(240.dp)
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(
                                    text = "1. Open on your phone or laptop:",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TvSecondaryText
                                )
                                Text(
                                    text = state.deviceCode.verificationUrl,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = TvPrimaryWhite
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "2. Enter this pairing code:",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TvSecondaryText
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(TvSurfaceElevated)
                                        .padding(horizontal = 24.dp, vertical = 14.dp)
                                ) {
                                    Text(
                                        text = state.deviceCode.userCode,
                                        fontSize = 36.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 4.sp,
                                        color = TvPrimaryWhite
                                    )
                                }
                                Text(
                                    text = "Waiting for approval... (${state.secondsRemaining}s remaining)",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TvMutedText
                                )
                                Button(
                                    onClick = viewModel::cancelSignIn,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    colors = ButtonDefaults.colors(
                                        containerColor = TvSurfaceElevated,
                                        contentColor = TvPrimaryWhite,
                                        focusedContainerColor = TvPrimaryWhite,
                                        focusedContentColor = Color.Black
                                    )
                                ) {
                                    Text("Cancel", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }

                    is AuthState.Error -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            Text(
                                text = "Sign-In Error",
                                style = MaterialTheme.typography.headlineMedium,
                                color = TvErrorAccent
                            )
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyLarge,
                                color = TvPrimaryWhite
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Button(
                                    onClick = viewModel::startDeviceSignIn,
                                    modifier = Modifier.focusRequester(primaryFocus),
                                    colors = ButtonDefaults.colors(
                                        containerColor = TvPrimaryRed,
                                        contentColor = Color.White,
                                        focusedContainerColor = TvPrimaryWhite,
                                        focusedContentColor = Color.Black
                                    )
                                ) {
                                    Text("Try Again", style = MaterialTheme.typography.titleMedium)
                                }
                                Button(
                                    onClick = viewModel::openCredentialsEditor,
                                    colors = ButtonDefaults.colors(
                                        containerColor = TvSurfaceElevated,
                                        contentColor = TvPrimaryWhite,
                                        focusedContainerColor = TvPrimaryWhite,
                                        focusedContentColor = Color.Black
                                    )
                                ) {
                                    Text("Edit OAuth Keys", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }

                    AuthState.NeedsOAuthConfig -> Unit
                }
            }
        }
    }
}

@Composable
private fun SignedInCard(
    activeProfile: com.opentube.tv.data.auth.AccountProfile,
    allAccounts: List<com.opentube.tv.data.auth.AccountProfile>,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onRemoveAccount: (String) -> Unit,
    onConfigureOAuth: () -> Unit,
    primaryFocus: FocusRequester
) {
    Column(
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Saved Google Accounts (${allAccounts.size})",
            style = MaterialTheme.typography.headlineMedium,
            color = TvPrimaryWhite
        )

        allAccounts.forEach { profile ->
            val isActive = profile.accountKey == activeProfile.accountKey
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(TvSurfaceElevated)
                    .border(
                        width = if (isActive) 2.dp else 1.dp,
                        color = if (isActive) TvPrimaryRed else TvBorderSubtle,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (profile.avatarUrl.isNotBlank()) {
                        AsyncImage(
                            model = profile.avatarUrl,
                            contentDescription = profile.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.AccountCircle,
                            contentDescription = null,
                            tint = TvPrimaryWhite,
                            modifier = Modifier.size(52.dp)
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isActive) "${profile.displayName}  •  Active" else profile.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            color = TvPrimaryWhite
                        )
                        val meta = listOfNotNull(
                            profile.handle.takeIf { it.isNotBlank() },
                            profile.subscriberCountText.takeIf { it.isNotBlank() }
                        ).joinToString(" • ")
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TvSecondaryText
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!isActive) {
                        Button(
                            onClick = { onSwitchAccount(profile.accountKey) },
                            colors = ButtonDefaults.colors(
                                containerColor = TvPrimaryRed,
                                contentColor = Color.White,
                                focusedContainerColor = TvPrimaryWhite,
                                focusedContentColor = Color.Black
                            )
                        ) {
                            Text("Switch", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Button(
                        onClick = { onRemoveAccount(profile.accountKey) },
                        colors = ButtonDefaults.colors(
                            containerColor = TvSurface,
                            contentColor = TvSecondaryText,
                            focusedContainerColor = TvPrimaryWhite,
                            focusedContentColor = Color.Black
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Remove account",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Remove", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "For You, Subscriptions & Liked Videos update automatically for the active account.",
            style = MaterialTheme.typography.bodyMedium,
            color = TvMutedText
        )

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(
                onClick = onAddAccount,
                modifier = Modifier.focusRequester(primaryFocus),
                colors = ButtonDefaults.colors(
                    containerColor = TvPrimaryRed,
                    contentColor = Color.White,
                    focusedContainerColor = TvPrimaryWhite,
                    focusedContentColor = Color.Black
                )
            ) {
                Text("+ Add Another Account", style = MaterialTheme.typography.titleMedium)
            }
            Button(
                onClick = onConfigureOAuth,
                colors = ButtonDefaults.colors(
                    containerColor = TvSurfaceElevated,
                    contentColor = TvPrimaryWhite,
                    focusedContainerColor = TvPrimaryWhite,
                    focusedContentColor = Color.Black
                )
            ) {
                Text("OAuth Keys", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun OAuthSetupCard(
    clientId: String,
    clientSecret: String,
    onClientIdChange: (String) -> Unit,
    onClientSecretChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    primaryFocus: FocusRequester
) {
    Column(
        modifier = Modifier
            .fillMaxWidth(0.88f)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "One-Time Google OAuth Setup",
            style = MaterialTheme.typography.headlineMedium,
            color = TvPrimaryWhite
        )
        Text(
            text = "1. Open Google Cloud Console → Enable YouTube Data API v3.\n" +
                "2. Create an OAuth Client ID of type \"TVs and Limited Input devices\".\n" +
                "3. Paste your Client ID & Client Secret below (or in core/config/OAuthConfig.kt). Stored encrypted in Android Keystore.",
            style = MaterialTheme.typography.bodyMedium,
            color = TvSecondaryText
        )

        TvLabeledInput(
            label = "OAuth Client ID",
            value = clientId,
            placeholder = "xxxxx.apps.googleusercontent.com",
            onValueChange = onClientIdChange
        )

        TvLabeledInput(
            label = "OAuth Client Secret",
            value = clientSecret,
            placeholder = "GOCSPX-xxxxxxxxxxxx",
            onValueChange = onClientSecretChange
        )

        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(
                onClick = onSave,
                modifier = Modifier.focusRequester(primaryFocus),
                enabled = clientId.isNotBlank() && clientSecret.isNotBlank(),
                colors = ButtonDefaults.colors(
                    containerColor = TvPrimaryRed,
                    contentColor = Color.White,
                    focusedContainerColor = TvPrimaryWhite,
                    focusedContentColor = Color.Black
                )
            ) {
                Text("Save & Sign In with QR", style = MaterialTheme.typography.titleMedium)
            }
            Button(
                onClick = onCancel,
                colors = ButtonDefaults.colors(
                    containerColor = TvSurfaceElevated,
                    contentColor = TvPrimaryWhite,
                    focusedContainerColor = TvPrimaryWhite,
                    focusedContentColor = Color.Black
                )
            ) {
                Text("Back", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun TvLabeledInput(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = TvSecondaryText)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(TvSurfaceElevated)
                .border(1.dp, TvBorderSubtle, RoundedCornerShape(10.dp))
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = TvMutedText)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = TvPrimaryWhite),
                cursorBrush = SolidColor(TvPrimaryRed),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
