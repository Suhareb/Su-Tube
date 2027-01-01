package com.decio.skipii

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import org.schabi.newpipe.extractor.NewPipe

class SkipiiApplication : Application(), ImageLoaderFactory {

    /** The Shorts feed, players and bank: one per process, outliving any window. */
    val shorts by lazy { ShortsState(this, kotlinx.coroutines.MainScope()) }

    override fun onCreate() {
        super.onCreate()
        // Before anything that could crash, so its stack trace is kept (Settings › About › Crash report).
        CrashLog.install(this)
        // First: everything below may already word something (str()).
        AppLanguage.init(this)
        NewPipe.init(NewPipeDownloader.instance)
        // The iOS client only adds HLS livestream formats; Skipii plays VOD, so skip that request.
        org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor.setFetchIosClient(false)
        ThemeSettings.init(this)
        Look.init(this)
        AppFont.init(this)
        HomeFeed.init(this)
        Inbox.init(this)
        CommentPrefs.init(this)
        CommentTranslation.init(this)
        NavGlass.init(this)
        WatchedFilter.init(this)
        BackgroundPlay.init(this)
        BarPrefs.init(this)
        PostsSetting.init(this)
        ActivityAlerts.init(this)
        QualityPreference.init(this)
        PlaybackSpeed.init(this)
        AudioOnly.init(this)
        PlayerControls.init(this)
        AudioTracks.init(this)
        TvSessions.init(this)
        FullscreenZoom.init(this)
        FullscreenSwipes.init(this)
        Looks.init(this)
        FullscreenControls.init(this)
        SeekStep.init(this)
        ChaptersStayOpen.init(this)
        AutoPip.init(this)
        LiveControls.init(this)
        CaptionSettings.init(this)
        CaptionTranslator.refresh()
        SearchHistory.init(this)
        ResumeStore.init(this)
        SavedSession.init(this)
        Account.init(this)
        Bells.init(this)
        NewVideos.schedule(this)
        SponsorBlock.init(this)
        ShortsSetting.init(this)
        ShortsBank.init(this)
        Downloads.init(this)
        Ambient.init(this)
        Haptics.init(this)
        MotionPrefs.init(this)
        HomePreview.init(this)
        AutoplayNext.init(this)
        EndScreens.init(this)
        Region.init(this)
        HomeMode.init(this)
        WatchSync.context = this
        AppUpdate.init(this)
        // Objects that hold Compose state are first touched here, on the main thread and outside any composition.
        // Created for the first time inside one, a state can't be read from another snapshot afterwards (the
        // "created after the snapshot was taken" crash that BotCheck.waiting hit on opening the player).
        listOf<Any?>(BotCheck.waiting, Inbox.unread, RecentWatched.version, WatchSync.status, PlaylistContext.current, BarPrefs.expandedByDefault, PostsFeed.items, PostsFeed.loading, PostsSetting.enabled, ActivityAlerts.enabled, HistorySections.version)
        // Stream URLs are bound to the network they were fetched on: forget them on a switch.
        getSystemService(android.net.ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : android.net.ConnectivityManager.NetworkCallback() {
                private var last: android.net.Network? = null
                /** Whether the connection was working (YouTube reachable) the last time we looked. */
                private var working = true
                override fun onAvailable(network: android.net.Network) {
                    if (last != null && last != network) StreamCache.invalidateAll()
                    last = network
                }

                override fun onLost(network: android.net.Network) {
                    if (network == last) working = false
                }

                override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                    val ok = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    // Back online (the connection now works, having not): a video that failed for want of it tries again.
                    if (ok && !working) {
                        ConnectionRetry.connectionBack()
                        NewVideos.checkNow(this@SkipiiApplication, 0L)
                    }
                    working = ok
                }
            },
        )
    }

    // Thumbnails are in every list and the player; a short crossfade replaces pop-in.
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .crossfade(180)
        // Animated GIFs and WebPs (GIFs in comments).
        .components {
            if (android.os.Build.VERSION.SDK_INT >= 28) add(coil.decode.ImageDecoderDecoder.Factory()) else add(coil.decode.GifDecoder.Factory())
        }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .build()
}
