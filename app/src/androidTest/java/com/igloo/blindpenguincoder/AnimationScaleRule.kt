package com.igloo.blindpenguincoder

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

// An infinite animation never lets the Compose test clock idle. `animator_duration_scale` is
// global, so it is restored after; an unset value is deleted again, not written back as "1".
class AnimationScaleRule : ExternalResource() {

    private var previous: String? = null

    override fun before() {
        previous = read()
        write("0")
    }

    override fun after() {
        previous?.let(::write) ?: execute("settings delete global $SETTING")
    }

    /** Null when the setting is unset on this device, which is not the same as "1". */
    private fun read(): String? {
        val value = execute("settings get global $SETTING").trim()
        return value.takeUnless { it.isEmpty() || it == "null" }
    }

    private fun write(value: String) {
        execute("settings put global $SETTING $value")
    }

    private fun execute(command: String): String =
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand(command)
            .use { descriptor ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor)
                    .use { it.readBytes().decodeToString() }
            }

    private companion object {
        const val SETTING = "animator_duration_scale"
    }
}
