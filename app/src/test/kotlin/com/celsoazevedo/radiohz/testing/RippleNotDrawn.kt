package com.celsoazevedo.radiohz.testing

import android.graphics.Canvas
import android.graphics.drawable.RippleDrawable
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDrawable

/**
 * Material's ripple, and with it a control's pressed state, as every JVM test draws them: not at
 * all (robolectric.properties). On Android, Material draws a touch's ripple, and the layer a
 * control shows while it is pressed, with Android's own `RippleDrawable` (material-ripple 1.13,
 * `Ripple.android.kt`), which animates on Android's clock, not on the clock a test steps a frame at
 * a time; Robolectric moves Android's clock on by a frame or more each time a test waits for the
 * screen or captures it, so how far a ripple has got on a frame depends on how many times the test,
 * and the tests before it, waited and captured. The motion check, which steps through a change a
 * frame at a time, could not tell a ripple from a fault (docs/testing.md, the motion check).
 *
 * So no JVM test, screenshots included, sees a control's pressed layer: one held pressed draws as
 * one not pressed, but for a button's pressed shape, which Material draws itself, and a pressed
 * state that stays after the touch shows only on a device. The hover, focus and drag layers, which
 * Compose draws itself, are drawn, as is everything else the app draws.
 */
@Implements(RippleDrawable::class)
class RippleNotDrawn : ShadowDrawable() {
    @Implementation fun draw(canvas: Canvas) = Unit
}
