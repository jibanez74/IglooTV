package com.igloo.blindpenguincoder

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.rules.ExternalResource

internal fun onMain(block: () -> Unit) =
    InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

internal fun <T> readOnMain(read: () -> T): T {
    var value: Result<T>? = null
    onMain { value = runCatching(read) }
    return checkNotNull(value).getOrThrow()
}

class ReleaseOnMainRule : ExternalResource() {

    private val tracked = mutableListOf<Pair<Any, () -> Unit>>()

    fun <T : Any> track(release: (T) -> Unit, build: () -> T): T =
        readOnMain(build).also { built -> tracked += built to { release(built) } }

    fun releaseNow(item: Any) {
        val index = tracked.indexOfFirst { it.first === item }
        check(index >= 0) { "$item is not tracked" }
        onMain(tracked.removeAt(index).second)
    }

    override fun after() {
        onMain { tracked.asReversed().forEach { (_, release) -> release() } }
        tracked.clear()
    }
}
