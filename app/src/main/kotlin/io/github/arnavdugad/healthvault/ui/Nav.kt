package io.github.arnavdugad.healthvault.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import kotlinx.serialization.Serializable

@Serializable object Home
@Serializable object Records
@Serializable object Health
@Serializable object Family
@Serializable object More
@Serializable object Scan
/** Whose document it is and what it is. [fresh] is set right after adding it. */
@Serializable data class Filing(val id: String, val fresh: Boolean = false)
@Serializable data class Results(val id: String)
@Serializable data class Viewer(val id: String, val page: Int = 0, val result: String? = null)
@Serializable data class Report(val id: String)
/** A report told in a few pages, to swipe through. */
@Serializable data class Story(val id: String)
/** The drawing of the body of one person, opened at [place] if there is one. */
@Serializable data class Body(val who: String, val place: String? = null)
@Serializable data class Test(val who: String, val key: String)
@Serializable data class Measures(val who: String, val kind: String, val name: String = "")
@Serializable data class Compare(val who: String? = null)
@Serializable data class Timeline(val who: String? = null)
@Serializable object Medicines
@Serializable data class MedicineEdit(val id: String? = null, val document: String? = null, val name: String = "", val strength: String = "", val pattern: String = "", val duration: String = "", val food: String = "")
@Serializable data class MedicineView(val id: String)
@Serializable object Visits
@Serializable data class VisitEdit(val id: String? = null, val doctor: String? = null)
@Serializable data class VisitView(val id: String)
@Serializable object Doctors
@Serializable object Vaccines
@Serializable object Expenses
/** The list of expenses with a new one opened for this receipt. */
@Serializable data class Receipt(val document: String)
@Serializable object Insurance
@Serializable data class PolicyView(val id: String)
@Serializable data class Emergency(val who: String? = null)
@Serializable object SearchAll
/** Questions for the model. [question] is asked at once. */
@Serializable data class AskAi(val question: String? = null, /** Starts listening at once. */ val talk: Boolean = false)
@Serializable object AiSetup
@Serializable data class Summary(val who: String? = null, val visit: String? = null)
@Serializable object BackupRestore
@Serializable object Syncing
@Serializable object SecuritySettings
@Serializable object AppSettings
@Serializable object Help
@Serializable object Licences
@Serializable object Update
@Serializable data class PersonEdit(val id: String? = null)
@Serializable data class PersonView(val id: String)

class Nav(private val c: NavHostController) {
    fun go(route: Any) = c.navigate(route) { launchSingleTop = true }
    fun back() { if (c.previousBackStackEntry != null) c.popBackStack() }
    /** Replaces the current screen, so that Back does not return to a finished step. */
    fun swap(route: Any) { val id = c.currentDestination?.id; c.navigate(route) { if (id != null) popUpTo(id) { inclusive = true } } }
    fun tab(route: Any) = c.navigate(route) { popUpTo(Home) { saveState = true }; launchSingleTop = true; restoreState = true }
    fun home() { c.popBackStack(Home, false) }
}
val LocalNav = staticCompositionLocalOf<Nav> { error("No navigation") }

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
val LocalShared = compositionLocalOf<SharedTransitionScope?> { null }
val LocalScene = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Lets a thumbnail grow into the page it stands for. */
@Composable fun Modifier.shared(key: String): Modifier { val s = LocalShared.current ?: return this; val a = LocalScene.current ?: return this; return with(s) { this@shared.sharedElement(rememberSharedContentState(key), a) } }
