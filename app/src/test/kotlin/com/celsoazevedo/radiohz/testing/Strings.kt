package com.celsoazevedo.radiohz.testing

import android.content.Context
import androidx.annotation.StringRes
import androidx.test.core.app.ApplicationProvider

/**
 * The app's string [id] in the test's locale, with [args] put in: for a test in a language the app
 * is translated into, which finds a label by the text the translation gives it.
 */
fun string(@StringRes id: Int, vararg args: Any): String =
    ApplicationProvider.getApplicationContext<Context>().getString(id, *args)
