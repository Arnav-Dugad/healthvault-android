package io.github.arnavdugad.healthvault

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import io.github.arnavdugad.healthvault.data.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test

/** Walks through the real app with the invented family. */
class ScreensTest {
    @get:Rule val ui = createEmptyComposeRule(); private lateinit var scene: ActivityScenario<MainActivity>
    companion object { @BeforeClass @JvmStatic fun load() { fresh(); runBlocking { parts.sample.load() } } }
    @Before fun open() { runBlocking { parts.settings.update { it.copy(onboarded = true, theme = ThemeMode.LIGHT) }; parts.people.select(null); parts.lock.removeLock(); parts.lock.unlock() }; scene = ActivityScenario.launch(MainActivity::class.java); wait("Needs you") }
    @After fun close() { scene.close(); shell("wm size reset"); shell("settings put system font_scale 1.0") }

    private fun wait(t: String, seconds: Long = 12) = ui.waitUntil("“$t” should appear", seconds * 1000) { ui.onAllNodes(hasText(t, true) or hasContentDescription(t, true)).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(t: String) { val m = (hasText(t) or hasContentDescription(t)) and hasClickAction(); ui.waitUntil("“$t” to tap", 12_000) { ui.onAllNodes(m).fetchSemanticsNodes().isNotEmpty() }; ui.onAllNodes(m).onFirst().performClick() }
    private fun toMore(t: String) { ui.onAllNodes(hasScrollAction()).fetchSemanticsNodes(); ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(t)); /* the row may lie under the bar */ ui.onAllNodes(hasText(t) and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick) }
    private fun back() = scene.onActivity { it.onBackPressedDispatcher.onBackPressed() }

    /** Everything that can be tapped is large enough and has a name. */
    private fun check(where: String) {
        val nodes = ui.onAllNodes(hasClickAction()).fetchSemanticsNodes(); assertTrue(where, nodes.isNotEmpty())
        val least = with(ui.density) { 47.5.dp.toPx() }
        for (n in nodes) { val c = n.config; fun words(x: androidx.compose.ui.semantics.SemanticsNode): Boolean = !x.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() || !x.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() || x.config.getOrNull(SemanticsProperties.EditableText) != null || x.children.any(::words)
            assertTrue("$where: a button without a name at ${n.boundsInRoot}", words(n)); val t = n.touchBoundsInRoot; assertTrue("$where: “${c.getOrNull(SemanticsProperties.Text) ?: c.getOrNull(SemanticsProperties.ContentDescription)}” is only ${t.width}×${t.height}", t.height >= least && t.width >= least || n.boundsInRoot.height < n.size.height) }
    }
    @Test fun everyTabOpens() { for ((t, w) in listOf("Records" to "Starred", "Health" to "Measured at home", "Family" to "Kavita Example", "More" to "Papers and money", "Home" to "Needs you")) { tap(t); wait(w); check(t) } }
    @Test fun everyPlaceUnderMoreOpens() {
        for ((t, w) in listOf("Medicines" to "Today", "Visits" to "Coming up", "Vaccines" to "Given", "Doctors" to "Dr. Nisha Sample", "Timeline" to "2026", "Emergency card" to "Before you make a card", "Expenses" to "What for", "Insurance" to "Example Health Insurance", "PDF for a doctor" to "What it contains", "Ask" to "Ask your records anything")) { tap("More"); wait("Papers and money"); toMore(t); wait(w); check(t); back() }
    }
    /** The words come from a script here; everything around them is the real thing. */
    @Test fun anAnswerLeadsToItsSource() { runBlocking { parts.ai.pretend(io.github.arnavdugad.healthvault.ai.Brain.QUICK) { _, _, _, _ -> { t, _, _, hear -> val n = Regex("\\[(\\d+)] (?:Dev, )?HbA1c[^:]*: ([\\d.]+) %").find(t); val a = if (n == null) "KIND|OTHER" else "The HbA1c was ${n.groupValues[2]} % [${n.groupValues[1]}].\nNEXT: How did it change? | What is HbA1c?"; hear(a); a } } }
        try { tap("Ask about the records"); wait("What would you like to know?"); check("Ask"); ui.onNode(hasSetTextAction()).performTextInput("How is the HbA1c of Dev?"); tap("Ask"); wait("From these records"); wait("How did it change?"); wait("Written on this phone"); check("An answer"); tap("Record 1"); wait("Lab range") } finally { runBlocking { parts.ai.pretend(null, null) } } }
    /** A spoken question, a spoken answer, and a thank you that ends it. Ears, mouth and words are played; the conversation is the real one. */
    @Test fun aConversationIsHeardAnsweredAndEnded() { shell("pm grant ${app.packageName} android.permission.RECORD_AUDIO"); val v = parts.voice; val ears = v.ears; val mouth = v.mouth; val said = FakeMouth(40); v.ears = FakeEars(listOf("How is the HbA1c of Dev", "thank you"), 60); v.mouth = said
        runBlocking { parts.ai.pretend(io.github.arnavdugad.healthvault.ai.Brain.QUICK) { _, _, _, _ -> { t, _, _, hear -> val n = Regex("\\[(\\d+)] (?:Dev, )?HbA1c[^:]*: ([\\d.]+) %").find(t); val a = if (n == null) "KIND|OTHER" else "The HbA1c was ${n.groupValues[2]} % [${n.groupValues[1]}]."; hear(a); a } } }
        try { ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription("Talk with Arnav AI")); ui.onNode(hasContentDescription("Talk with Arnav AI")).performSemanticsAction(SemanticsActions.OnClick); wait("HbA1c was"); wait("Touch the microphone to ask"); check("Talking"); assertTrue(said.said.toString(), said.said.any { it.startsWith("The H B A 1 C was") && it.endsWith("percent.") }); tap("Type instead"); wait("From these records"); wait("Written on this phone") }
        finally { v.ears = ears; v.mouth = mouth; runBlocking { parts.ai.pretend(null, null) } } }
    @Test fun theBodyMapGoesCloserAndBack() { tap("Health"); wait("Measured at home"); tap("Kavita Example"); wait("These parts have results"); tap("Body map"); wait("Touch a part to see its tests"); check("Body map"); tap("Vitamins and iron"); wait("Takes vitamins and iron out of food"); wait("Vitamin D"); check("One part"); back(); wait("Touch a part to see its tests"); tap("Play the changes over time"); wait("As on") }
    @Test fun theDayOfOnePersonOpens() { tap("Family"); wait("open this week"); toMore("Dev Example"); back(); wait("open this week"); ui.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasContentDescription("The day of Dev Example")); ui.onAllNodes(hasContentDescription("The day of Dev Example")).onFirst().performSemanticsAction(SemanticsActions.OnClick); wait("last seven days"); check("The day of one person") }
    @Test fun aReportTellsItsStory() { toMore("Health story of Kavita"); wait("one story"); check("Story"); repeat(8) { if (ui.onAllNodesWithText("See the whole report").fetchSemanticsNodes().isEmpty()) { tap("Next"); ui.waitForIdle() } }; tap("See the whole report"); wait("Annual health check") }
    @Test fun everySettingOpens() { for ((t, w) in listOf("Arnav AI" to "Works without internet", "Backup" to "Back up now", "Sync with another phone" to "Scan the code", "Security" to "Block screenshots", "Settings" to "Appearance", "Help and privacy" to "Your privacy")) { tap("More"); wait("Papers and money"); toMore(t); wait(w); check(t); back() } }
    @Test fun choosingAPersonNarrowsEverything() { tap("Health"); wait("HbA1c".let { "Lab results" }); tap("Kavita Example"); ui.waitUntil(8000) { ui.onAllNodesWithText("Latest values of 5 tests").fetchSemanticsNodes().isNotEmpty() }; tap("Records"); wait("Annual health check"); assertTrue(ui.onAllNodesWithText("Prescription").fetchSemanticsNodes().none { it.config.getOrNull(SemanticsActions.OnClick) == null }) }
    @Test fun aRestartKeepsThePlace() { tap("More"); wait("Papers and money"); toMore("Expenses"); wait("What for"); scene.recreate(); wait("What for"); back(); wait("Papers and money") }
    @Test fun turningThePhoneKeepsThePlace() { tap("Health"); wait("Measured at home"); shell("wm size 2424x1080"); wait("Compare reports"); shell("wm size reset"); wait("Measured at home") }
    @Test fun largePrintStillFits() { shell("settings put system font_scale 2.0"); ui.waitUntil("the screen is rebuilt in large print", 12_000) { var f = 0f; scene.onActivity { f = it.resources.configuration.fontScale }; f == 2f }; wait("doses taken"); tap("More"); wait("Medicines"); check("More at 200 %"); tap("Records"); wait("Starred"); check("Records at 200 %"); tap("Family"); wait("open this week"); check("Family at 200 %"); tap("Health"); wait("Measured at home"); tap("Kavita Example"); wait("These parts have results"); tap("Body map"); wait("Touch a part"); check("Body map at 200 %") }
    @Test fun worksWithoutANetwork() { shell("cmd connectivity airplane-mode enable"); try { tap("Search records"); ui.onNode(hasSetTextAction()).performTextInput("hba1c"); wait("Lab results"); ui.waitUntil(8000) { ui.onAllNodes(hasText("HbA1c")).fetchSemanticsNodes().isNotEmpty() } } finally { shell("cmd connectivity airplane-mode disable") } }
    @Test fun theLockCoversEverything() { runBlocking { parts.lock.setPin("493817"); parts.lock.lockNow() }; wait("Enter your PIN"); assertTrue(ui.onAllNodesWithText("Needs you").fetchSemanticsNodes().isEmpty()); "493817".forEach { d -> ui.onAllNodes(hasText("$d") and hasClickAction()).onFirst().performClick() }; wait("Needs you") }
    /** Which doses are still open depends on the time of day the test runs at. */
    @Test fun aDoseIsTakenAndTakenBack() {
        ui.waitForIdle(); val open = ui.onAllNodes(hasContentDescription("Mark ", substring = true)).fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].first() }.firstOrNull { it.endsWith(" as taken") }; org.junit.Assume.assumeTrue("no dose is due any more today", open != null)
        val name = open!!.removePrefix("Mark ").removeSuffix(" as taken"); fun line() = ui.onAllNodes(hasText("doses taken", true) or hasText("All doses dealt with")).fetchSemanticsNodes().first().config[SemanticsProperties.Text].first().text
        val before = line()
        tap(open); ui.waitUntil("the count changes", 12_000) { line() != before }; tap("$name is taken. Tap to undo"); ui.waitUntil("the count goes back", 12_000) { line() == before }
    }
}
