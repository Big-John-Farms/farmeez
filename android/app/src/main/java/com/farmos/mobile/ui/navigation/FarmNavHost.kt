package com.farmos.mobile.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Cottage
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.farmos.mobile.MainActivity
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.data.media.CapturedPhotoRef
import com.farmos.mobile.feature.activities.ActivityListScreen
import com.farmos.mobile.feature.activities.QuickLogScreen
import com.farmos.mobile.feature.activities.QuickLogViewModel
import com.farmos.mobile.feature.animals.AddAnimalScreen
import com.farmos.mobile.feature.animals.AnimalDetailScreen
import com.farmos.mobile.feature.animals.AnimalListScreen
import com.farmos.mobile.feature.assets.AssetHubScreen
import com.farmos.mobile.feature.backup.BackupRestoreScreen
import com.farmos.mobile.feature.backup.BackupRestoreViewModel
import com.farmos.mobile.feature.calendar.CalendarScreen
import com.farmos.mobile.feature.camera.CameraCaptureScreen
import com.farmos.mobile.feature.camera.CAPTURED_PHOTOS_RESULT_KEY
import com.farmos.mobile.feature.dashboard.DashboardScreen
import com.farmos.mobile.feature.farm.FarmScreen
import com.farmos.mobile.feature.record.RecordScreen
import com.farmos.mobile.feature.record.RecordWithJobsScreen
import com.farmos.mobile.feature.today.TodayScreen
import com.farmos.mobile.ui.design5.D5IconFarm
import com.farmos.mobile.ui.design5.D5IconRecord
import com.farmos.mobile.ui.design5.D5IconScan
import com.farmos.mobile.ui.design5.D5IconToday
import com.farmos.mobile.ui.design5.D5Tab
import com.farmos.mobile.ui.design5.D5TabBar
import com.farmos.mobile.feature.pairing.HubPairingScreen
import com.farmos.mobile.feature.pairing.HubPairingViewModel
import com.farmos.mobile.feature.sync.FirstSyncDialogHost
import com.farmos.mobile.feature.settings.SettingsScreen
import com.farmos.mobile.feature.settings.SettingsViewModel
import com.farmos.mobile.feature.equipment.AddEquipmentScreen
import com.farmos.mobile.feature.equipment.EquipmentDetailScreen
import com.farmos.mobile.feature.equipment.EquipmentListScreen
import com.farmos.mobile.feature.fields.FieldDetailScreen
import com.farmos.mobile.feature.fields.FieldDetailViewModel
import com.farmos.mobile.feature.fields.FieldListScreen
import com.farmos.mobile.feature.fields.AddFieldScreen
import com.farmos.mobile.feature.edit.EditAssetScreen
import com.farmos.mobile.feature.inventory.AddInventoryScreen
import com.farmos.mobile.feature.inventory.InventoryDetailScreen
import com.farmos.mobile.feature.inventory.InventoryListScreen
import com.farmos.mobile.feature.map.MapScreen
import com.farmos.mobile.feature.notifications.NotificationsScreen
import com.farmos.mobile.feature.notifications.NotificationsViewModel
import com.farmos.mobile.feature.notifications.NotificationTarget
import com.farmos.mobile.feature.plants.AddPlantScreen
import com.farmos.mobile.feature.simpleassets.AddSimpleAssetScreen
import com.farmos.mobile.feature.simpleassets.SimpleAssetDetailScreen
import com.farmos.mobile.feature.simpleassets.SimpleAssetListScreen
import com.farmos.mobile.feature.plants.PlantDetailScreen
import com.farmos.mobile.feature.plants.PlantListScreen
import com.farmos.mobile.feature.quickactions.QuickActionsScreen
import com.farmos.mobile.feature.reports.ReportDetailScreen
import com.farmos.mobile.feature.reports.ReportsScreen
import com.farmos.mobile.feature.scan.QrScannerScreen
import com.farmos.mobile.feature.scan.QrScannerViewModel
import com.farmos.mobile.feature.tasks.AddTaskScreen
import com.farmos.mobile.feature.tasks.TaskDetailScreen
import com.farmos.mobile.feature.tasks.TaskListScreen
import com.farmos.mobile.ui.components.ScreenPlaceholder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.reflect.KClass
import timber.log.Timber

/** Root composable: Scaffold + bottom navigation + NavHost for the full route set (docs/03 §4–§5). */
@Composable
fun FarmApp() {
    // extension contributions (empty without extensions).
    val extensionHost: ExtensionHostViewModel = hiltViewModel()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val deepLink by MainActivity.deepLinkTab.collectAsState()

    // build64 — swipeable bottom-nav tabs (owner request 2026-08-14): the six tab roots live
    // inside one NavHost destination (Screen.TabHost) as HorizontalPager pages. The bar stays
    // visible on every screen; its selection tracks pagerState.currentPage while on TabHost and
    // falls back to the route hierarchy (e.g. pushed QuickLog) elsewhere.
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { TAB_PAGE_COUNT })
    val snackbarHostState = androidx.compose.runtime.remember { SnackbarHostState() }
    val context = LocalContext.current

    // Tab-aware navigation used by DashboardScreen/QuickActionsScreen/ActionTiles: tab targets
    // animate the pager (when TabHost is current) or land on TabHost at that page; everything
    // else navigates normally. Keep this a plain lambda so it captures the fresh destination.
    val navigateToScreen: (Screen) -> Unit = { screen ->
        val page = tabPageOf(screen)
        if (page == null) {
            navController.navigate(screen) { launchSingleTop = true }
        } else if (currentDestination?.hierarchy?.any { it.hasRoute(Screen.TabHost::class) } == true) {
            scope.launch { pagerState.animateScrollToPage(page) }
        } else {
            navController.goToTab(Screen.TabHost(page))
        }
    }

    // StartDestination is Splash on cold start, so first-time notification taps are
    // consumed there (after the Dashboard landing); this effect handles warm taps.
    // Guard: a null back-stack entry means the NavHost graph isn't set yet (cold start,
    // deep link already in MainActivity.deepLinkTab) — defer to the Splash handler
    // instead of calling goToTab (which reads graph.id) and crashing.
    LaunchedEffect(deepLink) {
        val tab = deepLink ?: return@LaunchedEffect
        val entry = navController.currentBackStackEntry ?: return@LaunchedEffect
        Timber.d("deep-link effect: tab=%s entry=%s", tab, entry.destination)
        if (entry.destination.hasRoute<Screen.Splash>() != true) {
            MainActivity.consumeDeepLink()
            when (tab) {
                NAV_NOTIFICATIONS -> navController.navigate(Screen.Notifications) { launchSingleTop = true }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showsBottomBar(currentDestination)) {
                FarmBottomBar(navController, pagerState, currentDestination)
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Splash,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            composable<Screen.Splash> {
                LaunchedEffect(Unit) {
                    delay(400) // brief branding pause; DB-init check lands here in a later phase
                    navController.navigate(Screen.TabHost(PAGE_TODAY)) {
                        popUpTo(Screen.Splash) { inclusive = true }
                    }
                    // Cold-start deep link from a notification tap (warm taps go through the
                    // FarmApp effect above; this one runs only during the Splash landing).
                    val coldDeepLink = MainActivity.deepLinkTab.value
                    Timber.d("Splash handler: deepLinkTab=%s", coldDeepLink)
                    coldDeepLink?.let { tab ->
                        MainActivity.consumeDeepLink()
                        when (tab) {
                            NAV_NOTIFICATIONS -> navController.navigate(Screen.Notifications) { launchSingleTop = true }
                        }
                    }
                }
                ScreenPlaceholder(
                    title = stringResource(R.string.app_name),
                    subtitle = stringResource(R.string.app_tagline)
                )
            }

            // TabHost — the single bottom-navigation destination hosting a HorizontalPager of the
            // six tab screens (owner request 2026-08-14): QuickActions, Dashboard, AssetHub,
            // TaskList, QuickLog, Reports. Tab taps animate the pager; pushed routes (TaskDetail,
            // AssetList, …) stay on top of this destination and pop straight back to it.
            composable<Screen.TabHost> { entry ->
                val route = entry.toRoute<Screen.TabHost>()
                // A fresh TabHost(page) arrives with a target page (e.g. tab tap from a pushed
                // screen); land the shared pager there ONCE per back-stack entry. Re-applying on
                // every re-composition dumped the user back on the stale route page whenever they
                // returned here via Back from a pushed screen (the build64 "Assets misroute").
                var pageConsumed = rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(route.page) {
                    if (!pageConsumed.value) {
                        pageConsumed.value = true
                        if (pagerState.currentPage != route.page) pagerState.scrollToPage(route.page)
                    }
                }
                androidx.compose.foundation.pager.HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = true,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        PAGE_TODAY -> TodayScreen(
                            onOpenTask = { taskId ->
                                navController.navigate(Screen.TaskDetail(taskId)) { launchSingleTop = true }
                            },
                            onOpenHubPairing = {
                                navController.navigate(Screen.HubPairing) { launchSingleTop = true }
                            },
                            onAddTask = {
                                navController.navigate(Screen.AddTask()) { launchSingleTop = true }
                            },
                            onAllTasks = {
                                navController.navigate(Screen.TaskList) { launchSingleTop = true }
                            }
                        )
                        PAGE_RECORD -> RecordScreen(
                            onStartActivity = { type ->
                                navController.navigate(Screen.RecordAmount(activityType = type?.name)) {
                                    launchSingleTop = true
                                }
                            }
                        )
                        PAGE_FARM -> FarmScreen(
                            onOpenType = { type ->
                                navController.navigate(Screen.AssetList(type)) { launchSingleTop = true }
                            },
                            onOpenTasks = {
                                navController.navigate(Screen.TaskList) { launchSingleTop = true }
                            },
                            onOpenReports = {
                                navController.navigate(Screen.Reports) { launchSingleTop = true }
                            },
                            onOpenCalendar = {
                                navController.navigate(Screen.Calendar) { launchSingleTop = true }
                            },
                            onOpenMap = {
                                navController.navigate(Screen.MapScreen) { launchSingleTop = true }
                            },
                            onOpenNotifications = {
                                navController.navigate(Screen.Notifications) { launchSingleTop = true }
                            },
                            onOpenBackup = {
                                navController.navigate(Screen.BackupRestore) { launchSingleTop = true }
                            },
                            onOpenSettings = {
                                navController.navigate(Screen.Settings) { launchSingleTop = true }
                            },
                            extensionHost = extensionHost,
                            onNavigateRoute = { route ->
                                navController.navigate(route) { launchSingleTop = true }
                            }
                        )
                    }
                }
            }

            composable<Screen.RecordAmount> { entry ->
                val route = entry.toRoute<Screen.RecordAmount>()
                val type = route.activityType?.let { name ->
                    runCatching { com.farmos.mobile.data.local.entity.ActivityType.valueOf(name) }.getOrNull()
                }
                val recordViewModel: QuickLogViewModel = hiltViewModel()
                LaunchedEffect(entry) {
                    val raw = entry.savedStateHandle.get<String>(CAPTURED_PHOTOS_RESULT_KEY)
                        ?: return@LaunchedEffect
                    entry.savedStateHandle.remove<String>(CAPTURED_PHOTOS_RESULT_KEY)
                    recordViewModel.addPhotos(
                        Json.decodeFromString(ListSerializer(CapturedPhotoRef.serializer()), raw)
                    )
                }
                RecordWithJobsScreen(
                    onOpenTask = { taskId ->
                        navController.navigate(Screen.TaskDetail(taskId)) { launchSingleTop = true }
                    }
                ) {
                    com.farmos.mobile.feature.record.DesignRecordAmountScreen(
                        viewModel = recordViewModel,
                        activityType = type,
                        onBack = { navController.popBackStack() },
                        onSavedNotice = {
                            // Saved work lands on Today's checklist, whose undo bar shows the
                            // exact saved-for-the-owner sentence when the record waits.
                            navController.goToTab(Screen.TabHost(PAGE_TODAY))
                        },
                        onSaved = {
                            navController.goToTab(Screen.TabHost(PAGE_TODAY))
                        },
                        onAddPhoto = { navController.navigate(Screen.Camera(returnTo = "record")) }
                    )
                }
            }
            // QuickLog as a pushed destination (asset-detail quick actions), pre-filled by the
            // route (assetId + activityType). The Add-tab QuickLog lives in the TabHost pager
            // above; this route is a fresh form scoped to its own back-stack entry.
            composable<Screen.QuickLog> { entry ->
                val leaveQuickLog: () -> Unit = {
                    if (!navController.popBackStack()) {
                        navController.goToTab(Screen.TabHost(PAGE_RECORD))
                    }
                }
                val quickLogViewModel: QuickLogViewModel = hiltViewModel()
                // Camera returns its captures on this entry's SavedStateHandle before popping;
                // the QuickLog composable re-enters composition on pop, so one read suffices.
                LaunchedEffect(entry) {
                    val raw = entry.savedStateHandle.get<String>(CAPTURED_PHOTOS_RESULT_KEY)
                        ?: return@LaunchedEffect
                    entry.savedStateHandle.remove<String>(CAPTURED_PHOTOS_RESULT_KEY)
                    quickLogViewModel.addPhotos(
                        Json.decodeFromString(
                            ListSerializer(CapturedPhotoRef.serializer()),
                            raw
                        )
                    )
                }
                QuickLogScreen(
                    viewModel = quickLogViewModel,
                    onBack = leaveQuickLog,
                    onSaved = leaveQuickLog,
                    onSavedNotice = { noticeRes ->
                        if (noticeRes != null) {
                            scope.launch { snackbarHostState.showSnackbar(context.getString(noticeRes)) }
                        }
                        leaveQuickLog()
                    },
                    onAddPhoto = { navController.navigate(Screen.Camera(returnTo = "quicklog")) },
                    onManageInventory = {
                        navController.navigate(Screen.AssetList(AssetType.INVENTORY_ITEM)) { launchSingleTop = true }
                    },
                    fieldsEntries = extensionHost.activityFieldsEntries.toList()
                )
            }

            // Asset lists/details — per-type slices land in Steps 11–15; other types show the
            // shell placeholder until their slice builds.
            composable<Screen.AssetList> { entry ->
                val type = entry.toRoute<Screen.AssetList>().type
                when (type) {
                    AssetType.PLANT -> PlantListScreen(
                        onBack = { navController.popBackStack() },
                        onAddPlant = { navController.navigate(Screen.AddAsset(AssetType.PLANT)) { launchSingleTop = true } },
                        onOpenPlant = { assetId -> navController.navigate(Screen.AssetDetail(assetId, AssetType.PLANT)) { launchSingleTop = true } }
                    )
                    AssetType.ANIMAL -> AnimalListScreen(
                        onBack = { navController.popBackStack() },
                        onAddAnimal = { navController.navigate(Screen.AddAsset(AssetType.ANIMAL)) { launchSingleTop = true } },
                        onOpenAnimal = { assetId -> navController.navigate(Screen.AssetDetail(assetId, AssetType.ANIMAL)) { launchSingleTop = true } }
                    )
                    AssetType.EQUIPMENT -> EquipmentListScreen(
                        onBack = { navController.popBackStack() },
                        onAddEquipment = { navController.navigate(Screen.AddAsset(AssetType.EQUIPMENT)) { launchSingleTop = true } },
                        onOpenEquipment = { assetId -> navController.navigate(Screen.AssetDetail(assetId, AssetType.EQUIPMENT)) { launchSingleTop = true } }
                    )
                    AssetType.INVENTORY_ITEM -> InventoryListScreen(
                        onBack = { navController.popBackStack() },
                        onAddItem = { navController.navigate(Screen.AddAsset(AssetType.INVENTORY_ITEM)) { launchSingleTop = true } },
                        onOpenItem = { assetId -> navController.navigate(Screen.AssetDetail(assetId, AssetType.INVENTORY_ITEM)) { launchSingleTop = true } }
                    )
                    AssetType.FIELD -> FieldListScreen(
                        onBack = { navController.popBackStack() },
                        onAddField = { navController.navigate(Screen.AddAsset(AssetType.FIELD)) { launchSingleTop = true } },
                        onOpenField = { assetId -> navController.navigate(Screen.AssetDetail(assetId, AssetType.FIELD)) { launchSingleTop = true } },
                        onOpenMap = { navController.navigate(Screen.MapScreen) { launchSingleTop = true } }
                    )
                    AssetType.BUILDING, AssetType.INFRASTRUCTURE, AssetType.LOCATION -> SimpleAssetListScreen(
                        type = type,
                        onBack = { navController.popBackStack() },
                        onAdd = { navController.navigate(Screen.AddAsset(type)) { launchSingleTop = true } },
                        onOpen = { assetId -> navController.navigate(Screen.AssetDetail(assetId, type)) { launchSingleTop = true } }
                    )
                    else -> ScreenPlaceholder(
                        stringResource(R.string.nav_assets),
                        stringResource(R.string.placeholder_subtitle)
                    )
                }
            }
            composable<Screen.AssetDetail> { entry ->
                val route = entry.toRoute<Screen.AssetDetail>()
                // Camera returns its captures on this entry's SavedStateHandle before popping
                // (same pattern as QuickLog); field detail persists them as asset photos.
                val assetDetailViewModel: FieldDetailViewModel = hiltViewModel()
                LaunchedEffect(entry) {
                    val raw = entry.savedStateHandle.get<String>(CAPTURED_PHOTOS_RESULT_KEY)
                        ?: return@LaunchedEffect
                    entry.savedStateHandle.remove<String>(CAPTURED_PHOTOS_RESULT_KEY)
                    if (route.type == AssetType.FIELD) {
                        assetDetailViewModel.addPhotos(
                            Json.decodeFromString(
                                ListSerializer(CapturedPhotoRef.serializer()),
                                raw
                            )
                        )
                    }
                }
                when (route.type) {
                    AssetType.PLANT -> PlantDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_FARM)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.ANIMAL -> AnimalDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_FARM)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.EQUIPMENT -> EquipmentDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_FARM)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.INVENTORY_ITEM -> InventoryDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_FARM)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.FIELD -> FieldDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_FARM)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onAddPhoto = {
                            navController.navigate(Screen.Camera(returnTo = "field")) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.BUILDING, AssetType.INFRASTRUCTURE, AssetType.LOCATION -> SimpleAssetDetailScreen(
                        assetType = route.type,
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_FARM)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    else -> ScreenPlaceholder(
                        stringResource(R.string.nav_assets),
                        stringResource(R.string.placeholder_subtitle)
                    )
                }
            }
            composable<Screen.AddAsset> { entry ->
                val type = entry.toRoute<Screen.AddAsset>().type
                when (type) {
                    AssetType.PLANT -> AddPlantScreen(
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack() }
                    )
                    AssetType.ANIMAL -> AddAnimalScreen(
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack() }
                    )
                    AssetType.EQUIPMENT -> AddEquipmentScreen(
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack() }
                    )
                    AssetType.INVENTORY_ITEM -> AddInventoryScreen(
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack() }
                    )
                    AssetType.FIELD -> AddFieldScreen(
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack() }
                    )
                    AssetType.BUILDING, AssetType.INFRASTRUCTURE, AssetType.LOCATION -> AddSimpleAssetScreen(
                        type = type,
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack() }
                    )
                    else -> ScreenPlaceholder(
                        stringResource(R.string.nav_assets),
                        stringResource(R.string.placeholder_subtitle)
                    )
                }
            }

            composable<Screen.EditAsset> { entry ->
                val assetId = entry.toRoute<Screen.EditAsset>().assetId
                EditAssetScreen(
                    assetId = assetId,
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() }
                )
            }

            // Full-screen destinations — placeholders replaced per build phase
            composable<Screen.Notifications> {
                val notificationsViewModel: NotificationsViewModel = hiltViewModel()
                LaunchedEffect(notificationsViewModel) {
                    notificationsViewModel.openEvents.collect { target ->
                        when (target) {
                            is NotificationTarget.Task -> navController.navigate(
                                Screen.TaskDetail(target.taskId)
                            ) { launchSingleTop = true }
                            is NotificationTarget.Asset -> navController.navigate(
                                Screen.AssetDetail(target.assetId, target.type)
                            ) { launchSingleTop = true }
                        }
                    }
                }
                NotificationsScreen(
                    viewModel = notificationsViewModel,
                    onBack = { navController.popBackStack() }
                )
            }
            composable<Screen.Calendar> {
                CalendarScreen(
                    onBack = { navController.popBackStack() },
                    onAddTask = { dueDate ->
                        navController.navigate(Screen.AddTask(dueDate = dueDate)) { launchSingleTop = true }
                    },
                    onOpenTask = { taskId ->
                        navController.navigate(Screen.TaskDetail(taskId)) { launchSingleTop = true }
                    }
                )
            }
            composable<Screen.ActivityList> {
                ActivityListScreen(
                    onBack = { navController.popBackStack() },
                    workerEntries = extensionHost.activityListEntries.toList()
                )
            }
            composable<Screen.TaskDetail> { entry ->
                val taskId = entry.toRoute<Screen.TaskDetail>().taskId
                TaskDetailScreen(
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.navigate(Screen.AddTask(taskId = taskId)) { launchSingleTop = true } },
                    infoEntries = extensionHost.taskInfoEntries.toList(),
                    completionEntries = extensionHost.completionEntries.toList(),
                    // "Record feed" on a task opens the prefilled record flow for its
                    // asset, carrying the task id so saving the feed closes that task.
                    onRecordFeed = { assetId, taskId ->
                        navController.navigate(
                            Screen.QuickLog(assetId = assetId, activityType = "FEED", taskId = taskId)
                        ) { launchSingleTop = true }
                    }
                )
            }
            composable<Screen.AddTask> {
                AddTaskScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                    fieldsEntries = extensionHost.taskFieldsEntries.toList(),
                    onNavigate = { route -> navController.navigate(route) { launchSingleTop = true } }
                )
            }
            composable<Screen.ReportDetail> {
                ReportDetailScreen(
                    onBack = { navController.popBackStack() },
                    exportEntries = extensionHost.reportActionEntries.toList()
                )
            }
            composable<Screen.TaskList> {
                TaskListScreen(
                    onOpenTask = { taskId -> navController.navigate(Screen.TaskDetail(taskId)) { launchSingleTop = true } },
                    onAddTask = { navController.navigate(Screen.AddTask()) { launchSingleTop = true } },
                    topBarEntries = extensionHost.topBarEntries.toList(),
                    cardEntries = extensionHost.taskListEntries.toList(),
                    onNavigateRoute = { route -> navController.navigate(route) { launchSingleTop = true } },
                    infoEntries = extensionHost.taskInfoEntries.toList(),
                    completionEntries = extensionHost.completionEntries.toList(),
                    onRecordFeed = { assetId, taskId ->
                        navController.navigate(
                            Screen.QuickLog(assetId = assetId, activityType = "FEED", taskId = taskId)
                        ) { launchSingleTop = true }
                    },
                    onEditTask = { taskId ->
                        navController.navigate(Screen.AddTask(taskId = taskId)) { launchSingleTop = true }
                    }
                )
            }
            composable<Screen.Reports> {
                ReportsScreen(
                    onOpenReport = { type ->
                        navController.navigate(Screen.ReportDetail(type.name)) { launchSingleTop = true }
                    }
                )
            }
            composable<Screen.AssetHub> {
                AssetHubScreen(
                    onOpenType = { type ->
                        navController.navigate(Screen.AssetList(type)) { launchSingleTop = true }
                    },
                    extraContent = {
                        extensionHost.assetHubEntries.forEach { entry ->
                            entry.Content { route ->
                                navController.navigate(route) { launchSingleTop = true }
                            }
                        }
                    }
                )
            }
            composable<Screen.Settings> {
                val settingsViewModel: SettingsViewModel = hiltViewModel()
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenBackupRestore = {
                        navController.navigate(Screen.BackupRestore) { launchSingleTop = true }
                    },
                    onOpenHubPairing = {
                        navController.navigate(Screen.HubPairing) { launchSingleTop = true }
                    },
                    settingsEntries = extensionHost.settingsEntries.toList(),
                    onNavigateRoute = { route ->
                        navController.navigate(route) { launchSingleTop = true }
                    }
                )
            }
            composable<Screen.HubPairing> {
                val pairingViewModel: HubPairingViewModel = hiltViewModel()
                HubPairingScreen(
                    viewModel = pairingViewModel,
                    onBack = { navController.popBackStack() },
                    onDone = { navController.popBackStack() },
                    pairLoginFields = extensionHost.pairLoginFields.toList()
                )
            }
            composable<Screen.QrScanner> {
                val scannerViewModel: QrScannerViewModel = hiltViewModel()
                QrScannerScreen(
                    viewModel = scannerViewModel,
                    onBack = { navController.popBackStack() },
                    onAssetFound = { asset ->
                        navController.navigate(Screen.AssetDetail(assetId = asset.id, type = asset.type)) { launchSingleTop = true }
                    }
                )
            }
            composable<Screen.Camera> {
                CameraCaptureScreen(
                    onDone = { refs ->
                        if (refs.isNotEmpty()) {
                            navController.previousBackStackEntry?.savedStateHandle?.set(
                                CAPTURED_PHOTOS_RESULT_KEY,
                                Json.encodeToString(ListSerializer(CapturedPhotoRef.serializer()), refs)
                            )
                        }
                        navController.popBackStack()
                    },
                    onCancel = { navController.popBackStack() }
                )
            }
            composable<Screen.MapScreen> {
                MapScreen(
                    onBack = { navController.popBackStack() },
                    onOpenField = { fieldId ->
                        navController.navigate(Screen.AssetDetail(fieldId, AssetType.FIELD)) { launchSingleTop = true }
                    }
                )
            }
            composable<Screen.BackupRestore> {
                val backupViewModel: BackupRestoreViewModel = hiltViewModel()
                BackupRestoreScreen(
                    viewModel = backupViewModel,
                    onBack = { navController.popBackStack() }
                )
            }

            // extension navigation destinations (string routes).
            extensionHost.navEntries.forEach { entry ->
                composable(entry.route) {
                    entry.Content(
                        onNavigate = { route ->
                            if (route == "hub-pairing") {
                                navController.navigate(Screen.HubPairing) { launchSingleTop = true }
                            } else {
                                navController.navigate(route) { launchSingleTop = true }
                            }
                        },
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
    FirstSyncDialogHost()

    // System Back on the bottom-bar destinations: every tab page (and Scan) returns to
    // Home first; the app is left only from Home. Pushed screens keep the navigation
    // stack's own one-step back.
    val onTabHost = currentDestination?.hierarchy?.any { it.hasRoute(Screen.TabHost::class) } == true
    val onScan = currentDestination?.hierarchy?.any { it.hasRoute(Screen.QrScanner::class) } == true
    BottomBarBackHandler(
        onTabHost = onTabHost,
        pagerPage = pagerState.currentPage,
        onScan = onScan,
        homePage = PAGE_TODAY
    ) {
        if (onScan) {
            // Scan is a bottom-bar destination pushed over TabHost: return to Home.
            val poppedToTabs = navController.popBackStack(Screen.TabHost::class, false)
            if (!poppedToTabs) {
                navController.goToTab(Screen.TabHost(PAGE_TODAY))
            }
        }
        scope.launch { pagerState.scrollToPage(PAGE_TODAY) }
    }
}

// Owner feedback (build61): the bar must stay visible on EVERY screen — including 2+ levels
// deep (assets > plants, detail screens, calendar, settings…). Only the full-screen Splash and
// Camera capture keep it hidden.
private fun showsBottomBar(destination: NavDestination?): Boolean =
    destination != null && !destination.hierarchy.any {
        it.hasRoute(Screen.Splash::class) ||
            it.hasRoute(Screen.Camera::class)
    }

// build64 — pager page indices for the TabHost destination (owner request 2026-08-14).
// Order matches the swipe order: QuickActions, Dashboard, AssetHub, TaskList, QuickLog, Reports.
const val TAB_PAGE_COUNT = 3
internal const val PAGE_TODAY = 0
internal const val PAGE_RECORD = 1
internal const val PAGE_FARM = 2

/** Maps a Screen route to its TabHost pager page, or null when it is not a tab page. */
private fun tabPageOf(screen: Screen): Int? = when (screen) {
    is Screen.Today -> PAGE_TODAY
    is Screen.Record -> PAGE_RECORD
    is Screen.Farm -> PAGE_FARM
    else -> null
}

@Composable
private fun FarmBottomBar(
    navController: NavHostController,
    pagerState: PagerState,
    currentDestination: NavDestination?
) {
    val scope = rememberCoroutineScope()
    val onTabHost = currentDestination?.hierarchy?.any { it.hasRoute(Screen.TabHost::class) } == true
    val onTab: (Int) -> Unit = { page ->
        if (onTabHost) {
            scope.launch { pagerState.animateScrollToPage(page) }
        } else {
            navController.goToTab(Screen.TabHost(page))
        }
    }
    val onScan = currentDestination?.hierarchy?.any { it.hasRoute(Screen.QrScanner::class) } == true
    val tabs = listOf(
        D5Tab(
            label = stringResource(R.string.d5_today),
            icon = D5IconToday,
            selected = onTabHost && pagerState.currentPage == PAGE_TODAY
        ) { onTab(PAGE_TODAY) },
        D5Tab(
            label = stringResource(R.string.d5_record),
            icon = D5IconRecord,
            selected = onTabHost && pagerState.currentPage == PAGE_RECORD
        ) { onTab(PAGE_RECORD) },
        D5Tab(
            label = stringResource(R.string.d5_scan),
            icon = D5IconScan,
            selected = onScan,
            centerAction = true
        ) {
            navController.navigate(Screen.QrScanner) { launchSingleTop = true }
        },
        D5Tab(
            label = stringResource(R.string.d5_farm),
            icon = D5IconFarm,
            selected = onTabHost && pagerState.currentPage == PAGE_FARM
        ) { onTab(PAGE_FARM) }
    )
    D5TabBar(tabs)
}

/** Standard tab behavior: pop to the graph root and land on a fresh tab root (docs/03 §3).
 *  Deliberately NO saveState/restoreState — restoring resurrects the whole deep stack saved
 *  under a tab route (e.g. AssetDetail), so tapping a tab would dump the user back on the
 *  last asset screen instead of the tab root (owner feedback 2026-08-05). */
private inline fun <reified T : Screen> NavHostController.goToTab(route: T) {
    navigate(route) {
        popUpTo(graph.id)
        launchSingleTop = true
    }
}