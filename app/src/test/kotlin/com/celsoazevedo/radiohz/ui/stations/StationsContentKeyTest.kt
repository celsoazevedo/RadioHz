package com.celsoazevedo.radiohz.ui.stations

import org.junit.Assert.fail
import org.junit.Test

/**
 * docs/features/stations.md, filters: after Android ends the app, the home page comes back at the
 * place it was scrolled to. That place is saved under a key that Compose makes from the hashes of
 * the keys around it, the Stations page's content key among them, so the content key must hash the
 * same in the new process. A test that restores the page in its own process cannot show this, as
 * every hash stays as it was; so this asks of the key itself that its hash come from its value.
 */
class StationsContentKeyTest {
    @Test
    fun theContentKeyIsHashedByItsValueAlone() {
        Content.entries.forEach { content ->
            listOf(0, 3).forEach { cleared -> assertHashedByValue(contentKey(content, cleared)) }
        }
    }

    /**
     * Fails unless the hash of [value] comes from its value alone, the same in every process: text,
     * numbers and pairs of them. An enum's hash is the object's own, new in each process, and a
     * pair's hash is made from those of its parts.
     */
    private fun assertHashedByValue(value: Any?) {
        when (value) {
            null,
            is String,
            is Number,
            is Boolean,
            is Char -> Unit
            is Pair<*, *> -> {
                assertHashedByValue(value.first)
                assertHashedByValue(value.second)
            }
            else ->
                fail(
                    "$value (${value.javaClass.name}) in the content key may hash differently " +
                        "in the process Android starts to bring the page back, which would lose " +
                        "the home page's place: key it by text or numbers, as an enum by its name",
                )
        }
    }
}
