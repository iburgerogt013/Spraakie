package nl.spraakie.ui

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.savedstate.read
import nl.spraakie.AppContainer
import nl.spraakie.data.Settings
import nl.spraakie.ui.about.AboutScreen
import nl.spraakie.ui.components.PrivacySheet
import nl.spraakie.ui.history.HistoryScreen
import nl.spraakie.ui.models.ModelsScreen
import nl.spraakie.ui.note.NoteScreen
import nl.spraakie.ui.record.RecordScreen

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Record("record", "Opnemen", Icons.Rounded.Mic),
    Notes("notes", "Notities", Icons.AutoMirrored.Rounded.Notes),
    Models("models", "Modellen", Icons.Rounded.Memory),
    About("about", "Over", Icons.Rounded.Info),
}

@Composable
fun SpraakieRoot(container: AppContainer) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = Settings())
    val onLocalClick = remember { { showPrivacy = true } }

    Scaffold(
        bottomBar = {
            if (Tab.entries.any { it.route == currentRoute }) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = { nav.navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Tab.Record.route,
            modifier = Modifier
                .padding(bottom = padding.calculateBottomPadding())
                // Consume only what we applied: the top (status bar) inset must stay
                // available so each screen's top bar can pad itself below it.
                .consumeWindowInsets(PaddingValues(bottom = padding.calculateBottomPadding())),
            enterTransition = { fadeIn() },
            exitTransition = { fadeOut() },
        ) {
            composable(Tab.Record.route) {
                RecordScreen(
                    container = container,
                    onLocalClick = onLocalClick,
                    onOpenNote = { id -> nav.navigate("note/$id") },
                    onOpenModels = { nav.navigateToTab(Tab.Models.route) },
                )
            }
            composable(Tab.Notes.route) {
                HistoryScreen(container, onLocalClick, onOpenNote = { id -> nav.navigate("note/$id") })
            }
            composable(Tab.Models.route) { ModelsScreen(container, onLocalClick) }
            composable(Tab.About.route) { AboutScreen(container, onLocalClick) }
            composable(
                "note/{id}",
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
                enterTransition = { slideInHorizontally { it / 3 } + fadeIn() },
                popExitTransition = { slideOutHorizontally { it / 3 } + fadeOut() },
            ) { entry ->
                NoteScreen(
                    container = container,
                    noteId = entry.arguments?.read { getStringOrNull("id") }.orEmpty(),
                    onLocalClick = onLocalClick,
                    onBack = { nav.popBackStack() },
                    onOpenModels = { nav.navigateToTab(Tab.Models.route) },
                )
            }
        }
    }

    if (showPrivacy) {
        PrivacySheet(
            speechModel = container.models.spec(settings.speechModelId)?.name,
            languageModel = container.models.spec(settings.languageModelId)
                ?.takeIf { container.models.isInstalled(it.id) }?.name,
            onDismiss = { showPrivacy = false },
        )
    }
}

/**
 * Switches to a bottom-navigation tab. Every jump to a tab must go through here: a tab pushed
 * on top of another without popUpTo (as the "Model kiezen" button used to do) leaves a back
 * stack from which the "Opnemen" tab can no longer be reached.
 */
private fun NavController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
