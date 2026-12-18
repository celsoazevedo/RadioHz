package com.celsoazevedo.radiohz.ui.components

import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.celsoazevedo.radiohz.testing.assertNoTextCutOff
import com.celsoazevedo.radiohz.testing.assertNoWordBroken
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import org.robolectric.annotation.Config

/**
 * Every component in each of its states keeps its text whole on the narrowest phone, 320 dp wide:
 * nothing cut off, no word broken (docs/design-system.md, text length).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "en-rGB-w320dp-h1000dp-xhdpi")
open class ComponentRoomTest(private val case: Case) {
    @get:Rule val compose = createComposeRule()

    @Test
    fun keepsItsTextWhole() {
        compose.showComponents { case.content() }

        compose.assertNoTextCutOff()
        compose.assertNoWordBroken()
    }

    companion object {
        @JvmStatic @Parameters(name = "{0}") fun cases(): List<Array<Any>> = componentParameters()
    }
}

/** The same at 200% text, 320 dp wide. */
@Config(fontScale = 2f) class ComponentRoomLargeTextTest(case: Case) : ComponentRoomTest(case)

/** The same at 200% text, 360 dp wide, the most common phone width. */
@Config(qualifiers = "en-rGB-w360dp-h1000dp-xhdpi", fontScale = 2f)
class ComponentRoomLargeText360Test(case: Case) : ComponentRoomTest(case)

/** The same in the long pseudo-locale, whose text is about 40% longer, 320 dp wide. */
@Config(qualifiers = "en-rXA-w320dp-h1000dp-xhdpi")
class ComponentRoomLongTextTest(case: Case) : ComponentRoomTest(case)

/** The same in the right-to-left pseudo-locale, 320 dp wide. */
@Config(qualifiers = "ar-rXB-w320dp-h1000dp-xhdpi")
class ComponentRoomRightToLeftTest(case: Case) : ComponentRoomTest(case)
