package com.celsoazevedo.radiohz.testing

import android.os.Looper
import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlin.coroutines.ContinuationInterceptor
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.Shadows.shadowOf

/**
 * Gives each test a working `AndroidUiDispatcher.Main`, through which paged lists present their
 * pages (`collectAsLazyPagingItems`). It is one dispatcher for every test in the JVM, and it posts
 * a task only when none is waiting, then waits for that task to run (AndroidUiDispatcher.dispatch,
 * Compose UI 1.13). When a test ends with such a task posted, Robolectric clears it from the
 * looper, and the dispatcher waits for it for ever: every later paged list stays Loading. So before
 * the test this forgets what an earlier test left waiting, and after it, once the compose rule has
 * torn the screen down, it runs what is left on the main looper. The fields are Compose's own; if
 * one is renamed, this fails loudly.
 *
 * Every test class that shows a paged list uses it around the compose rule:
 * `RuleChain.outerRule(UiDispatcherReset()).around(compose)`, and inside the data rig where the
 * screen reads the real database (`data.DataTestRig`), so that what it runs reads an open one.
 */
class UiDispatcherReset : TestRule {
    override fun apply(base: Statement, description: Description) =
        object : Statement() {
            override fun evaluate() {
                forgetWaitingTasks()
                try {
                    base.evaluate()
                } finally {
                    shadowOf(Looper.getMainLooper()).idle()
                }
            }
        }

    private fun forgetWaitingTasks() {
        val dispatcher = AndroidUiDispatcher.Main[ContinuationInterceptor] as AndroidUiDispatcher
        val lock = checkNotNull(field("lock").get(dispatcher))
        synchronized(lock) {
            (field("toRunTrampolined").get(dispatcher) as MutableCollection<*>).clear()
            (field("toRunOnFrame").get(dispatcher) as MutableCollection<*>).clear()
            field("scheduledTrampolineDispatch").setBoolean(dispatcher, false)
            field("scheduledFrameDispatch").setBoolean(dispatcher, false)
        }
    }

    private fun field(name: String) =
        AndroidUiDispatcher::class.java.getDeclaredField(name).apply { isAccessible = true }
}
