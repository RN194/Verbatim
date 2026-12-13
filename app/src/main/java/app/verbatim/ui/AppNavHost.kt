package app.verbatim.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.verbatim.ui.library.LibraryScreen
import app.verbatim.ui.player.PlayerScreen

object Routes {
    const val LIBRARY = "library"
    const val PLAYER = "player"
}

@Composable
fun AppNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = Routes.LIBRARY) {
        composable(
            route = Routes.LIBRARY,
            enterTransition = { fadeIn(tween(250)) },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { fadeOut(tween(250)) },
        ) {
            LibraryScreen(
                onOpenPlayer = {
                    navController.navigate(Routes.PLAYER) { launchSingleTop = true }
                },
            )
        }
        composable(
            route = Routes.PLAYER,
            enterTransition = { slideInVertically(tween(350)) { it / 4 } + fadeIn(tween(350)) },
            exitTransition = { fadeOut(tween(200)) },
            popEnterTransition = { fadeIn(tween(200)) },
            popExitTransition = { slideOutVertically(tween(300)) { it / 4 } + fadeOut(tween(300)) },
        ) {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
    }
}
