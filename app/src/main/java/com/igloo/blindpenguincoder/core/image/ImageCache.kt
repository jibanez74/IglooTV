package com.igloo.blindpenguincoder.core.image

import android.content.Context
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Entries are keyed by URL with nothing tying them to a profile, so sign-out clears all of it. */
interface ImageCache {
    suspend fun clear()
}

class CoilImageCache(context: Context) : ImageCache {
    private val appContext = context.applicationContext

    override suspend fun clear() {
        val loader = SingletonImageLoader.get(appContext)
        loader.memoryCache?.clear()
        // Disk work, and the caller is holding the session transition lock.
        withContext(Dispatchers.IO) { loader.diskCache?.clear() }
    }
}
