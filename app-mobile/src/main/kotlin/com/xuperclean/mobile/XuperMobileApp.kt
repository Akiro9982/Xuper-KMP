package com.xuperclean.mobile

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.request.crossfade
import com.xuperclean.mobile.net.NetProvider
import com.xuperclean.mobile.update.AppUpdates
import kotlinx.coroutines.Dispatchers

/**
 * Application móvil: mismo criterio de gama baja que la app TV.
 * Mismo OkHttpClient (DNS DoH) compartido entre portal, imágenes y player.
 */
class XuperMobileApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        AppUpdates.init(this)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(NetProvider.okHttpClient))
            }
            .memoryCache {
                MemoryCache.Builder().maxSizePercent(context, 0.25).build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("poster_cache"))
                    .maxSizeBytes(128L * 1024 * 1024)
                    .build()
            }
            .allowRgb565(true)
            .crossfade(false)
            // Igual que TV: en un móvil modesto no conviene que media fila de
            // pósters se decodifique a la vez mientras se hace scroll.
            .fetcherCoroutineContext(Dispatchers.IO.limitedParallelism(4))
            .decoderCoroutineContext(Dispatchers.IO.limitedParallelism(2))
            .build()
}