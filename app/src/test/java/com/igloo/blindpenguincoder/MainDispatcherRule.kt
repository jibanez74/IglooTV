package com.igloo.blindpenguincoder

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.coroutines.CoroutineContext
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Cancels [newScope]'s scopes after the class's `@After`: a leaked SessionManager scope keeps
 * collecting auth events into the next test class. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    private val scopes = mutableListOf<CoroutineScope>()
    private val closers = mutableListOf<() -> Unit>()

    fun newScope(context: CoroutineContext = UnconfinedTestDispatcher()): CoroutineScope =
        CoroutineScope(context).also { scopes += it }

    /** A view model's scope is not runTest's child, so an unfinished load would still be on
     * `Dispatchers.Main` when the next class calls setMain. */
    fun closeAfter(close: () -> Unit) {
        closers += close
    }

    override fun starting(description: Description) {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    override fun finished(description: Description) {
        closers.forEach { it() }
        closers.clear()
        scopes.forEach { it.cancel() }
        scopes.clear()
        Dispatchers.resetMain()
    }
}
