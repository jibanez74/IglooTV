package com.igloo.blindpenguincoder.core.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.concurrent.Executor
import kotlinx.coroutines.delay

/** On Android TV TalkBack follows input focus, so screens add reading stops only while it runs. */
@Composable
fun rememberSpokenAccessibilityEnabled(): Boolean {
    val context = LocalContext.current
    val accessibilityManager = remember(context) {
        context.getSystemService(AccessibilityManager::class.java)
    }
    return rememberLiveFlag(
        key = accessibilityManager,
        probe = { accessibilityManager.hasSpokenFeedbackService() },
        subscribe = { changed ->
            if (accessibilityManager == null) return@rememberLiveFlag {}
            val accessibilityStateListener =
                AccessibilityManager.AccessibilityStateChangeListener { changed() }
            accessibilityManager.addAccessibilityStateChangeListener(accessibilityStateListener)
            val servicesStateObserver = object : ContentObserver(
                Handler(Looper.getMainLooper()),
            ) {
                override fun onChange(selfChange: Boolean) {
                    changed()
                }
            }
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                false,
                servicesStateObserver,
            )
            val unsubscribeServices =
                subscribeToServicesState(accessibilityManager, context.mainExecutor, changed)
            val unsubscribe: () -> Unit = {
                accessibilityManager.removeAccessibilityStateChangeListener(
                    accessibilityStateListener,
                )
                context.contentResolver.unregisterContentObserver(servicesStateObserver)
                unsubscribeServices()
            }
            unsubscribe
        },
    )
}

/**
 * Re-read after [settleMs] and on every resume: on the Google TV emulator the callbacks fired
 * before TalkBack had bound, and a change made while the app was away reports nothing.
 */
@Composable
internal fun rememberLiveFlag(
    key: Any?,
    probe: () -> Boolean,
    subscribe: (changed: () -> Unit) -> () -> Unit,
    settleMs: Long = SERVICE_BIND_SETTLE_MS,
): Boolean {
    var value by remember(key) { mutableStateOf(probe()) }
    var changes by remember(key) { mutableIntStateOf(0) }
    DisposableEffect(key) {
        val unsubscribe = subscribe { changes += 1 }
        onDispose { unsubscribe() }
    }
    LaunchedEffect(key, changes) {
        if (changes == 0) return@LaunchedEffect
        value = probe()
        delay(settleMs)
        value = probe()
    }
    LifecycleResumeEffect(key) {
        value = probe()
        onPauseOrDispose { }
    }
    return value
}

/** API 33's direct report of a service binding or unbinding; earlier releases have none. */
private fun subscribeToServicesState(
    accessibilityManager: AccessibilityManager,
    mainExecutor: Executor,
    changed: () -> Unit,
): () -> Unit {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return {}
    val listener = AccessibilityManager.AccessibilityServicesStateChangeListener { changed() }
    accessibilityManager.addAccessibilityServicesStateChangeListener(mainExecutor, listener)
    return { accessibilityManager.removeAccessibilityServicesStateChangeListener(listener) }
}

private fun AccessibilityManager?.hasSpokenFeedbackService(): Boolean =
    this?.isEnabled == true &&
        getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).isNotEmpty()

/** Long enough for TalkBack to finish binding after its settings change is reported. */
private const val SERVICE_BIND_SETTLE_MS = 1_500L

/** Polite: it narrates, never interrupts. A null [text] composes nothing. */
@Composable
internal fun PoliteAnnouncement(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Box(
        modifier = modifier
            .size(1.dp)
            .clearAndSetSemantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = text
            },
    )
}
