package com.opentube.tv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.opentube.tv.core.config.InnerTubeConfig
import com.opentube.tv.core.network.NetworkModule
import com.opentube.tv.core.network.NewPipeDownloaderImpl
import com.opentube.tv.data.account.YouTubeAccountRepository
import com.opentube.tv.data.auth.GoogleAuthRepository
import com.opentube.tv.data.auth.TokenStore
import com.opentube.tv.data.extractor.InnerTubeFallbackClient
import com.opentube.tv.data.extractor.NewPipeStreamRepository
import com.opentube.tv.data.extractor.StreamRepository
import com.opentube.tv.data.history.WatchHistoryStore
import com.opentube.tv.data.sponsorblock.SponsorBlockRepository
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.localization.Localization

class OpenTubeApp : Application(), SingletonImageLoader.Factory {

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

    override fun onCreate() {
        super.onCreate()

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
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { NetworkModule.okHttpClient }))
            }
            .build()
    }
}
