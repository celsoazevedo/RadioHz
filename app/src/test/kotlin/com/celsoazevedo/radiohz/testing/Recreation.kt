package com.celsoazevedo.radiohz.testing

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import org.robolectric.RuntimeEnvironment

/**
 * Recreates the activity, as Android does on rotation, setting [content] in its onCreate as
 * MainActivity does. With [qualifiers], the configuration changes first, as the window's size does
 * on rotation or a resize. Give the same [content] lambda as the first activity was given: Compose
 * keys saved state by the place in the composition, which starts with the content lambda's own key,
 * so content from another lambda would find nothing saved.
 */
fun AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>.recreate(
    content: @Composable () -> Unit,
    qualifiers: String? = null,
) {
    mainClock.autoAdvance = true
    qualifiers?.let { RuntimeEnvironment.setQualifiers(it) }
    val app = ApplicationProvider.getApplicationContext<Application>()
    val setsContent = SetsContentOnCreate { activity ->
        (activity as ComponentActivity).setContent(content = content)
    }
    app.registerActivityLifecycleCallbacks(setsContent)
    try {
        activityRule.scenario.recreate()
    } finally {
        app.unregisterActivityLifecycleCallbacks(setsContent)
    }
    waitForIdle()
}

/** Calls [onCreate] from each activity's onCreate. */
private class SetsContentOnCreate(private val onCreate: (Activity) -> Unit) :
    Application.ActivityLifecycleCallbacks {
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) =
        onCreate(activity)

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
