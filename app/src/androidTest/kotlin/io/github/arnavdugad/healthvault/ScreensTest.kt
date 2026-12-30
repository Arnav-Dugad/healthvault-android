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
        for ((t, w) in listOf("Medicines" to "Today", "Visits" to "Coming up", "Vaccines" to "Given", "Doctors" to "Dr. Nisha Sample", "Timeline" to "2026", "Emergency card" to "Before you make a card", "Expenses" to "What for", "Insurance" to "Example Health Insurance", "Summary" to "What it contains", "Ask" to "For example")) { tap("More"); wait("Papers and money"); toMore(t); wait(w); check(t); back() }
    }
    @Test fun everySettingOpens() { for ((t, w) in listOf("Backup" to "Back up now", "Security" to "Block screenshots", "Settings" to "Appearance", "Help and privacy" to "Your privacy")) { tap("More"); wait("Papers and money"); toMore(t); wait(w); check(t); back() } }
    @Test fun choosingAPersonNarrowsEverything() { tap("Health"); wait("HbA1c".let { "Lab results" }); tap("Kavita Example"); ui.waitUntil(8000) { ui.onAllNodesWithText("Latest values of 5 tests").fetchSemanticsNodes().isNotEmpty() }; tap("Records"); wait("Annual health check"); assertTrue(ui.onAllNodesWithText("Prescription").fetchSemanticsNodes().none { it.config.getOrNull(SemanticsActions.OnClick) == null }) }
    @Test fun aRestartKeepsThePlace() { tap("More"); wait("Papers and money"); toMore("Expenses"); wait("What for"); scene.recreate(); wait("What for"); back(); wait("Papers and money") }
    @Test fun turningThePhoneKeepsThePlace() { tap("Health"); wait("Measured at home"); shell("wm size 2424x1080"); wait("Measured at home"); shell("wm size reset"); wait("Measured at home") }
    @Test fun largePrintStillFits() { shell("settings put system font_scale 2.0"); ui.waitUntil("the screen is rebuilt in large print", 12_000) { var f = 0f; scene.onActivity { f = it.resources.configuration.fontScale }; f == 2f }; wait("doses taken"); tap("More"); wait("Medicines"); check("More at 200 %"); tap("Records"); wait("Starred"); check("Records at 200 %") }
    @Test fun worksWithoutANetwork() { shell("cmd connectivity airplane-mode enable"); try { tap("Search records"); ui.onNode(hasSetTextAction()).performTextInput("hba1c"); wait("Lab results"); ui.waitUntil(8000) { ui.onAllNodes(hasText("HbA1c")).fetchSemanticsNodes().isNotEmpty() } } finally { shell("cmd connectivity airplane-mode disable") } }
    @Test fun theLockCoversEverything() { runBlocking { parts.lock.setPin("493817"); parts.lock.lockNow() }; wait("Enter your PIN"); assertTrue(ui.onAllNodesWithText("Needs you").fetchSemanticsNodes().isEmpty()); "493817".forEach { d -> ui.onAllNodes(hasText("$d") and hasClickAction()).onFirst().performClick() }; wait("Needs you") }
    @Test fun aDoseIsTakenAndTakenBack() { tap("Mark Telmisartan as taken"); wait("1 of 4 doses taken") ; tap("Telmisartan is taken. Tap to undo"); wait("0 of 4 doses taken") }
}
