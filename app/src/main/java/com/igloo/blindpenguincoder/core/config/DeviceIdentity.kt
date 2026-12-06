package com.igloo.blindpenguincoder.core.config

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.igloo.blindpenguincoder.BuildConfig

data class DeviceIdentity(
    val name: String,
    val platform: String,
    val appVersion: String,
)

fun deviceIdentity(context: Context): DeviceIdentity = DeviceIdentity(
    name = serverDeviceName(
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME),
        Build.MODEL,
    ),
    platform = "android_tv",
    appVersion = BuildConfig.VERSION_NAME,
)

/** The server trims `device_name`, then answers 400 when it runs past this many UTF-8 bytes. */
private const val MAX_DEVICE_NAME_BYTES = 100

/** The name is user-editable, so a long or multibyte one would otherwise fail pairing. */
internal fun serverDeviceName(settingsName: String?, model: String): String =
    (settingsName?.trim()?.takeIf { it.isNotEmpty() } ?: model.trim())
        .truncateToUtf8Bytes(MAX_DEVICE_NAME_BYTES)
        .trimEnd()

private fun String.truncateToUtf8Bytes(maxBytes: Int): String {
    var bytes = 0
    var end = 0
    while (end < length) {
        val codePoint = codePointAt(end)
        val size = when {
            codePoint < 0x80 -> 1
            codePoint < 0x800 -> 2
            codePoint < 0x10000 -> 3
            else -> 4
        }
        if (bytes + size > maxBytes) break
        bytes += size
        end += Character.charCount(codePoint)
    }
    return substring(0, end)
}
