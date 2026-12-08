package com.example.pdfreader.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.pdfreader.parser.DocumentType
import com.example.pdfreader.ui.MainEvent
import com.example.pdfreader.ui.MainViewModel
import com.example.pdfreader.ui.bookmarks.BookmarksScreen
import com.example.pdfreader.ui.components.MiniPlayer
import com.example.pdfreader.ui.home.HomeScreen
import com.example.pdfreader.ui.library.LibraryScreen
import com.example.pdfreader.ui.player.PlayerScreen
import com.example.pdfreader.ui.reader.ReaderScreen
import com.example.pdfreader.ui.settings.SettingsScreen
import com.example.pdfreader.ui.splash.SplashScreen

object Routes {
    const val SPLASH = "splash"
    const val HOME = "home"
    const val LIBRARY = "library"
    const val BOOKMARKS = "bookmarks"
    const val SETTINGS = "settings"
    const val PLAYER = "player"
    const val READER = "reader/{id}?page={page}&paragraph={paragraph}&autoplay={autoplay}"

    fun reader(id: Long, page: Int = -1, paragraph: Int = 0, autoplay: Boolean = false) =
        "reader/$id?page=$page&paragraph=$paragraph&autoplay=$autoplay"
}

private data class TopLevel(val route: String, val label: String, val icon: ImageVector)

private val topLevel = listOf(
    TopLevel(Routes.HOME, "Home", Icons.Rounded.Home),
    TopLevel(Routes.LIBRARY, "Library", Icons.Rounded.FolderOpen),
    TopLevel(Routes.BOOKMARKS, "Bookmarks", Icons.Rounded.Bookmarks),
    TopLevel(Routes.SETTINGS, "Settings", Icons.Rounded.Settings),
)

/** Actions every screen may need, provided by the root so pickers and navigation live in one place. */
class AppActions(
    val openPicker: (Array<String>) -> Unit,
    val openReader: (id: Long, page: Int, paragraph: Int, autoplay: Boolean) -> Unit,
    val openPlayer: () -> Unit,
    val openLibrary: () -> Unit,
    val openSettings: () -> Unit,
    val back: () -> Unit,
)

@Composable
fun AppRoot(mainViewModel: MainViewModel, showSplash: Boolean) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val player by mainViewModel.player.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(mainViewModel::import)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Ask for notification permission (Android 13+) the first time playback starts, so the
    // background playback controls can be shown.
    LaunchedEffect(player.isPlaying) {
        if (player.isPlaying && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val actions = remember(nav) {
        AppActions(
            openPicker = { types -> runCatching { picker.launch(types) } },
            openReader = { id, page, paragraph, autoplay ->
                nav.navigate(Routes.reader(id, page, paragraph, autoplay)) { launchSingleTop = true }
            },
            openPlayer = { nav.navigate(Routes.PLAYER) { launchSingleTop = true } },
            openLibrary = { nav.navigateTopLevel(Routes.LIBRARY) },
            openSettings = { nav.navigateTopLevel(Routes.SETTINGS) },
            back = { if (!nav.popBackStack()) nav.navigateTopLevel(Routes.HOME) },
        )
    }

    LaunchedEffect(Unit) {
        mainViewModel.events.collect { event ->
            when (event) {
                is MainEvent.OpenReader -> {
                    if (nav.currentDestination?.route == Routes.SPLASH) {
                        nav.navigate(Routes.HOME) { popUpTo(Routes.SPLASH) { inclusive = true } }
                    }
                    nav.navigate(Routes.reader(event.documentId)) { launchSingleTop = true }
                }
                is MainEvent.Message -> snackbar.showSnackbar(event.text)
            }
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val isTopLevel = topLevel.any { it.route == route }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (isTopLevel) {
                Column {
                    MiniPlayer(
                        state = player,
                        onOpen = actions.openPlayer,
                        onToggle = mainViewModel::togglePlayback,
                        onClose = mainViewModel::stopPlayback,
                    )
                    NavigationBar {
                        topLevel.forEach { item ->
                            NavigationBarItem(
                                selected = route == item.route,
                                onClick = { nav.navigateTopLevel(item.route) },
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = { Text(item.label) },
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = if (showSplash) Routes.SPLASH else Routes.HOME,
            modifier = if (isTopLevel) Modifier.padding(bottom = padding.calculateBottomPadding()) else Modifier,
            enterTransition = { fadeIn(tween(220)) + slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(260), initialOffset = { it / 12 }) },
            exitTransition = { fadeOut(tween(180)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(180)) + slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(260), targetOffset = { it / 12 }) },
        ) {
            composable(Routes.SPLASH) {
                SplashScreen(onFinished = {
                    nav.navigate(Routes.HOME) { popUpTo(Routes.SPLASH) { inclusive = true } }
                })
            }
            composable(Routes.HOME) { HomeScreen(actions) }
            composable(Routes.LIBRARY) { LibraryScreen(actions) }
            composable(Routes.BOOKMARKS) { BookmarksScreen(actions) }
            composable(Routes.SETTINGS) { SettingsScreen() }
            composable(Routes.PLAYER) { PlayerScreen(actions) }
            composable(
                Routes.READER,
                arguments = listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("page") { type = NavType.IntType; defaultValue = -1 },
                    navArgument("paragraph") { type = NavType.IntType; defaultValue = 0 },
                    navArgument("autoplay") { type = NavType.BoolType; defaultValue = false },
                ),
            ) { entry ->
                val args = entry.arguments!!
                ReaderScreen(
                    documentId = args.getLong("id"),
                    initialPage = args.getInt("page"),
                    initialParagraph = args.getInt("paragraph"),
                    autoplay = args.getBoolean("autoplay"),
                    actions = actions,
                )
            }
        }
    }
}

private fun NavHostController.navigateTopLevel(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

val PickerAll = DocumentType.PICKER_ALL
val PickerPdf = DocumentType.PICKER_PDF
val PickerWord = DocumentType.PICKER_WORD
