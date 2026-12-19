/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.allowHardware
import coil3.request.crossfade
import com.dd3boh.outertune.cache.AppCacheManager
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.subsonic.SubsonicArtworkFetcher
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.CoilBitmapLoader
import com.dd3boh.outertune.utils.LocalArtworkPathKeyer
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class App : Application(), SingletonImageLoader.Factory {
    @Inject
    lateinit var cacheManager: AppCacheManager

    override fun onCreate() {
        super.onCreate()
        AppLogManager.install(this)
        LxSourceRuntime.initialize(this)
        com.dd3boh.outertune.source.kugou.KugouConcept.initialize(this)
        cacheManager.startObserving()

        if (BuildConfig.DEBUG) {
            System.setProperty("kotlinx.coroutines.debug", "on")
        }

        instance = this
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(CoilBitmapLoader.Factory(this@App))
                add(LocalArtworkPathKeyer())
                add(SubsonicArtworkFetcher.Factory())
            }
            .crossfade(true)
            .allowHardware(false)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.3)
                    .build()
            }
            .diskCache {
                // Local images should bypass with DataSource.DISK
                cacheManager.imageDiskCache
            }
            .build()
    }

    companion object {
        lateinit var instance: App
            private set

    }
}
