package com.localbudget.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.localbudget.MainActivity
import com.localbudget.data.EntryType
import com.localbudget.data.ScreenTransition
import com.localbudget.ui.bills.BillsScreen
import com.localbudget.ui.bills.RecurringEditorScreen
import com.localbudget.ui.category.CategoryDetailScreen
import com.localbudget.ui.entry.EntryScreen
import com.localbudget.ui.history.HistoryScreen
import com.localbudget.ui.overview.OverviewScreen
import com.localbudget.ui.settings.CategoriesScreen
import com.localbudget.ui.settings.SettingsScreen
import com.localbudget.ui.stats.StatsScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object Routes {
    /** The four swipeable main tabs (overview, history, stats, recurring). */
    const val MAIN = "main"
    const val SETTINGS = "settings"
    const val CATEGORIES = "categories"
    const val ENTRY = "entry?id={id}&type={type}"
    const val RECURRING = "recurring?id={id}"
    /** Details of one category; id 0 = uncategorized. */
    const val CATEGORY = "category?id={id}&type={type}"

    fun entry(id: Long = 0L, type: EntryType = EntryType.EXPENSE) = "entry?id=$id&type=${type.code}"
    fun recurring(id: Long = 0L) = "recurring?id=$id"
    fun category(id: Long?, type: EntryType) = "category?id=${id ?: 0L}&type=${type.code}"
}

/** Shows snackbars that survive navigating away from the screen that triggered them. */
class Messenger(private val scope: CoroutineScope, val host: SnackbarHostState) {
    fun show(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        scope.launch(Dispatchers.Main.immediate) {
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }
}

val LocalMessenger = staticCompositionLocalOf<Messenger> { error("No Messenger provided") }

private data class Tab(val label: String, val icon: ImageVector, val tag: String)

private val tabs = listOf(
    Tab("Home", Icons.Default.Home, "tab_overview"),
    Tab("History", Icons.AutoMirrored.Filled.List, "tab_history"),
    Tab("Stats", Icons.Default.PieChart, "tab_stats"),
    Tab("Bills", Icons.Default.Autorenew, "tab_recurring"),
)
private const val PAGE_OVERVIEW = 0
private const val PAGE_HISTORY = 1
private const val PAGE_STATS = 2
private const val PAGE_BILLS = 3

@Composable
fun BudgetAppUi(launchAction: StateFlow<String?>, onLaunchActionHandled: () -> Unit) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val messenger = remember(scope, snackbar) { Messenger(scope, snackbar) }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val onMain = route == null || route == Routes.MAIN

    val transition = appContainer().settings.state.collectAsStateWithLifecycle().value.transition
    // The selected tab survives opening an editor (which removes the pages from the screen).
    var currentTab by rememberSaveable { mutableIntStateOf(PAGE_OVERVIEW) }

    // A leftover snackbar must not cover the Save button of an editor screen.
    LaunchedEffect(route) {
        if (!onMain) snackbar.currentSnackbarData?.dismiss()
    }

    val action by launchAction.collectAsStateWithLifecycle()
    LaunchedEffect(action) {
        when (action) {
            MainActivity.ACTION_ADD_EXPENSE -> nav.navigate(Routes.entry(type = EntryType.EXPENSE))
            MainActivity.ACTION_ADD_INCOME -> nav.navigate(Routes.entry(type = EntryType.INCOME))
        }
        if (action != null) onLaunchActionHandled()
    }

    CompositionLocalProvider(LocalMessenger provides messenger) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            snackbarHost = {
                // On the tab pages, keep the snackbar above the bottom bar.
                SnackbarHost(
                    snackbar,
                    modifier = Modifier.navigationBarsPadding().padding(bottom = if (onMain) 80.dp else 0.dp),
                )
            },
        ) { padding ->
            NavHost(
                navController = nav,
                startDestination = Routes.MAIN,
                modifier = Modifier.padding(padding).consumeWindowInsets(padding),
                enterTransition = { enterFor(transition, forward = true) },
                exitTransition = { exitFor(transition, forward = true) },
                popEnterTransition = { enterFor(transition, forward = false) },
                popExitTransition = { exitFor(transition, forward = false) },
            ) {
                composable(Routes.MAIN) {
                    MainPages(
                        transition = transition,
                        initialPage = currentTab,
                        onPageSettled = { currentTab = it },
                        navigate = { nav.navigate(it) },
                    )
                }
                composable(
                    Routes.ENTRY,
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                        navArgument("type") { type = NavType.IntType; defaultValue = EntryType.EXPENSE.code },
                    ),
                ) { entry ->
                    EntryScreen(
                        entryId = entry.arguments?.getLong("id") ?: 0L,
                        initialType = EntryType.of(entry.arguments?.getInt("type") ?: 0),
                        onDone = { nav.popBackStack() },
                    )
                }
                composable(
                    Routes.RECURRING,
                    arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = 0L }),
                ) { entry ->
                    RecurringEditorScreen(
                        recurringId = entry.arguments?.getLong("id") ?: 0L,
                        onDone = { nav.popBackStack() },
                    )
                }
                composable(
                    Routes.CATEGORY,
                    arguments = listOf(
                        navArgument("id") { type = NavType.LongType; defaultValue = 0L },
                        navArgument("type") { type = NavType.IntType; defaultValue = EntryType.EXPENSE.code },
                    ),
                ) { entry ->
                    CategoryDetailScreen(
                        categoryId = entry.arguments?.getLong("id")?.takeIf { it > 0 },
                        type = EntryType.of(entry.arguments?.getInt("type") ?: 0),
                        onBack = { nav.popBackStack() },
                        onOpenEntry = { nav.navigate(Routes.entry(id = it)) },
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        onBack = { nav.popBackStack() },
                        onOpenCategories = { nav.navigate(Routes.CATEGORIES) },
                    )
                }
                composable(Routes.CATEGORIES) {
                    CategoriesScreen(onBack = { nav.popBackStack() })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private object NeverScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** The four main tabs: swipe between them, or tap the bottom bar. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MainPages(
    transition: ScreenTransition,
    initialPage: Int,
    onPageSettled: (Int) -> Unit,
    navigate: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val periodOffset = appContainer().periodOffset
    // The overview always shows the current month, so what it links to should as well.
    val resetMonth = { periodOffset.value = 0 }
    // Re-created from [initialPage] whenever the pages come back from an editor, so the tab the
    // user left from is shown again (rather than whatever the pager saved while leaving).
    val pager = remember { PagerState(currentPage = initialPage, pageCount = { tabs.size }) }
    val pageAlpha = remember { Animatable(1f) }

    LaunchedEffect(pager) {
        // Ignore layouts without a size (e.g. while the pages are being removed for an editor).
        snapshotFlow { pager.settledPage to pager.layoutInfo.viewportSize.width }
            .collect { (page, width) -> if (width > 0) onPageSettled(page) }
    }

    /** Tapping a tab follows the transition setting; swiping always slides. */
    fun goToPage(page: Int) {
        if (page == pager.currentPage && !pager.isScrollInProgress) return
        scope.launch(Dispatchers.Main.immediate) {
            when (transition) {
                ScreenTransition.NONE -> pager.scrollToPage(page)
                ScreenTransition.FADE -> {
                    pageAlpha.animateTo(0f, tween(90))
                    pager.scrollToPage(page)
                    pageAlpha.animateTo(1f, tween(130))
                }
                ScreenTransition.SLIDE -> pager.animateScrollToPage(page, animationSpec = tween(300))
            }
        }
    }

    // Back on a secondary tab returns to the overview before leaving the app.
    BackHandler(enabled = pager.currentPage != PAGE_OVERVIEW) { goToPage(PAGE_OVERVIEW) }

    // When returning from an editor, Android can hand keyboard focus to a button on a neighbouring
    // page; the pager would then scroll to it. Only swipes and taps on the tab bar change the page:
    // the pager gets a bring-into-view spec that never scrolls, the pages get the normal one back.
    val pageBringIntoView = LocalBringIntoViewSpec.current
    Column(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides NeverScroll) {
            HorizontalPager(
                state = pager,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .weight(1f)
                    .consumeWindowInsets(WindowInsets.navigationBars) // the bottom bar below handles them
                    .graphicsLayer { alpha = pageAlpha.value }
                    .testTag("pages"),
            ) { page ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides pageBringIntoView) {
                    when (page) {
                        PAGE_OVERVIEW -> OverviewScreen(
                            onOpenEntry = { navigate(Routes.entry(id = it)) },
                            onOpenCategory = {
                                resetMonth()
                                navigate(Routes.category(it.id, it.type))
                            },
                            onShowHistory = { resetMonth(); goToPage(PAGE_HISTORY) },
                            onShowStats = { resetMonth(); goToPage(PAGE_STATS) },
                            onShowBills = { goToPage(PAGE_BILLS) },
                            onOpenSettings = { navigate(Routes.SETTINGS) },
                        )
                        PAGE_HISTORY -> HistoryScreen(onOpenEntry = { navigate(Routes.entry(id = it)) })
                        PAGE_STATS -> StatsScreen(
                            onOpenCategory = { category, type -> navigate(Routes.category(category?.id, type)) },
                        )
                        else -> BillsScreen(
                            onAdd = { navigate(Routes.recurring()) },
                            onOpen = { navigate(Routes.recurring(it)) },
                        )
                    }
                }
            }
        }
        NavigationBar {
            tabs.forEachIndexed { index, tab ->
                // Adding an entry is what the app is for: always in the same place, under the thumb.
                if (index == tabs.size / 2) {
                    Box(Modifier.weight(1f).height(80.dp), contentAlignment = Alignment.Center) {
                        FloatingActionButton(
                            onClick = { navigate(Routes.entry()) },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                            modifier = Modifier.testTag("add_entry"),
                        ) { Icon(Icons.Default.Add, contentDescription = "Add entry") }
                    }
                }
                NavigationBarItem(
                    selected = pager.currentPage == index,
                    onClick = { goToPage(index) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(tab.label, maxLines = 1, softWrap = false) },
                    modifier = Modifier.testTag(tab.tag),
                )
            }
        }
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.enterFor(
    transition: ScreenTransition,
    forward: Boolean,
): EnterTransition = when (transition) {
    ScreenTransition.NONE -> EnterTransition.None
    ScreenTransition.FADE -> fadeIn(tween(220))
    ScreenTransition.SLIDE -> slideIntoContainer(
        if (forward) AnimatedContentTransitionScope.SlideDirection.Start else AnimatedContentTransitionScope.SlideDirection.End,
        tween(300),
    )
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.exitFor(
    transition: ScreenTransition,
    forward: Boolean,
): ExitTransition = when (transition) {
    ScreenTransition.NONE -> ExitTransition.None
    ScreenTransition.FADE -> fadeOut(tween(220))
    ScreenTransition.SLIDE -> slideOutOfContainer(
        if (forward) AnimatedContentTransitionScope.SlideDirection.Start else AnimatedContentTransitionScope.SlideDirection.End,
        tween(300),
    )
}
