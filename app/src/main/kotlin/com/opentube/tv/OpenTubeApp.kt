package com.opentube.tv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.opentube.tv.core.config.InnerTubeConfig
import com.opentube.tv.core.network.NetworkModule
import com.opentube.tv.core.network.NewPipeDownloaderImpl
import com.opentube.tv.core.update.AppUpdateChecker
import com.opentube.tv.core.update.RemoteConfigUpdater
import com.opentube.tv.data.account.YouTubeAccountRepository
import com.opentube.tv.data.auth.GoogleAuthRepository
import com.opentube.tv.data.auth.TokenStore
import com.opentube.tv.data.extractor.InnerTubeFallbackClient
import com.opentube.tv.data.extractor.NewPipeStreamRepository
import com.opentube.tv.data.extractor.SearchSuggestionsRepository
import com.opentube.tv.data.extractor.StreamRepository
import com.opentube.tv.data.history.UserAffinityStore
import com.opentube.tv.data.history.WatchHistoryStore
import com.opentube.tv.data.shorts.ShortsQueueHolder
import com.opentube.tv.data.sponsorblock.SponsorBlockRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization

class OpenTubeApp : Application(), SingletonImageLoader.Factory {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var streamRepository: StreamRepository
        private set

    lateinit var sponsorBlockRepository: SponsorBlockRepository
        private set

    lateinit var tokenStore: TokenStore
        private set

    lateinit var googleAuthRepository: GoogleAuthRepository
        private set

    lateinit var youTubeAccountRepository: YouTubeAccountRepository
        private set

    lateinit var watchHistoryStore: WatchHistoryStore
        private set

    lateinit var userAffinityStore: UserAffinityStore
        private set

    lateinit var searchSuggestionsRepository: SearchSuggestionsRepository
        private set

    lateinit var shortsQueueHolder: ShortsQueueHolder
        private set

    lateinit var remoteConfigUpdater: RemoteConfigUpdater
        private set

    lateinit var appUpdateChecker: AppUpdateChecker
        private set

    override fun onCreate() {
        super.onCreate()

        // Apply cached remote InnerTube overrides immediately before any network calls.
        remoteConfigUpdater = RemoteConfigUpdater(
            context = this,
            client = NetworkModule.okHttpClient,
            json = NetworkModule.json
        )
        remoteConfigUpdater.applyCachedConfig()

        appUpdateChecker = AppUpdateChecker(
            context = this,
            client = NetworkModule.okHttpClient,
            json = NetworkModule.json
        )

        val downloader = NewPipeDownloaderImpl(NetworkModule.okHttpClient)
        NewPipe.init(
            downloader,
            Localization(InnerTubeConfig.resolvedCountryCode(), InnerTubeConfig.LANGUAGE_CODE)
        )

        val innerTubeFallback = InnerTubeFallbackClient(
            client = NetworkModule.okHttpClient,
            json = NetworkModule.json
        )
        streamRepository = NewPipeStreamRepository(innerTubeFallback)
        sponsorBlockRepository = SponsorBlockRepository(
            client = NetworkModule.okHttpClient,
            json = NetworkModule.json
        )

        tokenStore = TokenStore(this)
        googleAuthRepository = GoogleAuthRepository(
            client = NetworkModule.okHttpClient,
            json = NetworkModule.json,
            tokenStore = tokenStore
        )
        youTubeAccountRepository = YouTubeAccountRepository(
            client = NetworkModule.okHttpClient,
            json = NetworkModule.json,
            authRepository = googleAuthRepository
        )
        watchHistoryStore = WatchHistoryStore(
            context = this,
            json = NetworkModule.json
        )
        userAffinityStore = UserAffinityStore(
            context = this,
            json = NetworkModule.json
        )
        userAffinityStore.seedFromWatchHistoryIfEmpty(watchHistoryStore.history.value)
        searchSuggestionsRepository = SearchSuggestionsRepository(
            client = NetworkModule.okHttpClient,
            json = NetworkModule.json
        )
        shortsQueueHolder = ShortsQueueHolder()

        // Clean stale update APKs, refresh InnerTube overrides, and check for newer releases asynchronously.
        appScope.launch {
            appUpdateChecker.cleanupStaleDownloads()
            remoteConfigUpdater.refreshFromRemote()
            appUpdateChecker.checkForUpdates()
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { NetworkModule.okHttpClient }))
            }
            .build()
    }
}
