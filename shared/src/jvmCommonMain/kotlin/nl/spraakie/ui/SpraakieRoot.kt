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
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRail
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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

    // The themed background behind everything (Android windows have one already; desktop windows do not).
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Wide windows (desktop, tablets): navigation rail on the left and a readable content width.
        val wide = maxWidth >= 720.dp
        val showTabs = Tab.entries.any { it.route == currentRoute } || wide
        val content: @Composable (Modifier) -> Unit = { modifier ->
            NavHost(
                navController = nav,
                startDestination = Tab.Record.route,
                modifier = modifier,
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
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(header = { Spacer(Modifier.height(8.dp)) }) {
                    Spacer(Modifier.weight(1f))
                    Tab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = currentRoute == tab.route,
                            onClick = { nav.navigateToTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 760.dp).fillMaxSize()) { content(Modifier) }
                }
            }
        } else {
            Scaffold(
                bottomBar = {
                    if (showTabs) {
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
                content(
                    Modifier
                        .padding(bottom = padding.calculateBottomPadding())
                        // Consume only what we applied: the top (status bar) inset must stay
                        // available so each screen's top bar can pad itself below it.
                        .consumeWindowInsets(PaddingValues(bottom = padding.calculateBottomPadding())),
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
