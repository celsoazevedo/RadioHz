package com.celsoazevedo.radiohz.ui.components

import android.annotation.SuppressLint
import android.view.MotionEvent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.celsoazevedo.radiohz.R
import com.celsoazevedo.radiohz.ui.navigation.LocalFeatures
import com.celsoazevedo.radiohz.ui.theme.RingShape
import com.celsoazevedo.radiohz.ui.theme.TEXT_CONTRAST
import com.celsoazevedo.radiohz.ui.theme.WithFocusRing
import com.celsoazevedo.radiohz.ui.theme.contrast
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * What the app menu's items do. The frame provides them through [LocalAppMenuActions]: Add a
 * station and the other pages open on top of the current one, and Exit asks first while something
 * is recording. [searchDirectory] is Add a station's Search the directory: it opens Stations, as
 * its tab does, with the search bar focused.
 */
class AppMenuActions(
    val addStation: () -> Unit,
    val searchDirectory: () -> Unit,
    val openAlarms: () -> Unit,
    val openSettings: () -> Unit,
    val openHelp: () -> Unit,
    val openAbout: () -> Unit,
    val exit: () -> Unit,
)

/** The app menu's actions, provided by the frame. */
val LocalAppMenuActions =
    staticCompositionLocalOf<AppMenuActions> { error("The app frame provides the app menu") }

/**
 * The requests of Add a station's Search the directory: the frame opens Stations, whose search bar
 * takes the focus on each, which raises the keyboard. Without the frame, none.
 */
val LocalStationSearches = staticCompositionLocalOf<Flow<Unit>> { emptyFlow() }

/**
 * One item of a menu: [text] after [icon], when given; choosing it calls [onClick], which closes
 * the menu. With [selected] not null, it is one choice of the menu's one choice, read as a radio
 * button, the one made filled in the theme's secondary colour with a tick. A [destructive] item, as
 * Delete, is in the error colour at its strongest for the menu's fill, and an [accent] item, as the
 * app menu's Exit, in the accent's, each in a section of its own ([menuItemColour]). Its icon is
 * the circled form where Material Symbols has one (docs/design-system.md, icons).
 */
class MenuEntry(
    val text: String,
    @param:DrawableRes val icon: Int? = null,
    val selected: Boolean? = null,
    val destructive: Boolean = false,
    val accent: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * A menu, as every menu in the app is: Material 3 Expressive's menu, open while [expanded], its
 * [sections] each a rounded group of their items, a small gap between them (Material's
 * `DropdownMenuPopup` and `DropdownMenuGroup`), each group in the theme's tonal colour
 * ([menuFill]), with a quiet edge around it ([menuEdge]) and Material's menu shadow; an empty
 * section is left out, and a section of choices is read as one group. It scrolls when it is taller
 * than the window, with room for the shadow above and below the groups inside the scroll, which
 * clips what it holds at its top and bottom ([MenuShadowRoom]). Back and Escape close it through
 * [onDismissRequest], as Material's does, and so does a touch outside it, but as the finger is
 * lifted, where Material's closes as the touch lands. Android's back gesture begins with a touch
 * outside the menu, at the screen's edge, which Android cancels in the menu's window once it takes
 * the gesture over. Kept open until then, the menu is the window the gesture goes to, and the
 * gesture closes it and nothing else; closed at once, it left the gesture to the page, which went
 * back as well, as on Android 10 and 14 (docs/features/frame-and-navigation.md, how it is built).
 */
@Composable
fun Menu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    sections: List<List<MenuEntry>>,
) {
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier =
            Modifier.verticalScroll(rememberScrollState()).padding(vertical = MenuShadowRoom),
        popupPositionProvider = rememberMenuPlacement(),
    ) {
        ClosesWhenLiftedOutside(onDismissRequest)
        val shown = sections.filter { it.isNotEmpty() }
        shown.forEachIndexed { index, section ->
            if (index > 0) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
            val choices = section.any { it.selected != null }
            DropdownMenuGroup(
                shapes = MenuDefaults.groupShape(index, shown.size),
                containerColor = menuFill(MaterialTheme.colorScheme),
                border = menuEdge(),
                modifier = if (choices) Modifier.selectableGroup() else Modifier,
            ) {
                section.forEachIndexed { at, entry ->
                    MenuEntryItem(entry, MenuDefaults.itemShape(at, section.size).shape)
                }
            }
        }
    }
}

/**
 * Where a menu opens: as Material's menu places it beside its anchor, turning to stay in the
 * window, but up to the window's sides, as Material's `DropdownMenu` does, where its
 * `DropdownMenuPopup` keeps [MaterialSideMargin] from them. So a menu opened at an item's start, at
 * the window's edge, opens there, not on the item's other side. Material's placement is asked in a
 * window as much wider on each side, with the anchor where it is in it, and its answer moved back.
 * The groups are placed where Material places them: it is asked without the room for the shadow
 * above and below them ([MenuShadowRoom]), and the menu opened that much higher.
 */
@Composable
private fun rememberMenuPlacement(): DropdownMenuPopupPositionProvider {
    val material = MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below)
    val density = LocalDensity.current
    val margin = with(density) { MaterialSideMargin.roundToPx() }
    val room = with(density) { MenuShadowRoom.roundToPx() }
    return remember(material, margin, room) {
        object : DropdownMenuPopupPositionProvider {
            override val transformOrigin: TransformOrigin
                get() = material.transformOrigin

            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val place =
                    material.calculatePosition(
                        anchorBounds.translate(margin, 0),
                        IntSize(windowSize.width + 2 * margin, windowSize.height),
                        layoutDirection,
                        IntSize(
                            popupContentSize.width,
                            (popupContentSize.height - 2 * room).coerceAtLeast(0),
                        ),
                    )
                return IntOffset(place.x - margin, place.y - room)
            }
        }
    }
}

/**
 * The fill of each of a menu's groups and of the snackbar in [scheme]: `secondaryContainer`, the
 * theme's tonal colour, a step from the page and the grouped cards, which with Material's menu
 * shadow parts it from what is under it; what is on it is in `onSecondaryContainer`, or in the
 * strongest accent or error colour that reads on it ([menuItemColour]), as at medium and high
 * contrast it is dark in light mode (docs/design-system.md, which colour roles to use).
 */
internal fun menuFill(scheme: ColorScheme): Color = scheme.secondaryContainer

/**
 * The colour of the edge of each of a menu's groups and of the snackbar in [scheme]: `outline` at
 * 30%, a decorative line, as Material draws a card's border, soft but seen in light, dark and pure
 * black, where `outlineVariant` is the fill's own tone in dark mode; the fill and the shadow part
 * it from what is under it, so the line need not keep 3:1 (docs/design-system.md, which colour
 * roles to use).
 */
internal fun menuEdgeColour(scheme: ColorScheme): Color = scheme.outline.copy(alpha = 0.3f)

/** The edge of each of a menu's groups, following its shape, and of the snackbar: 1 dp. */
@Composable
internal fun menuEdge(): BorderStroke =
    BorderStroke(1.dp, menuEdgeColour(MaterialTheme.colorScheme))

/**
 * The text and icon colour of [entry] on the menu's fill in [scheme]: a destructive item in
 * [menuDangerColour], an accent item in [menuAccentColour], any other in `onSecondaryContainer`.
 */
internal fun menuItemColour(entry: MenuEntry, scheme: ColorScheme): Color =
    when {
        entry.destructive -> menuDangerColour(scheme)
        entry.accent -> menuAccentColour(scheme)
        else -> scheme.onSecondaryContainer
    }

/**
 * The theme's accent on the menus' fill in [scheme], for an accent item, as the app menu's Exit,
 * and the snackbar's action: the first of `primary`, `inversePrimary` and `onPrimaryFixed`, the
 * accent's most vivid tones first, that keeps 4.5:1 on the fill, else `onPrimaryContainer`. In the
 * app's themes that is `primary` at standard contrast, `onPrimaryFixed` at medium and
 * `inversePrimary` at high, where `primary` falls to 2.31:1 and 1.54:1 (docs/design-system.md,
 * which colour roles to use).
 */
internal fun menuAccentColour(scheme: ColorScheme): Color =
    strongestOnMenuFill(
        scheme,
        listOf(
            scheme.primary,
            scheme.inversePrimary,
            scheme.onPrimaryFixed,
            scheme.onPrimaryContainer,
        ),
    )

/**
 * The error colour on the menus' fill in [scheme], for a destructive item, as Delete: the first of
 * `error` and `onError` that keeps 4.5:1 on the fill, else `onErrorContainer`. In the app's themes
 * that is `error` at standard contrast and `onError` at medium and high, where `error` falls to
 * 2.31:1 and 1.55:1 (docs/design-system.md, which colour roles to use).
 */
internal fun menuDangerColour(scheme: ColorScheme): Color =
    strongestOnMenuFill(scheme, listOf(scheme.error, scheme.onError, scheme.onErrorContainer))

/**
 * The first of [colours] that keeps text contrast on the menus' fill in [scheme], else the last.
 */
private fun strongestOnMenuFill(scheme: ColorScheme, colours: List<Color>): Color =
    colours.firstOrNull { contrast(it, menuFill(scheme)) >= TEXT_CONTRAST } ?: colours.last()

/** The space Material's `DropdownMenuPopup` keeps from the window's sides (Menu.kt, 1.5.0). */
private val MaterialSideMargin = 8.dp

/**
 * The room above and below a menu's groups for their shadow, inside the menu's scroll, whose clip
 * would cut the shadow at the menu's top and bottom: as deep as Android draws Material's menu
 * shadow (`MenuDefaults.ShadowElevation`, 3 dp) below a group low on the screen, where its light,
 * above the screen, casts it furthest, and as much as Compose's popup keeps around its window for
 * shadows (its 8 dp of elevation).
 */
internal val MenuShadowRoom = 8.dp

/**
 * [entry] as Material's menu item: a choice as a selectable item in [shape], the one made filled in
 * `secondary` with its text, icon and tick in `onSecondary` (where Material's are tertiary, which
 * the app does not use), since the menu's fill is `secondaryContainer`, and its tick marks it too;
 * an action as Material's plain item, which screen readers read as a button alone, where the
 * expressive item, drawn as selectable, would be read as not selected as well; its text and icon in
 * [menuItemColour].
 */
@Composable
private fun MenuEntryItem(entry: MenuEntry, shape: Shape) {
    val icon: (@Composable () -> Unit)? =
        entry.icon?.let { { Icon(painterResource(it), contentDescription = null) } }
    val selected = entry.selected
    val scheme = MaterialTheme.colorScheme
    val colour = menuItemColour(entry, scheme)
    if (selected == null) {
        // Clear of the group's rounded corners, which would cut it, as a selectable item is.
        WithFocusRing(RingShape(corner = 12.dp, sides = 4.dp)) { interactions ->
            DropdownMenuItem(
                text = { Text(entry.text) },
                onClick = entry.onClick,
                leadingIcon = icon,
                colors = MenuDefaults.itemColors(textColor = colour, leadingIconColor = colour),
                interactionSource = interactions,
            )
        }
    } else {
        SelectableDropdownMenuItem(
            selected = selected,
            onClick = entry.onClick,
            text = { Text(entry.text) },
            shapes = MenuDefaults.itemShapes(shape = shape),
            leadingIcon = icon,
            trailingContent =
                if (selected) {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                } else {
                    null
                },
            colors =
                MenuDefaults.selectableItemColors(
                    textColor = colour,
                    containerColor = menuFill(scheme),
                    leadingIconColor = colour,
                    trailingContentColor = colour,
                    selectedContainerColor = scheme.secondary,
                    selectedTextColor = scheme.onSecondary,
                    selectedLeadingIconColor = scheme.onSecondary,
                    selectedTrailingContentColor = scheme.onSecondary,
                ),
            modifier = Modifier.semantics { this.selected = selected },
        )
    }
}

/**
 * In a menu's window: takes a touch that lands outside the menu from the window's own handling,
 * which would close it at once, and calls [onDismissRequest] when that touch is lifted, not when it
 * is cancelled. A touch inside the menu goes to its items, and Android's report of a touch in
 * another window to the window's own handling, which closes the menu. The window's view, the root
 * of the menu's content, gets a touch outside the menu once none of its children has taken it, and
 * its touch listener before its own handling (View.dispatchTouchEvent).
 */
// The listener performs no click: accessibility services close a menu with Back, and the window's
// own handling of a touch outside offers them nothing either.
@SuppressLint("ClickableViewAccessibility")
@Composable
private fun ClosesWhenLiftedOutside(onDismissRequest: () -> Unit) {
    // The view the menu's window was added with: the root of the menu's content.
    val window = LocalView.current.rootView
    val dismiss by rememberUpdatedState(onDismissRequest)
    DisposableEffect(window) {
        var outside = false
        window.setOnTouchListener { view, event ->
            val taken = outside
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    outside =
                        event.x < 0 ||
                            event.y < 0 ||
                            event.x >= view.width ||
                            event.y >= view.height
                    outside
                }
                MotionEvent.ACTION_UP -> {
                    outside = false
                    if (taken) dismiss()
                    taken
                }
                MotionEvent.ACTION_CANCEL -> {
                    outside = false
                    taken
                }
                MotionEvent.ACTION_OUTSIDE -> false
                else -> taken
            }
        }
        onDispose { window.setOnTouchListener(null) }
    }
}

/**
 * Where an item's press-and-hold menu opens (docs/design-system.md, pages): where the item was
 * pressed, for press and hold and for a right-click, or at the item's start, under it, when it was
 * opened from the keyboard or by a screen reader's action. [menuPlace] keeps it for the item, and
 * [ItemMenu] opens there.
 */
@Stable
class MenuPlace {
    /** Where the item is pressed now, in its own pixels, while it is; null while it is not. */
    internal var pressed: Offset? = null

    /** Where the menu opens, in the item's own pixels; null for the item's start. */
    internal var at by mutableStateOf<Offset?>(null)

    /**
     * Takes the place from the press that opens the menu: where the finger or the pointer is now,
     * or the item's start when nothing presses it, as when a key or a screen reader opened it. Call
     * it as the menu opens.
     */
    fun takePress() {
        at = pressed
    }
}

/** A [MenuPlace] for one item. */
@Composable fun rememberMenuPlace(): MenuPlace = remember { MenuPlace() }

/**
 * On an item with a press-and-hold menu, around the item itself: keeps where the item is pressed in
 * [place], for [MenuPlace.takePress], seeing each press before the item does and taking nothing
 * from it; and opens the menu at the item's start with the keyboard's menu key or Shift+F10, by
 * [onOpen], while the item or something in it has the focus.
 */
fun Modifier.menuPlace(place: MenuPlace, onOpen: () -> Unit): Modifier =
    pointerInput(place) {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                place.pressed = down.position
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
                place.pressed = null
            }
        }
        .onKeyEvent { event ->
            val menuKey = event.key == Key.Menu || (event.key == Key.F10 && event.isShiftPressed)
            if (menuKey && event.type == KeyEventType.KeyDown) {
                place.at = null
                onOpen()
            }
            menuKey
        }

/**
 * An item's press-and-hold menu, in the item's box, opening where [place] says: beside the point
 * pressed, on whichever side keeps it in the window, as Material's menu turns from its anchor's
 * edge; or under the item, from its start, when it was opened from the keyboard or by a screen
 * reader. Otherwise a [Menu] of [sections].
 */
@Composable
fun BoxScope.ItemMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    place: MenuPlace,
    sections: List<List<MenuEntry>>,
) {
    val at = place.at
    // The menu's anchor: the point pressed, a box of no size there, or the whole item. Placed from
    // the left, as a press is measured, in either direction of the layout.
    val anchor =
        if (at == null) {
            Modifier.matchParentSize()
        } else {
            Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { at.round() }.size(0.dp)
        }
    Box(anchor) {
        Menu(expanded = expanded, onDismissRequest = onDismissRequest, sections = sections)
    }
}

/**
 * The app menu's sections (docs/features/frame-and-navigation.md): Add a station, Alarms while they
 * are switched on, Settings, Help and About, then Exit in a section of its own, in the theme's
 * accent ([menuItemColour]). [close] closes the menu they are in. A menu with items of its own,
 * such as the player's, has its sections first and these after.
 */
@Composable
fun appMenuSections(close: () -> Unit): List<List<MenuEntry>> {
    val actions = LocalAppMenuActions.current
    fun entry(text: String, icon: Int, action: () -> Unit, accent: Boolean = false) =
        MenuEntry(text, icon, accent = accent) {
            close()
            action()
        }
    return listOf(
        listOfNotNull(
            entry(
                stringResource(R.string.menu_add_station),
                R.drawable.ic_add_circle,
                actions.addStation,
            ),
            if (LocalFeatures.current.alarms) {
                entry(
                    stringResource(R.string.alarms_title),
                    R.drawable.ic_alarm,
                    actions.openAlarms,
                )
            } else {
                null
            },
            entry(
                stringResource(R.string.menu_settings),
                R.drawable.ic_settings,
                actions.openSettings,
            ),
            entry(stringResource(R.string.menu_help), R.drawable.ic_help, actions.openHelp),
            entry(stringResource(R.string.menu_about), R.drawable.ic_info, actions.openAbout),
        ),
        listOf(
            entry(
                stringResource(R.string.menu_exit),
                R.drawable.ic_power_settings_circle,
                actions.exit,
                accent = true,
            ),
        ),
    )
}

/**
 * For a button that opens a menu: tells accessibility services whether the menu is [open], as
 * Android does for whatever expands, by offering Expand while it is closed and Collapse while it is
 * open. TalkBack reads them as collapsed and expanded, and offers them as actions, which open and
 * close the menu through [onOpenChange].
 */
internal fun Modifier.opensMenu(open: Boolean, onOpenChange: (Boolean) -> Unit): Modifier =
    semantics {
        if (open) {
            collapse {
                onOpenChange(false)
                true
            }
        } else {
            expand {
                onOpenChange(true)
                true
            }
        }
    }

/**
 * The three-dot button with the menu it opens. By default the menu holds the app menu's sections;
 * [sections] replaces them, and gets the function that closes the menu. It is labelled "More
 * options"; on a row or card, one of many, give a [contentDescription] that names the item, "More
 * options for the recording of Harbour Jazz from Today, 18:32" (docs/design-system.md, labels). It
 * says whether its menu is open ([opensMenu]). [expanded] holds whether the menu is open: kept by
 * the button where it is drawn unless its caller gives its own, as a page does that draws the
 * button in a different place in each layout, so that the menu stays open when the layout changes.
 */
@Composable
fun MoreOptionsButton(
    modifier: Modifier = Modifier,
    contentDescription: String = stringResource(R.string.more_options),
    expanded: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    sections: @Composable (close: () -> Unit) -> List<List<MenuEntry>> = { appMenuSections(it) },
) {
    var open by expanded
    Box(modifier) {
        IconButton(
            onClick = { open = true },
            shapes = IconButtonDefaults.shapes(),
            Modifier.opensMenu(open) { open = it },
        ) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription)
        }
        Menu(
            expanded = open,
            onDismissRequest = { open = false },
            sections = sections { open = false },
        )
    }
}
