package com.igloo.blindpenguincoder

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.feature.auth.LocalNetworkPermissionHost

class MainActivity : ComponentActivity() {
    override fun onResume() {
        (application as IglooApplication).container.localNetworkPermission.refresh()
        super.onResume()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before super: the system splash hands off at the first Compose frame to
        // feature/boot/SplashScreen.
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val container = (application as IglooApplication).container
        // Before setContent, synchronously: SessionManager outlives the activity, so a relaunch
        // would otherwise compose the signed-in app and fire its fetches before restoreOnLaunch()
        // re-gates.
        if (savedInstanceState == null) {
            container.localNetworkPermission.onNewHost()
            container.sessionManager.beginLaunch()
        }
        setContent {
            val uiScale by container.uiPreferencesStore.uiScale
                .collectAsStateWithLifecycle(initialValue = UiScale.Standard)
            LocalNetworkPermissionHost(
                coordinator = container.localNetworkPermission,
                uiScale = uiScale,
                onChangeServer = container.sessionManager::requireServerChange,
            ) {
                IglooRoot(container)
            }
        }
    }
}
