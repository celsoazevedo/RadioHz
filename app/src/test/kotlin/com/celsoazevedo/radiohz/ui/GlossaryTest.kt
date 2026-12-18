package com.celsoazevedo.radiohz.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.celsoazevedo.radiohz.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The app's text keeps to the glossary (docs/text.md, Glossary). */
@RunWith(AndroidJUnit4::class)
class GlossaryTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    /** "Session" is a word for the documents and the code: the app shows the times instead. */
    @Test
    fun noTextShowsTheWordSession() {
        val strings = R.string::class.java.fields.map { resources.getString(it.getInt(null)) }
        val plurals =
            R.plurals::class.java.fields.flatMap { field ->
                listOf(1, 2, 5).map { resources.getQuantityString(field.getInt(null), it) }
            }
        val session = Regex("""\bsessions?\b""", RegexOption.IGNORE_CASE)

        assertEquals(
            emptyList<String>(),
            (strings + plurals).filter { session.containsMatchIn(it) },
        )
    }
}
