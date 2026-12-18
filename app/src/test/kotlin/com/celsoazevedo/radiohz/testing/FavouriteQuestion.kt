package com.celsoazevedo.radiohz.testing

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import com.celsoazevedo.radiohz.R

/**
 * Fails unless the question before a favourite is removed (docs/features/favourites.md) is open,
 * about the station whose name, as it goes into the sentence, is [name].
 */
fun ComposeTestRule.assertRemoveQuestion(name: String) {
    onNode(hasText("Remove from favourites?") and hasAnyAncestor(isDialog())).assertIsDisplayed()
    onNode(hasText("$name will be removed from your favourites.") and hasAnyAncestor(isDialog()))
        .assertIsDisplayed()
}

/** Fails if the question before a removal is open. */
fun ComposeTestRule.assertNoRemoveQuestion() {
    onNode(hasText("Remove from favourites?") and hasAnyAncestor(isDialog())).assertDoesNotExist()
}

/**
 * Answers the question before a removal: Remove, or Cancel when not [remove], in the language the
 * test runs in.
 */
fun ComposeTestRule.answerRemoveQuestion(remove: Boolean = true) {
    onNode(
            hasText(string(if (remove) R.string.remove else R.string.cancel)) and
                hasClickAction() and
                hasAnyAncestor(isDialog()),
        )
        .performClick()
    waitForIdle()
}
