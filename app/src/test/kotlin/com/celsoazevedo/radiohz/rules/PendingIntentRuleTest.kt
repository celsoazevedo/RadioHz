package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/quality.md, components and storage: the app's PendingIntents are immutable, so an app that
 * holds one cannot change where it goes or what it carries.
 *
 * The heuristic, ignoring comments: in main code, every PendingIntent.getActivity, getActivities,
 * getBroadcast, getService and getForegroundService, and every getPendingIntent
 * (TaskStackBuilder's, the platform's or AndroidX's, with a receiver or inside its scope), has
 * FLAG_IMMUTABLE in its arguments; no PendingIntentCompat call asks for a mutable one; no import
 * under another name, import of a function on its own or of all of them, or function reference
 * hides one of those calls; and FLAG_MUTABLE appears nowhere.
 */
class PendingIntentRuleTest {
    @Test
    fun mainCodeMakesOnlyImmutablePendingIntents() {
        assertNoViolations(
            rule = "Main code must make only immutable PendingIntents.",
            fix =
                "Pass PendingIntent.FLAG_IMMUTABLE in the flags, or isMutable = false to " +
                    "PendingIntentCompat (docs/quality.md).",
            violations = SourceTree.mainSources.flatMap { mutableIntents(it, SourceTree.code(it)) },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsMutableIntentsAndAcceptsImmutableOnes() {
        val found =
            listOf(
                "PendingIntent.getActivity(this, 0, intent, 0)",
                "PendingIntent.getService(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT)",
                "PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_MUTABLE)",
                "PendingIntent.getForegroundService(\n    c,\n    0,\n    i,\n    flags,\n)",
                "PendingIntent.getActivities(c, 0, intents, FLAG_IMMUTABLE or FLAG_MUTABLE)",
                "val flags = FLAG_MUTABLE",
                "PendingIntentCompat.getActivity(c, 0, i, 0, true)",
                "PendingIntentCompat.getService(c, 0, i, 0, isMutable = true)",
            )
        found.forEach { assertEquals(it, 1, mutableIntents("Main.kt", it).size) }

        val accepted =
            listOf(
                "PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)",
                "PendingIntent.getService(\n    c,\n    0,\n    i,\n    " +
                    "FLAG_UPDATE_CURRENT or FLAG_IMMUTABLE,\n)",
                "PendingIntentCompat.getActivity(c, 0, i, 0, false)",
                "PendingIntentCompat.getActivity(c, 0, i, 0, isMutable = false)",
            )
        accepted.forEach { assertEquals(it, emptyList<Violation>(), mutableIntents("Main.kt", it)) }
    }

    companion object {
        private val PLATFORM_CALL =
            Regex(
                """\bPendingIntent\s*\.\s*get(Activity|Activities|Broadcast|Service|""" +
                    """ForegroundService)\s*\(|(?<![\w$])(?<!fun )getPendingIntent\s*\(""",
            )
        /** An alias, an import of a function on its own or of them all, or a function reference. */
        private val HIDDEN =
            Regex(
                """\bimport\s+[\w.]*\bPendingIntent(Compat)?(\s+as\b|\s*\.\s*(get\w*|\*))|""" +
                    """\b(PendingIntent(Compat)?|TaskStackBuilder)\s*::\s*\w""",
            )
        private val COMPAT_CALL = Regex("""\bPendingIntentCompat\s*\.\s*get\w+\s*\(""")
        private val MUTABLE = Regex("""\bFLAG_MUTABLE\b""")
        private val IMMUTABLE = Regex("""\bFLAG_IMMUTABLE\b""")
        private val NOT_MUTABLE = Regex("""^(isMutable\s*=\s*)?false$""")

        /** Where [code], the comment-free text of [path], may make a mutable PendingIntent. */
        fun mutableIntents(path: String, code: String): List<Violation> {
            val platform =
                PLATFORM_CALL.findAll(code)
                    .filter { call ->
                        callArguments(code, call.range.last).none {
                            IMMUTABLE.containsMatchIn(it.text)
                        }
                    }
                    .map { it.range.first }
            val compat =
                COMPAT_CALL.findAll(code)
                    .filter { call ->
                        val last = callArguments(code, call.range.last).lastOrNull()?.text
                        last == null || !NOT_MUTABLE.matches(last)
                    }
                    .map { it.range.first }
            val mutable = MUTABLE.findAll(code).map { it.range.first }
            val hidden = HIDDEN.findAll(code).map { it.range.first }
            return (platform + compat + mutable + hidden)
                .sorted()
                .map { violationAt(path, code, it) }
                .distinct()
                .toList()
        }
    }
}
