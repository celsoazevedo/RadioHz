package com.celsoazevedo.radiohz.testing

import android.annotation.SuppressLint
import androidx.mediarouter.media.MediaRouter
import javax.annotation.Priority
import org.robolectric.internal.ClassTracker
import org.robolectric.internal.ShadowProvider

/**
 * Resets AndroidX's router between tests, as Robolectric resets Android's. AndroidX keeps one
 * router for the process, which holds on to Android's; Robolectric clears Android's after each test
 * (`ShadowMediaRouter`), so a router left by one test fails in the next that looks for devices in
 * the same process, on `MediaRouter.sStatic`, which is null by then. Any test that builds the app's
 * graph leaves one, since the graph makes the output that casts with Google's library.
 *
 * It shadows nothing: Robolectric finds it as a service (`META-INF/services`) and calls [reset]
 * around every test, so no test has to ask for it. It goes before Robolectric's own reset, which
 * has priority 0, as AndroidX's router lets go of Android's while it is still there.
 */
@Priority(1)
class MediaRouterReset : ShadowProvider {
    @SuppressLint("RestrictedApi") // Meant for tests of AndroidX's own; there is no other way.
    override fun reset(classTracker: ClassTracker) {
        // Most tests never load the router, and are not made to here.
        if (classTracker.isClassLoaded("androidx.mediarouter.media.MediaRouter")) {
            MediaRouter.resetGlobalRouter()
        }
    }

    override fun getProvidedPackageNames(): Array<String> = emptyArray()

    override fun getShadows(): Collection<Map.Entry<String, String>> = emptyList()
}
