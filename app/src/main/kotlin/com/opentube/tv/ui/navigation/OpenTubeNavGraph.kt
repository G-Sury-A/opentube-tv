package com.opentube.tv.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.opentube.tv.ui.search.SearchScreen
import com.opentube.tv.ui.search.SearchViewModel
import com.opentube.tv.ui.shorts.ShortsPlayerScreen
import com.opentube.tv.ui.shorts.ShortsPlayerViewModel
import kotlinx.coroutines.launch

private object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val ACCOUNT = "account"
    const val SHORTS = "shorts/{videoId}"
    const val PLAYER = "player/{videoId}?title={title}&channel={channel}"

    fun shortsRoute(videoId: String): String = "shorts/${Uri.encode(videoId)}"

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
    val scope = rememberCoroutineScope()

    // Shared across Home/Search/Shorts so the endless For You feed and pagination cursors stay intact.
    val homeViewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.Factory(
            streamRepository = app.streamRepository,
            authRepository = app.googleAuthRepository,
            accountRepository = app.youTubeAccountRepository,
            watchHistoryStore = app.watchHistoryStore,
            userAffinityStore = app.userAffinityStore
        )
    )
    val authState by homeViewModel.authState.collectAsStateWithLifecycle()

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
                onShortsClick = { shortsQueue, startVideoId ->
                    app.shortsQueueHolder.setQueue(shortsQueue, sourceLabel = "Shorts")
                    navController.navigate(Routes.shortsRoute(startVideoId))
                },
                onSearchClick = {
                    navController.navigate(Routes.SEARCH)
                },
                onAccountClick = {
                    navController.navigate(Routes.ACCOUNT)
                }
            )
        }

        composable(Routes.SEARCH) {
            val searchViewModel: SearchViewModel = viewModel(
                factory = SearchViewModel.Factory(
                    streamRepository = app.streamRepository,
                    suggestionsRepository = app.searchSuggestionsRepository,
                    userAffinityStore = app.userAffinityStore
                )
            )
            SearchScreen(
                viewModel = searchViewModel,
                authState = authState,
                onSelectHomeTab = { tab ->
                    homeViewModel.selectTab(tab, focusGridWhenDone = true)
                    navController.popBackStack(Routes.HOME, inclusive = false)
                },
                onShortsClick = { shortsQueue, startVideoId ->
                    app.shortsQueueHolder.setQueue(shortsQueue, sourceLabel = "Search Shorts")
                    navController.navigate(Routes.shortsRoute(startVideoId))
                },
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
                },
                onOpenShortsFromRail = {
                    val pool = homeViewModel.uiState.value.shortsPool
                    if (pool.isNotEmpty()) {
                        app.shortsQueueHolder.setQueue(pool, sourceLabel = "Shorts")
                        navController.navigate(Routes.shortsRoute(pool.first().id))
                    } else {
                        scope.launch {
                            val fetched = homeViewModel.fetchMoreShortsBatch()
                            if (fetched.isNotEmpty()) {
                                app.shortsQueueHolder.setQueue(fetched, sourceLabel = "Shorts")
                                navController.navigate(Routes.shortsRoute(fetched.first().id))
                            }
                        }
                    }
                }
            )
        }

        composable(
            route = Routes.SHORTS,
            arguments = listOf(navArgument("videoId") { type = NavType.StringType })
        ) { backStackEntry ->
            val startVideoId = backStackEntry.arguments?.getString("videoId").orEmpty()
            val shortsViewModel: ShortsPlayerViewModel = viewModel(
                factory = ShortsPlayerViewModel.Factory(
                    appContext = app,
                    streamRepository = app.streamRepository,
                    userAffinityStore = app.userAffinityStore,
                    shortsQueueHolder = app.shortsQueueHolder
                )
            )
            ShortsPlayerScreen(
                startVideoId = startVideoId,
                viewModel = shortsViewModel,
                onExit = { navController.popBackStack() }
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
                    watchHistoryStore = app.watchHistoryStore,
                    userAffinityStore = app.userAffinityStore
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
