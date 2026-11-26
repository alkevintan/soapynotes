package com.docnotes.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.docnotes.AppContainer
import com.docnotes.DebugHooks
import com.docnotes.DocNotesApp
import com.docnotes.WarmState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.Serializable

@Serializable object NotesRoute
@Serializable object RecordRoute
@Serializable object ModelsRoute
@Serializable object ArchivedRoute
@Serializable data class NoteRoute(val id: Long)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Patient data: keep it out of screenshots and the recents thumbnail.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        val container = (application as DocNotesApp).container
        container.models.importSideloaded()
        debugIntents.value = intent
        setContent {
            val theme by container.settings.theme.collectAsStateWithLifecycle()
            val dark = isDark(theme)
            // Status/nav bar icons must follow the app theme, not the system one.
            androidx.compose.runtime.LaunchedEffect(dark) {
                val style = if (dark) androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            DocNotesTheme(theme) {
                val warm by container.engines.warm.collectAsStateWithLifecycle()
                when (val w = warm) {
                    is WarmState.Loading -> SplashScreen(w.what)
                    else -> AppNav(container, debugIntents)
                }
            }
        }
    }

    /** Debug-build test hooks arrive both at launch and while the app is already open. */
    private val debugIntents = kotlinx.coroutines.flow.MutableStateFlow<android.content.Intent?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        debugIntents.value = intent
    }
}

@Composable
private fun AppNav(c: AppContainer, intents: kotlinx.coroutines.flow.StateFlow<android.content.Intent?>) {
    val nav = rememberNavController()
    val pending by intents.collectAsStateWithLifecycle()
    val preparing by c.engines.preparing.collectAsStateWithLifecycle()
    KeepScreenOn(preparing)
    androidx.compose.runtime.LaunchedEffect(pending) {
        DebugHooks.handle(c, pending) { id -> nav.navigate(NoteRoute(id)) }
    }
    // Plain horizontal slide. The back gesture scrubs the pop transition, so the page follows the
    // finger off to the right instead of the default shrink-and-float preview. Short, and only
    // runs on navigation (never during note writing).
    NavHost(
        nav, startDestination = NotesRoute,
        enterTransition = { slideInHorizontally(navSpec) { it } },
        exitTransition = { slideOutHorizontally(navSpec) { -it / 4 } },
        popEnterTransition = { slideInHorizontally(navSpec) { -it / 4 } },
        popExitTransition = { slideOutHorizontally(navSpec) { it } },
    ) {
        composable<NotesRoute> {
            NotesScreen(
                c,
                onNew = { nav.navigate(RecordRoute) },
                onOpen = { nav.navigate(NoteRoute(it)) },
                onModels = { nav.navigate(ModelsRoute) },
                onArchived = { nav.navigate(ArchivedRoute) },
            )
        }
        composable<ArchivedRoute> {
            NotesScreen(
                c,
                onNew = {},
                onOpen = { nav.navigate(NoteRoute(it)) },
                onModels = { nav.navigate(ModelsRoute) },
                archived = true,
                onBack = { nav.popBackStack() },
            )
        }
        composable<RecordRoute> {
            RecordScreen(
                c,
                onBack = { nav.popBackStack() },
                onModels = { nav.navigate(ModelsRoute) },
                onSaved = { id -> nav.navigate(NoteRoute(id)) { popUpTo(NotesRoute) } },
            )
        }
        composable<NoteRoute> { entry ->
            NoteScreen(
                c,
                id = entry.toRoute<NoteRoute>().id,
                onBack = { nav.popBackStack() },
                onModels = { nav.navigate(ModelsRoute) },
            )
        }
        composable<ModelsRoute> { ModelsScreen(c, onBack = { nav.popBackStack() }) }
    }
}

private val navSpec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(
    durationMillis = 220, easing = androidx.compose.animation.core.FastOutSlowInEasing,
)
