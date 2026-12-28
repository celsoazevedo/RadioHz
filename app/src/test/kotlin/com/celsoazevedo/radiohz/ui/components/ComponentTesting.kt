package com.celsoazevedo.radiohz.ui.components

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalCursorBlinkEnabled
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.core.app.ApplicationProvider
import com.celsoazevedo.radiohz.data.FakeFavouriteRepository
import com.celsoazevedo.radiohz.data.FavouriteRepository
import com.celsoazevedo.radiohz.data.image.FakeLogoStore
import com.celsoazevedo.radiohz.data.model.Mode
import com.celsoazevedo.radiohz.playback.FakeRadioPlayer
import com.celsoazevedo.radiohz.playback.RadioPlayer
import com.celsoazevedo.radiohz.testing.SampleData
import com.celsoazevedo.radiohz.ui.format.LocalClock
import com.celsoazevedo.radiohz.ui.theme.RadioHzTheme
import com.celsoazevedo.radiohz.ui.theme.SchemeStyle
import java.time.Clock
import java.time.ZoneOffset

/** The clock component tests show times with: [SampleData.NOW], in UTC. */
val TEST_CLOCK: Clock = Clock.fixed(SampleData.NOW, ZoneOffset.UTC)

/** App menu actions that record which were called, by name. */
class RecordedMenuActions {
    val calls = mutableListOf<String>()

    val actions =
        AppMenuActions(
            addStation = { calls += "add station" },
            searchDirectory = { calls += "search directory" },
            openAlarms = { calls += "alarms" },
            openSettings = { calls += "settings" },
            openHelp = { calls += "help" },
            openAbout = { calls += "about" },
            exit = { calls += "exit" },
        )
}

/**
 * Shows [content] as the frame would, in a column: in the app's theme in [style], on a surface,
 * with the logo store's fake loader, the test clock, [menu] as the app menu, the player actions of
 * [player] with their dialog, the favourite actions over [favourites] with their question and
 * messages, and [snackbars] shown at the bottom. A feature's screen tests use it too, with the
 * fakes of their `TestAppGraph`.
 */
fun ComposeContentTestRule.showComponents(
    style: SchemeStyle = SchemeStyle.Light,
    logos: FakeLogoStore = FakeLogoStore(),
    menu: AppMenuActions = RecordedMenuActions().actions,
    snackbars: SnackbarHostState = SnackbarHostState(),
    player: RadioPlayer = FakeRadioPlayer(),
    favourites: FavouriteRepository = FakeFavouriteRepository(),
    content: @Composable () -> Unit,
) {
    setContent {
        RadioHzTheme(
            mode = if (style == SchemeStyle.Light) Mode.Light else Mode.Dark,
            pureBlack = style == SchemeStyle.Black,
        ) {
            CompositionLocalProvider(
                // A field with the focus in a window that has it, as a dialog's, would make its
                // cursor blink for ever, and Compose would never be idle: it shows steady.
                LocalCursorBlinkEnabled provides false,
                LocalClock provides TEST_CLOCK,
                LocalLogoLoader provides logos.imageLoader,
                LocalAppMenuActions provides menu,
                LocalSnackbarHostState provides snackbars,
            ) {
                ProvidePlayerActions(player) {
                    ProvideFavouriteActions(favourites) {
                        Surface {
                            Box {
                                Column { content() }
                                SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter)) {
                                    MessageSnackbar(it)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The text on the clipboard, as the copy button left it; null when it holds none. */
fun clipboardText(): String? {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
    return clip?.getItemAt(0)?.text?.toString()
}
