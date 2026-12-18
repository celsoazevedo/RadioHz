package com.celsoazevedo.radiohz.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.data.validation.webAddressOrNull
import kotlinx.coroutines.launch

/**
 * Opens [address] in the phone's browser and returns whether it did. Only an address the app's
 * address check accepts, `http` or `https`, is opened (docs/quality.md, network); anything else,
 * and a phone with no app to open it, opens nothing. Whether to offer the link at all is the same
 * check: `webAddressOrNull(address) != null`. A screen opens its links with
 * [rememberWebPageOpener], which says when nothing could open the page.
 */
fun openWebPage(context: Context, address: String): Boolean {
    val checked = webAddressOrNull(address) ?: return false
    return startOtherApp(
        context,
        Intent(Intent.ACTION_VIEW, Uri.parse(checked.toString()))
            .addCategory(Intent.CATEGORY_BROWSABLE),
    )
}

/**
 * Gives the one way a screen opens a web page: the player's Visit website and the links in Help and
 * About. It opens the page as [openWebPage] does, and on a phone with no app to open it says so in
 * the app's snackbar, "This device has no app for opening web pages". Call it with an address the
 * screen offers, which the address check has accepted.
 */
@Composable
fun rememberWebPageOpener(): (address: String) -> Unit {
    val context = LocalContext.current
    val snackbars = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val noBrowser = stringResource(R.string.no_browser)
    return remember(context, snackbars, scope, noBrowser) {
        { address ->
            if (!openWebPage(context, address)) scope.launch { snackbars.showSnackbar(noBrowser) }
        }
    }
}

/**
 * Starts another app's screen for [intent]: a web page, Android's share sheet, a file opened with
 * another app. From a context that is not an activity, such as the application's, the screen gets a
 * task of its own. A phone with no app for it, as one without a browser, is left as it was, and
 * false is returned. A share sheet or a chooser always opens, and says itself when no app can take
 * what is offered.
 */
fun startOtherApp(context: Context, intent: Intent): Boolean {
    if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
