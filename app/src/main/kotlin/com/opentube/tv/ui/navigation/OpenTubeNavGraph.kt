package com.opentube.tv.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.opentube.tv.OpenTubeApp
import com.opentube.tv.ui.account.AccountScreen
import com.opentube.tv.ui.account.AccountViewModel
import com.opentube.tv.ui.home.HomeScreen
import com.opentube.tv.ui.home.HomeViewModel
import com.opentube.tv.ui.player.PlayerScreen
import com.opentube.tv.ui.player.PlayerViewModel

private object Routes {
    const val HOME = "home"
    const val ACCOUNT = "account"
    const val PLAYER = "player/{videoId}?title={title}&channel={channel}"

    fun playerRoute(videoId: String, title: String, channel: String): String {
        val encodedTitle = Uri.encode(title)
        val encodedChannel = Uri.encode(channel)
        return "player/$videoId?title=$encodedTitle&channel=$encodedChannel"
    }
}

@Composable
fun OpenTubeNavGraph(
    deepLinkVideoId: String? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val navController = rememberNavController()
    val app = LocalContext.current.applicationContext as OpenTubeApp

    LaunchedEffect(deepLinkVideoId) {
        if (!deepLinkVideoId.isNullOrBlank()) {
            navController.navigate(
                Routes.playerRoute(
                    videoId = deepLinkVideoId,
                    title = "",
                    channel = ""
                )
            )
            onDeepLinkConsumed()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.HOME
    ) {
        composable(Routes.HOME) {
            val homeViewModel: HomeViewModel = viewModel(
                factory = HomeViewModel.Factory(
                    streamRepository = app.streamRepository,
                    authRepository = app.googleAuthRepository,
                    accountRepository = app.youTubeAccountRepository,
                    watchHistoryStore = app.watchHistoryStore
                )
            )
            HomeScreen(
                viewModel = homeViewModel,
                onVideoClick = { video ->
                    navController.navigate(
                        Routes.playerRoute(
                            videoId = video.id,
                            title = video.title,
                            channel = video.channelName
                        )
                    )
                },
                onAccountClick = {
                    navController.navigate(Routes.ACCOUNT)
                }
            )
        }

        composable(Routes.ACCOUNT) {
            val accountViewModel: AccountViewModel = viewModel(
                factory = AccountViewModel.Factory(app.googleAuthRepository)
            )
            AccountScreen(
                viewModel = accountViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(
                navArgument("videoId") { type = NavType.StringType },
                navArgument("title") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("channel") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            val videoId = backStackEntry.arguments?.getString("videoId").orEmpty()
            val title = backStackEntry.arguments?.getString("title").orEmpty()
            val channel = backStackEntry.arguments?.getString("channel").orEmpty()

            val playerViewModel: PlayerViewModel = viewModel(
                factory = PlayerViewModel.Factory(
                    appContext = app,
                    streamRepository = app.streamRepository,
                    sponsorBlockRepository = app.sponsorBlockRepository,
                    watchHistoryStore = app.watchHistoryStore
                )
            )

            PlayerScreen(
                videoId = videoId,
                initialTitle = title,
                initialChannel = channel,
                viewModel = playerViewModel,
                onExit = { navController.popBackStack() }
            )
        }
    }
}
