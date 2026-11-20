package com.sbdev.example.mywishlist.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.sbdev.example.mywishlist.ui.categories.CategoriesRoot
import com.sbdev.example.mywishlist.ui.detail.ItemDetailRoot
import com.sbdev.example.mywishlist.ui.editor.ItemEditorRoot
import com.sbdev.example.mywishlist.ui.home.HomeRoot
import com.sbdev.example.mywishlist.ui.lists.ListsRoot
import com.sbdev.example.mywishlist.ui.settings.SettingsRoot
import com.sbdev.example.mywishlist.ui.stats.StatsRoot
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data class ItemEditorRoute(val itemId: Long = 0, val sharedUrl: String? = null, val sharedTitle: String? = null)
@Serializable data class ItemDetailRoute(val itemId: Long)
@Serializable data object CategoriesRoute
@Serializable data object ListsRoute
@Serializable data object StatsRoute
@Serializable data object SettingsRoute

/** Something that arrived from outside the app: a share, a notification tap, a widget tap. */
sealed interface ExternalRequest {
    data class AddShared(val url: String?, val title: String?) : ExternalRequest
    data class OpenItem(val itemId: Long) : ExternalRequest
}

@Composable
fun AppNavHost(
    externalRequest: ExternalRequest?,
    onExternalRequestHandled: () -> Unit,
) {
    val navController = rememberNavController()

    LaunchedEffect(externalRequest) {
        when (externalRequest) {
            is ExternalRequest.AddShared -> navController.navigate(
                ItemEditorRoute(sharedUrl = externalRequest.url, sharedTitle = externalRequest.title)
            ) { launchSingleTop = true }
            is ExternalRequest.OpenItem -> navController.navigate(ItemDetailRoute(externalRequest.itemId)) {
                launchSingleTop = true
            }
            null -> return@LaunchedEffect
        }
        onExternalRequestHandled()
    }

    NavHost(
        navController = navController,
        startDestination = HomeRoute,
        enterTransition = { slideInHorizontally { it / 4 } + fadeIn() },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { slideOutHorizontally { it / 4 } + fadeOut() },
    ) {
        composable<HomeRoute> {
            HomeRoot(
                onAddItem = { navController.navigate(ItemEditorRoute()) },
                onOpenItem = { navController.navigate(ItemDetailRoute(it)) },
                onOpenCategories = { navController.navigate(CategoriesRoute) },
                onOpenLists = { navController.navigate(ListsRoute) },
                onOpenStats = { navController.navigate(StatsRoute) },
                onOpenSettings = { navController.navigate(SettingsRoute) },
            )
        }
        composable<ItemEditorRoute> {
            ItemEditorRoot(onDone = { navController.popBackStack() })
        }
        composable<ItemDetailRoute> {
            ItemDetailRoot(
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(ItemEditorRoute(itemId = it)) },
            )
        }
        composable<CategoriesRoute> { CategoriesRoot(onBack = { navController.popBackStack() }) }
        composable<ListsRoute> { ListsRoot(onBack = { navController.popBackStack() }) }
        composable<StatsRoute> { StatsRoot(onBack = { navController.popBackStack() }) }
        composable<SettingsRoute> { SettingsRoot(onBack = { navController.popBackStack() }) }
    }
}
