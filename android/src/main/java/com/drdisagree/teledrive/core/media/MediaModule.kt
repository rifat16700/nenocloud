package com.drdisagree.teledrive.core.media

import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.request.allowHardware
import coil3.request.crossfade
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

@UnstableApi
val mediaModule = module {
    single {
        val ctx = androidContext()
        ImageLoader.Builder(ctx)
            .components {
                add(ThumbnailFetcherFactory(get<ThumbnailStore>()))
                add(Keyer<ThumbnailModel> { data, _: Options -> thumbnailCacheKey(data.fileId) })
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(ctx, 0.12)
                    .build()
            }
            .allowHardware(true)
            .crossfade(160)
            .build()
    }
    singleOf(::AndroidThumbnailStore) bind ThumbnailStore::class
    singleOf(::AndroidChannelPhotoPreparer) bind ChannelPhotoPreparer::class
    singleOf(::AndroidMediaMetadataExtractor) bind MediaMetadataExtractor::class
    factoryOf(::TelegramDataSourceFactory)
    single<ThumbnailMemoryCache> { CoilThumbnailMemoryCache(get()) }
    single { PipController(androidContext()) }
}
