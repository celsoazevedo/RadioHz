package com.celsoazevedo.radiohz.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * docs/design-system.md, motion: every animation in the app takes its spec from the one object
 * `Motion` (ui/theme/Motion.kt), built on Material 3's motion, so that the whole app moves alike.
 *
 * The heuristic, over the main sources under ui/ other than Motion.kt, ignoring comments and the
 * text of string literals:
 * - nothing builds a spec, an easing, a decay, a bounds transform or a transition of its own, or
 *   one of Android's view animators, reads Material's motion scheme other than through
 *   `Motion.scheme`, or imports an animation API under another name ([specsBuilt]);
 * - each call of an animation API gives each of its specs, by name or in its place, as an
 *   expression that starts with `Motion.`; `animateItem` may also be given null, which switches
 *   that animation off ([specsNotFromMotion]). The APIs: the visibility, content and cross-fade
 *   composables, the `animate*AsState` functions, the modifiers that animate size, items and
 *   entering and leaving, `animate` and `animateTo`, a transition's own animations
 *   (`Transition.animateFloat` and its kin, and an infinite transition's), `animateDecay`, the
 *   scrolls that animate, `animateBounds`, and shared elements and bounds. A lazy list's or grid's
 *   `animateScrollToItem` takes no spec, so it is refused. The one stated exception
 *   (docs/design-system.md, motion): a pager's `animateScrollToPage` given no spec, the pager's own
 *   spring for a tap on a tab.
 *
 * A spec passed through a value that holds it is refused, even one that holds a Motion spec: the
 * check reads text, so it cannot tell where the value comes from. Pass `Motion.x` in the call.
 *
 * Material's components animate by themselves, and their code is not in the app, so a call of one
 * is not checked, whatever its parameters are called.
 */
class MotionRuleTest {
    @Test
    fun animationsTakeTheirSpecsFromMotion() {
        assertNoViolations(
            rule = RULE,
            fix = FIX,
            violations = uses().map { it.violation() },
        )
    }

    /** Proves that the check finds what it should and accepts what it should. */
    @Test
    fun theCheckFindsOwnSpecsAndAcceptsMotion() {
        val built =
            listOf(
                "val s = tween<Float>(300)",
                "val s = androidx.compose.animation.core.tween<Float>(300)",
                "val s = spring<Dp>(dampingRatio = 1f)",
                "val s = keyframes { 0f at 0 }",
                "val s = keyframesWithSpline { 0f at 0 }",
                "val s = snap<Float>()",
                "val s = repeatable(3, animation = a)",
                "val s = infiniteRepeatable(a)",
                "val s = TweenSpec<Float>(300)",
                "val s = SpringSpec<Float>()",
                "val k = Spring.StiffnessLow",
                "val e = CubicBezierEasing(0.2f, 0f, 0f, 1f)",
                "val e = LinearEasing",
                "val e = FastOutSlowInEasing",
                "val e = LinearOutSlowInEasing",
                "val e = FastOutLinearInEasing",
                "val e = EaseInOutCubic",
                "val e = EaseOut",
                "val e = Easing { it * it }",
                "val s = Motion.fade(durationMillis = 300)",
                "val s = Motion.fade(delayMillis = 100)",
                "val t = fadeIn()",
                "val t = slideInVertically { it }",
                "val t = slideOut { IntOffset(0, it.height) }",
                "val t = expandVertically()",
                "val t = expandVertically { it }",
                "val t = shrinkHorizontally()",
                "val t = scaleOut()",
                "val t = Motion.appear togetherWith Motion.disappear",
                "val t = ContentTransform(Motion.appear, Motion.disappear)",
                "val s = SizeTransform(clip = false)",
                "val scheme = MotionScheme.standard()",
                "val scheme = MotionScheme.expressive()",
                "val s = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()",
                "import androidx.compose.animation.core.tween as t",
                "import androidx.compose.animation.AnimatedVisibility as Shown",
                "import androidx.compose.material3.MotionScheme as Scheme",
                "import com.example.Other as Motion",
                // Decays, bounds transforms and Android's view animators.
                "val d = exponentialDecay<Float>()",
                "val d = splineBasedDecay<Float>(density)",
                "val d = rememberSplineBasedDecay<Float>()",
                "val b = BoundsTransform { _, _ -> Motion.spatial() }",
                "val a = ValueAnimator.ofFloat(0f, 1f)",
                "val a = ObjectAnimator.ofFloat(view, alpha, 1f)",
                "val set = AnimatorSet()",
            )
        built.forEach {
            assertEquals("Not found in: $it", 1, specsBuilt("Example.kt", code(it)).size)
        }

        val notFromMotion =
            listOf(
                "AnimatedVisibility(visible = shown) { Text(name) }",
                "AnimatedVisibility(shown, enter = Motion.appear) { Text(name) }",
                "AnimatedVisibility(shown, Modifier, Motion.appear, gone) { Text(name) }",
                "AnimatedVisibility(\n    visible = shown,\n    enter = Motion.expand,\n" +
                    "    exit = collapse,\n) {\n    Text(name)\n}",
                // The trailing lambda is the content, not the transition.
                "AnimatedContent(targetState = page) { Motion.fadeThrough() }",
                "AnimatedContent(page, transitionSpec = { fadeThrough() }) { Page(it) }",
                "AnimatedContent<Int>(page, Modifier, { through }) { Page(it) }",
                "transition.AnimatedContent(Modifier, { inPlace }) { Page(it) }",
                "Crossfade(targetState = icon) { Icon(it) }",
                "Crossfade(icon, Modifier, quick) { Icon(it) }",
                "transition.Crossfade(Modifier, quick) { Icon(it) }",
                "val a by animateFloatAsState(target)",
                "val a by animateFloatAsState(target, spec)",
                "val a by animateDpAsState(target, animationSpec = spec)",
                "val a by animateColorAsState(\n    targetValue = colour,\n" +
                    "    label = \"tint\",\n)",
                "val a by animateValueAsState(v, Dp.VectorConverter, spec)",
                // Positionally, animateValueAsState's spec is third: the second is the converter.
                "val a by animateValueAsState(v, Motion.spatial())",
                "Modifier.animateContentSize()",
                "Modifier.animateContentSize(spec)",
                "Modifier.animateItem()",
                "Modifier.animateItem(placementSpec = null)",
                "Modifier.animateItem(fadeInSpec = null, placementSpec = spec, fadeOutSpec = null)",
                "Modifier.animateEnterExit(enter = Motion.riseIn)",
                "animate(0f, 1f) { value, _ -> offset = value }",
                "animate(0f, 1f, velocity, spec) { value, _ -> offset = value }",
                "offset.animateTo(1f)",
                // Motion named in a comment does not count.
                "AnimatedVisibility(shown, exit = Motion.disappear) { Text(name) } " +
                    "// enter = Motion.appear",
                "Modifier.animateContentSize(/* Motion.spatial() */)",
                // A value that holds a Motion spec is refused: pass Motion.x in the call.
                "val spec = Motion.spatial<Float>()\nval a by animateFloatAsState(target, spec)",
                // A transition's own animations, with their spec left out or given otherwise.
                "val a by updateTransition(on).animateFloat { if (it) 1f else 0f }",
                "val a by transition.animateDp(label = \"x\") { if (it) 8.dp else 0.dp }",
                "val a by transition.animateColor({ quick }) { colourOf(it) }",
                "val a by transition.animateValue(Dp.VectorConverter, { quick }) { 0.dp }",
                "val a by rememberInfiniteTransition().animateFloat(0f, 1f, repeat)",
                "val a by pulse.animateFloat(0f, 1f, animationSpec = repeat)",
                // A decay, and a scroll given a spec of its own or none that Motion can give.
                "offset.animateDecay(velocity, decay)",
                "animateDecay(0f, velocity, decay) { value, _ -> offset = value }",
                "scrollState.animateScrollTo(0, quick)",
                "listState.animateScrollBy(100f)",
                "pagerState.animateScrollToPage(page, animationSpec = quick)",
                "listState.animateScrollToItem(0)",
                // Bounds and shared elements, which spring by default.
                "Modifier.animateBounds(this)",
                "Modifier.animateBounds(lookaheadScope = this, boundsTransform = quick)",
                "Modifier.animateBounds(this, Modifier, quick)",
                "Modifier.sharedElement(rememberSharedContentState(key), animatedVisibilityScope = this)",
                "Modifier.sharedBounds(state, this, enter = Motion.appear, exit = Motion.disappear)",
                "Modifier.sharedBounds(state, this, Motion.appear, Motion.disappear, quick)",
                "Modifier.sharedElementWithCallerManagedVisibility(state, visible)",
            )
        notFromMotion.forEach {
            assertEquals("Not found in: $it", 1, specsNotFromMotion("Example.kt", code(it)).size)
        }

        val accepted =
            listOf(
                "AnimatedVisibility(shown, enter = Motion.appear, exit = Motion.disappear) { }",
                "AnimatedVisibility(shown, Modifier, Motion.expand, Motion.collapse) { }",
                "AnimatedVisibility(\n    visible = shown,\n    enter = Motion.expand,\n" +
                    "    exit = Motion.collapse,\n) {\n    Text(name)\n}",
                "AnimatedVisibility(shown, enter = Motion.appear + Motion.expand, " +
                    "exit = com.celsoazevedo.radiohz.ui.theme.Motion.disappear) { }",
                "AnimatedContent(page, transitionSpec = { Motion.fadeThrough() }) { Page(it) }",
                "AnimatedContent(\n    targetState = status,\n" +
                    "    transitionSpec = { Motion.inPlace() },\n    label = \"status\",\n" +
                    ") {\n    Text(it)\n}",
                "transition.AnimatedContent(Modifier, { Motion.inPlace() }) { Page(it) }",
                "Crossfade(icon, Modifier, Motion.fastEffects()) { Icon(it) }",
                "Crossfade(icon, animationSpec = Motion.fastEffects()) { Icon(it) }",
                "transition.Crossfade(Modifier, Motion.fastEffects()) { Icon(it) }",
                "val a by animateFloatAsState(target, Motion.effects())",
                "val a by animateDpAsState(target, animationSpec = Motion.spatial())",
                "val a by animateColorAsState(colour, Motion.effects(), label = \"tint\")",
                "val a by animateValueAsState(v, Dp.VectorConverter, Motion.spatial())",
                "Modifier.animateContentSize(Motion.spatial())",
                "Modifier.animateContentSize(animationSpec = Motion.spatial())",
                "Modifier.animateItem(fadeInSpec = null, placementSpec = Motion.spatial(), " +
                    "fadeOutSpec = null)",
                "Modifier.animateItem(Motion.effects(), Motion.spatial(), Motion.fastEffects())",
                "Modifier.animateEnterExit(enter = Motion.riseIn, exit = Motion.sinkOut)",
                "animate(0f, 1f, velocity, Motion.spatial()) { value, _ -> offset = value }",
                "offset.animateTo(1f, Motion.spatial())",
                "offset.animateTo(1f, animationSpec = Motion.scheme.fastSpatialSpec())",
                "MaterialTheme(colorScheme = colours, motionScheme = Motion.scheme) { Content() }",
                "NavDisplay(stack, transitionSpec = pageTransition(tabOf, direction, distance))",
                "val t = EnterTransition.None",
                "fun fade(): AnimatedContentTransitionScope<Int>.() -> ContentTransform = { x }",
                // Material's components animate by themselves.
                "DropdownMenu(expanded, onDismissRequest = close) { Item() }",
                "Switch(checked, onCheckedChange = toggle)",
                "SnackbarHost(hostState)",
                "ModalBottomSheet(onDismissRequest = close, sheetState = sheet) { Content() }",
                // The one stated exception: a tap on a tab scrolls the pager with its own spring.
                "pagerState.animateScrollToPage(page)",
                "pagerState.animateScrollToPage(page, animationSpec = Motion.spatial())",
                "val a by transition.animateFloat({ Motion.effects() }) { if (it) 1f else 0f }",
                "val a by transition.animateFloat(transitionSpec = { Motion.effects() }) { 0f }",
                "val a by transition.animateValue(Dp.VectorConverter, { Motion.spatial() }) { x }",
                "val a by pulse.animateFloat(0f, 1f, Motion.repeat())",
                "scrollState.animateScrollTo(0, Motion.spatial())",
                "Modifier.animateBounds(this, boundsTransform = Motion.bounds)",
                "Modifier.animateBounds(this, Modifier, Motion.bounds)",
                "Modifier.sharedElement(state, this, Motion.bounds)",
                "Modifier.sharedBounds(state, this, Motion.appear, Motion.disappear, Motion.bounds)",
                "Modifier.sharedElementWithCallerManagedVisibility(state, shown, Motion.bounds)",
                "listState.animateScrollBy(100f, animationSpec = Motion.spatial())",
                "fun content(scope: AnimatedVisibilityScope) = Unit",
                "private suspend fun animateTo(target: Float) = Unit",
                "view.animate().alpha(0f)",
                "val moving = playing && ValueAnimator.areAnimatorsEnabled()",
                // Durations that are not animations.
                "LaunchedEffect(key) { delay(2.seconds) }",
                "val timeout = 5.seconds",
                "val refreshMillis = 300L",
                "delay(timeMillis = 500)",
                "if (durationMillis == 0L) return",
                // Imports alone, comments and strings.
                "import androidx.compose.animation.core.LinearEasing",
                "import androidx.compose.animation.AnimatedVisibility",
                "// AnimatedVisibility(shown) moves with tween(300) and LinearEasing",
                "Text(\"tween(300) and AnimatedVisibility(shown)\")",
            )
        accepted.forEach {
            assertEquals(
                "Wrongly found in: $it",
                emptyList<MotionUse>(),
                motionUses("Ui.kt", code(it)),
            )
        }
    }

    @Test
    fun theCheckCoversUiOnlyAndLeavesMotionItself() {
        val code = code("val s = tween<Float>(300)\nModifier.animateContentSize()")
        assertEquals(2, motionUses("${UI}player/PlayerMotion.kt", code).size)
        assertEquals(emptyList<MotionUse>(), motionUses(MOTION, code))
        assertTrue(inScope("${UI}RadioHzApp.kt"))
        assertTrue(inScope("${UI}favourites/FavouritesScreen.kt"))
        assertFalse(inScope("app/src/main/kotlin/com/celsoazevedo/radiohz/playback/PlayerState.kt"))
        assertFalse(inScope("app/src/main/kotlin/com/celsoazevedo/radiohz/data/DataGraph.kt"))
    }

    /** A use of motion that breaks the rule: where it is, the call as written, and why. */
    data class MotionUse(val path: String, val line: Int, val call: String, val reason: String) {
        fun violation() = Violation(path, line, "$call: $reason")
    }

    companion object {
        private const val UI = "app/src/main/kotlin/com/celsoazevedo/radiohz/ui/"

        /** The one home of the app's motion, exempt from the rule it serves. */
        const val MOTION = "${UI}theme/Motion.kt"

        private const val RULE =
            "Every animation takes its specs from Motion: outside ui/theme/Motion.kt, nothing " +
                "builds a spec, an easing or a transition, or reads Material's motion scheme, " +
                "and each animation call passes each of its specs as Motion.something."

        private const val FIX =
            "Take the spec from Motion (ui/theme/Motion.kt, docs/design-system.md, motion): pass " +
                "Motion.x itself in the call, not a value that holds it, and add to Motion what " +
                "it lacks. In animateItem, null switches one of its animations off."

        /** Whether the rule reads the main source at [path]. */
        fun inScope(path: String) = path.startsWith(UI)

        /** Every use in main code that breaks the rule. */
        private fun uses(): List<MotionUse> =
            SourceTree.mainSources.filter(::inScope).flatMap {
                motionUses(it, code(SourceTree.read(it)))
            }

        /** Every use in [code], the text of [path] as [code] gives it, that breaks the rule. */
        fun motionUses(path: String, code: String): List<MotionUse> =
            if (path == MOTION) {
                emptyList()
            } else {
                (specsBuilt(path, code) + specsNotFromMotion(path, code)).sortedBy { it.line }
            }

        /** [source] without comments or the text of string literals. */
        private fun code(source: String) = codeOf(source, blankStrings = true)

        /**
         * Where [code] builds a spec, an easing or a transition, reads Material's motion scheme, or
         * imports an animation API under another name. An import of a name is not a use of it.
         */
        fun specsBuilt(path: String, code: String): List<MotionUse> {
            val built =
                BUILT.findAll(code)
                    .filterNot { onImportLine(code, it.range.first) }
                    .map { use(path, code, it, "builds its own spec, easing or transition") }
            val scheme =
                SCHEME.findAll(code).map {
                    use(path, code, it, "reads Material's motion scheme, which only Motion reads")
                }
            val aliases =
                ALIAS.findAll(code).map {
                    use(path, code, it, "imports an animation API under another name")
                }
            return (built + scheme + aliases).sortedBy { it.line }.toList()
        }

        /**
         * Where a call of an animation API in [code] leaves out one of its specs, or gives one that
         * does not start with `Motion.` (or null, for animateItem).
         */
        fun specsNotFromMotion(path: String, code: String): List<MotionUse> =
            ANIMATION_CALL.findAll(code)
                .mapNotNull { call ->
                    val name = call.groupValues[1].ifEmpty { call.groupValues[2] }
                    val receiver = hasReceiver(code, call.range.first)
                    if ((name == "animate" && receiver) || declared(code, call.range.first)) {
                        return@mapNotNull null
                    }
                    if (name == "animateScrollToItem") {
                        return@mapNotNull use(path, code, call, "takes no spec, so not Motion's")
                    }
                    // A transition's animation may be called with its target lambda alone.
                    val arguments =
                        if (call.value.endsWith("(")) callArguments(code, call.range.last)
                        else emptyList()
                    val wrong =
                        specsOf(name, receiver, arguments).mapNotNull { spec ->
                            val value = spec.valueIn(arguments)
                            when {
                                value == null -> "${spec.name} is not given"
                                FROM_MOTION.containsMatchIn(value) -> null
                                spec.nullable && value == "null" -> null
                                else -> "${spec.name} is not taken from Motion"
                            }
                        }
                    // The pager's own spring, for a tap on a tab.
                    if (name == "animateScrollToPage" && wrong.all { it.endsWith("not given") }) {
                        return@mapNotNull null
                    }
                    if (wrong.isEmpty()) null else use(path, code, call, wrong.joinToString("; "))
                }
                .toList()

        /**
         * A spec parameter: its [name], its place among the arguments, and whether null is allowed.
         */
        private class Spec(val name: String, val index: Int, val nullable: Boolean = false) {
            /** Its argument's text in [arguments]: given by name, or else in its place unnamed. */
            fun valueIn(arguments: List<Argument>): String? {
                arguments.forEach { argument ->
                    NAMED.find(argument.text)?.let { named ->
                        if (named.groupValues[1] == name) {
                            return argument.text.substring(named.range.last + 1).trim()
                        }
                    }
                }
                return arguments.getOrNull(index)?.text?.takeUnless { NAMED.containsMatchIn(it) }
            }
        }

        /**
         * The spec parameters of the animation API [name], from its signatures in Compose
         * (animation 1.13 and foundation 1.13), called with [arguments]. Shared elements and
         * animateBounds take their bounds' spec as a BoundsTransform, which Motion must give.
         * Called on a transition ([receiver]), AnimatedContent and Crossfade take no target state,
         * so their specs come one place earlier. The generic overload of `animate`, which takes a
         * converter first, must name its spec. A transition's animation takes its spec first, after
         * the converter for `animateValue`; an infinite transition's takes it after its initial and
         * target values, and is told apart by them, or by its spec's name.
         */
        private fun specsOf(
            name: String,
            receiver: Boolean,
            arguments: List<Argument>,
        ): List<Spec> {
            val shift = if (receiver) 1 else 0
            val converter = if (name == "animateValue") 1 else 0
            val infinite =
                arguments.any { NAMED.find(it.text)?.groupValues?.get(1) == "animationSpec" } ||
                    arguments.count { !NAMED.containsMatchIn(it.text) } >= 3 + converter
            return when {
                name in TRANSITION_ANIMATIONS ->
                    if (infinite) listOf(Spec("animationSpec", 2 + converter))
                    else listOf(Spec("transitionSpec", converter))
                name == "animateDecay" -> listOf(Spec("animationSpec", if (receiver) 1 else 2))
                name == "animateScrollBy" || name == "animateScrollTo" ->
                    listOf(Spec("animationSpec", 1))
                name == "animateScrollToPage" -> listOf(Spec("animationSpec", 2))
                name == "AnimatedVisibility" -> listOf(Spec("enter", 2), Spec("exit", 3))
                name == "AnimatedContent" -> listOf(Spec("transitionSpec", 2 - shift))
                name == "Crossfade" -> listOf(Spec("animationSpec", 2 - shift))
                name == "animateValueAsState" -> listOf(Spec("animationSpec", 2))
                name.endsWith("AsState") -> listOf(Spec("animationSpec", 1))
                name == "animateContentSize" -> listOf(Spec("animationSpec", 0))
                name == "animateItem" ->
                    listOf(
                        Spec("fadeInSpec", 0, nullable = true),
                        Spec("placementSpec", 1, nullable = true),
                        Spec("fadeOutSpec", 2, nullable = true),
                    )
                name == "animateEnterExit" -> listOf(Spec("enter", 0), Spec("exit", 1))
                name == "animate" -> listOf(Spec("animationSpec", 3))
                name == "animateTo" -> listOf(Spec("animationSpec", 1))
                name == "animateBounds" -> listOf(Spec("boundsTransform", 2))
                name == "sharedElement" || name == "sharedElementWithCallerManagedVisibility" ->
                    listOf(Spec("boundsTransform", 2))
                name == "sharedBounds" ->
                    listOf(Spec("enter", 2), Spec("exit", 3), Spec("boundsTransform", 4))
                else -> error("No specs known for $name")
            }
        }

        private fun use(path: String, code: String, match: MatchResult, reason: String): MotionUse {
            val start = match.range.first
            val head = match.value.collapsed()
            val call =
                if (match.value.endsWith("(")) {
                    head +
                        callArguments(code, match.range.last).joinToString(", ", postfix = ")") {
                            it.text.collapsed()
                        }
                } else {
                    head
                }
            return MotionUse(path, code.substring(0, start).count { it == '\n' } + 1, call, reason)
        }

        private fun String.collapsed() = trim().replace(Regex("""\s+"""), " ")

        /** Whether what starts at [offset] in [code] is called on a receiver: `x.name(`. */
        private fun hasReceiver(code: String, offset: Int) =
            code.substring(0, offset).trimEnd().endsWith('.')

        /** Whether the name at [offset] in [code] is being declared, as `fun animateTo(`. */
        private fun declared(code: String, offset: Int) =
            DECLARATION.containsMatchIn(code.substring(code.lastIndexOf('\n', offset) + 1, offset))

        private fun onImportLine(code: String, offset: Int) =
            code
                .substring(code.lastIndexOf('\n', offset) + 1, offset)
                .trimStart()
                .startsWith("import ")

        /** Type arguments after a function's name, as in `tween<IntOffset>(`. */
        private const val TYPES = """(?:\s*<[^()\n]*>)?"""

        private val BUILT =
            Regex(
                listOf(
                        """\b(?:tween|spring|snap|repeatable|infiniteRepeatable)$TYPES\s*\(""",
                        """\bkeyframes(?:WithSpline)?$TYPES\s*[({]""",
                        """\b(?:Spring|Tween|Snap|Keyframes|KeyframesWithSpline|Repeatable|""" +
                            """InfiniteRepeatable)Spec$TYPES\s*\(""",
                        """\bSpring\s*\.\s*\w+""",
                        """\b(?:CubicBezierEasing|PathEasing)\s*\(""",
                        """\bEasing\s*\{""",
                        """\b(?:Linear|FastOutSlowIn|LinearOutSlowIn|FastOutLinearIn)Easing\b""",
                        """\bEase(?:In|Out|InOut)?(?:Sine|Quad|Cubic|Quart|Quint|Expo|Circ|""" +
                            """Back|Elastic|Bounce)?\b""",
                        """\b(?:durationMillis|delayMillis)\s*=(?!=)""",
                        """\b(?:fade|scale)(?:In|Out)\s*\(""",
                        """\bslide(?:In|Out)(?:Horizontally|Vertically)?\s*[({]""",
                        """\bexpand(?:In|Horizontally|Vertically)\s*[({]""",
                        """\bshrink(?:Out|Horizontally|Vertically)\s*[({]""",
                        """\b(?:ContentTransform|SizeTransform)\s*\(""",
                        """\btogetherWith\b""",
                        """\b(?:exponentialDecay|splineBasedDecay|rememberSplineBasedDecay)""" +
                            """$TYPES\s*\(""",
                        """\bBoundsTransform\s*\{""",
                        """\b(?:ValueAnimator|ObjectAnimator)\s*\.\s*of\w*\s*\(|""" +
                            """\b(?:ValueAnimator|ObjectAnimator|AnimatorSet)\s*\(""",
                    )
                    .joinToString("|"),
            )
        private val SCHEME =
            Regex(
                """\bMotionScheme\s*\.\s*(?:standard|expressive)\s*\(\s*\)|""" +
                    """\bMaterialTheme\s*\.\s*motionScheme\b""",
            )
        private val ALIAS =
            Regex(
                """^[ \t]*import\s+(?:androidx\.compose\.animation\.[\w.]+|""" +
                    """androidx\.compose\.material3\.MotionScheme)\s+as\s+\w+|""" +
                    """^[ \t]*import\s+[\w.]+\s+as\s+Motion\b""",
                RegexOption.MULTILINE,
            )
        /** A transition's own animations, and an infinite transition's. */
        private val TRANSITION_ANIMATIONS =
            listOf("Float", "Dp", "Color", "Int", "IntOffset", "IntSize", "Offset", "Size", "Rect")
                .map { "animate$it" } + "animateValue"

        private val ANIMATION_CALL =
            Regex(
                """(?<!\w)(?:(AnimatedVisibility|AnimatedContent|Crossfade|animate\w*AsState|""" +
                    """animateContentSize|animateItem|animateEnterExit|animateTo|animateDecay|""" +
                    """animateScrollBy|animateScrollToPage|animateScrollToItem|animateScrollTo|""" +
                    """animateBounds|sharedElementWithCallerManagedVisibility|sharedElement|""" +
                    """sharedBounds|animate)$TYPES\s*\(|(""" +
                    TRANSITION_ANIMATIONS.joinToString("|") +
                    """)$TYPES\s*[({])""",
            )
        private val NAMED = Regex("""^(\w+)\s*=(?!=)""")
        private val FROM_MOTION =
            Regex("""^\{?\s*(?:com\.celsoazevedo\.radiohz\.ui\.theme\.)?Motion\s*\.""")
        private val DECLARATION = Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?$""")
    }
}
