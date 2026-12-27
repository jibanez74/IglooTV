package com.igloo.blindpenguincoder

import android.app.Application
import android.content.Context
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.igloo.blindpenguincoder.core.image.createIglooImageLoader

class IglooApplication : Application(), SingletonImageLoader.Factory {
    val container by lazy { IglooAppContainer(this) }

    // §6.3: Compose 1.13 repeats the accessibility-focus event on every scroll tick, and TalkBack for
    // TV clicks and starts reading the card again on each one.
    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate() {
        super.onCreate()
        AndroidComposeUiFlags.isScrollAccessibilityFocusEventEnabled = false
    }

    override fun newImageLoader(context: Context): ImageLoader =
        createIglooImageLoader(context, container.credentials, container.serverUrlProvider, container.localNetworkPermission)
}
