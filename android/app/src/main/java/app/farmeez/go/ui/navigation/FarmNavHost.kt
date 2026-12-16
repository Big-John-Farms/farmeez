package app.farmeez.go.ui.navigation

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
import app.farmeez.go.MainActivity
import app.farmeez.go.R
import app.farmeez.go.data.local.entity.AssetEntity
import app.farmeez.go.data.local.entity.AssetType
import app.farmeez.go.data.media.CapturedPhotoRef
import app.farmeez.go.feature.activities.ActivityListScreen
import app.farmeez.go.feature.activities.QuickLogScreen
import app.farmeez.go.feature.activities.QuickLogViewModel
import app.farmeez.go.feature.animals.AddAnimalScreen
import app.farmeez.go.feature.animals.AnimalDetailScreen
import app.farmeez.go.feature.animals.AnimalListScreen
import app.farmeez.go.feature.assets.AssetHubScreen
import app.farmeez.go.feature.backup.BackupRestoreScreen
import app.farmeez.go.feature.backup.BackupRestoreViewModel
import app.farmeez.go.feature.calendar.CalendarScreen
import app.farmeez.go.feature.camera.CameraCaptureScreen
import app.farmeez.go.feature.camera.CAPTURED_PHOTOS_RESULT_KEY
import app.farmeez.go.feature.dashboard.DashboardScreen
import app.farmeez.go.feature.settings.SettingsScreen
import app.farmeez.go.feature.settings.SettingsViewModel
import app.farmeez.go.feature.equipment.AddEquipmentScreen
import app.farmeez.go.feature.equipment.EquipmentDetailScreen
import app.farmeez.go.feature.equipment.EquipmentListScreen
import app.farmeez.go.feature.fields.FieldDetailScreen
import app.farmeez.go.feature.fields.FieldDetailViewModel
import app.farmeez.go.feature.fields.FieldListScreen
import app.farmeez.go.feature.fields.AddFieldScreen
import app.farmeez.go.feature.edit.EditAssetScreen
import app.farmeez.go.feature.inventory.AddInventoryScreen
import app.farmeez.go.feature.inventory.InventoryDetailScreen
import app.farmeez.go.feature.inventory.InventoryListScreen
import app.farmeez.go.feature.map.MapScreen
import app.farmeez.go.feature.notifications.NotificationsScreen
import app.farmeez.go.feature.notifications.NotificationsViewModel
import app.farmeez.go.feature.notifications.NotificationTarget
import app.farmeez.go.feature.plants.AddPlantScreen
import app.farmeez.go.feature.simpleassets.AddSimpleAssetScreen
import app.farmeez.go.feature.simpleassets.SimpleAssetDetailScreen
import app.farmeez.go.feature.simpleassets.SimpleAssetListScreen
import app.farmeez.go.feature.plants.PlantDetailScreen
import app.farmeez.go.feature.plants.PlantListScreen
import app.farmeez.go.feature.quickactions.QuickActionsScreen
import app.farmeez.go.feature.reports.ReportDetailScreen
import app.farmeez.go.feature.reports.ReportsScreen
import app.farmeez.go.feature.scan.QrScannerScreen
import app.farmeez.go.feature.scan.QrScannerViewModel
import app.farmeez.go.feature.tasks.AddTaskScreen
import app.farmeez.go.feature.tasks.TaskDetailScreen
import app.farmeez.go.feature.tasks.TaskListScreen
import app.farmeez.go.feature.workers.AddWorkerScreen
import app.farmeez.go.feature.workers.WorkerListScreen
import app.farmeez.go.ui.components.ScreenPlaceholder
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
                    navController.navigate(Screen.TabHost()) {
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
                // QuickLog (Add tab) shares this entry, so Camera returns its captures here; read
                // once per pop (the pushed QuickLog destination below uses its own entry).
                val quickLogViewModel: QuickLogViewModel = hiltViewModel()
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
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        PAGE_QUICK_ACTIONS -> QuickActionsScreen(
                            // Pager page 0 has nothing above it to pop; back returns to Dashboard.
                            onBack = { scope.launch { pagerState.animateScrollToPage(PAGE_DASHBOARD) } },
                            onNavigate = navigateToScreen
                        )
                        PAGE_DASHBOARD -> DashboardScreen(
                            onNavigate = navigateToScreen,
                            onOpenTask = { taskId ->
                                navController.navigate(Screen.TaskDetail(taskId)) { launchSingleTop = true }
                            }
                        )
                        PAGE_ASSET_HUB -> AssetHubScreen(
                            onOpenType = { type ->
                                navController.navigate(Screen.AssetList(type)) { launchSingleTop = true }
                            },
                            onOpenWorkers = { navController.navigate(Screen.WorkerList) { launchSingleTop = true } }
                        )
                        PAGE_TASK_LIST -> TaskListScreen(
                            onOpenTask = { taskId -> navController.navigate(Screen.TaskDetail(taskId)) { launchSingleTop = true } },
                            onAddTask = { navController.navigate(Screen.AddTask()) { launchSingleTop = true } },
                            onOpenWorkers = { navController.navigate(Screen.WorkerList) { launchSingleTop = true } }
                        )
                        PAGE_QUICK_LOG -> QuickLogScreen(
                            viewModel = quickLogViewModel,
                            // The Add-tab QuickLog lives on the pager: back/saved both consume the
                            // form and land back on the Dashboard page (no back-stack to pop).
                            onBack = {
                                quickLogViewModel.consumeSaved()
                                scope.launch { pagerState.animateScrollToPage(PAGE_DASHBOARD) }
                            },
                            onSaved = {
                                quickLogViewModel.consumeSaved()
                                scope.launch { pagerState.animateScrollToPage(PAGE_DASHBOARD) }
                            },
                            onAddPhoto = { navController.navigate(Screen.Camera(returnTo = "quicklog")) },
                            onManageInventory = {
                                navController.navigate(Screen.AssetList(AssetType.INVENTORY_ITEM)) { launchSingleTop = true }
                            }
                        )
                        PAGE_REPORTS -> ReportsScreen(
                            onOpenReport = { type ->
                                navController.navigate(Screen.ReportDetail(type.name)) { launchSingleTop = true }
                            }
                        )
                    }
                }
            }

            // QuickLog as a pushed destination (asset-detail quick actions), pre-filled by the
            // route (assetId + activityType). The Add-tab QuickLog lives in the TabHost pager
            // above; this route is a fresh form scoped to its own back-stack entry.
            composable<Screen.QuickLog> { entry ->
                val leaveQuickLog: () -> Unit = {
                    if (!navController.popBackStack()) {
                        navController.goToTab(Screen.TabHost(PAGE_QUICK_LOG))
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
                    onAddPhoto = { navController.navigate(Screen.Camera(returnTo = "quicklog")) },
                    onManageInventory = {
                        navController.navigate(Screen.AssetList(AssetType.INVENTORY_ITEM)) { launchSingleTop = true }
                    }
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
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_ASSET_HUB)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.ANIMAL -> AnimalDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_ASSET_HUB)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.EQUIPMENT -> EquipmentDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_ASSET_HUB)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.INVENTORY_ITEM -> InventoryDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_ASSET_HUB)) },
                        onQuickAction = { type ->
                            navController.navigate(Screen.QuickLog(assetId = route.assetId, activityType = type.name)) { launchSingleTop = true }
                        },
                        onEdit = { navController.navigate(Screen.EditAsset(assetId = route.assetId)) { launchSingleTop = true } }
                    )
                    AssetType.FIELD -> FieldDetailScreen(
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_ASSET_HUB)) },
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
                        onBack = { if (!navController.popBackStack()) navController.goToTab(Screen.TabHost(PAGE_ASSET_HUB)) },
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
                ActivityListScreen(onBack = { navController.popBackStack() })
            }
            composable<Screen.TaskDetail> { entry ->
                val taskId = entry.toRoute<Screen.TaskDetail>().taskId
                TaskDetailScreen(
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.navigate(Screen.AddTask(taskId = taskId)) { launchSingleTop = true } }
                )
            }
            composable<Screen.AddTask> {
                AddTaskScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() },
                    onAddWorker = { navController.navigate(Screen.AddWorker()) { launchSingleTop = true } }
                )
            }
            composable<Screen.ReportDetail> {
                ReportDetailScreen(onBack = { navController.popBackStack() })
            }
            composable<Screen.Settings> {
                val settingsViewModel: SettingsViewModel = hiltViewModel()
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onBack = { navController.popBackStack() },
                    onOpenBackupRestore = {
                        navController.navigate(Screen.BackupRestore) { launchSingleTop = true }
                    }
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
            composable<Screen.WorkerList> {
                WorkerListScreen(
                    onBack = { navController.popBackStack() },
                    onAddWorker = { navController.navigate(Screen.AddWorker()) { launchSingleTop = true } },
                    onEditWorker = { workerId -> navController.navigate(Screen.AddWorker(workerId)) { launchSingleTop = true } }
                )
            }
            composable<Screen.AddWorker> {
                AddWorkerScreen(
                    onBack = { navController.popBackStack() },
                    onSaved = { navController.popBackStack() }
                )
            }
        }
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
const val TAB_PAGE_COUNT = 6
private const val PAGE_QUICK_ACTIONS = 0
private const val PAGE_DASHBOARD = 1
private const val PAGE_ASSET_HUB = 2
private const val PAGE_TASK_LIST = 3
private const val PAGE_QUICK_LOG = 4
private const val PAGE_REPORTS = 5

/** Maps a Screen route to its TabHost pager page, or null when it is not a tab page. */
private fun tabPageOf(screen: Screen): Int? = when (screen) {
    is Screen.QuickActions -> PAGE_QUICK_ACTIONS
    is Screen.Dashboard -> PAGE_DASHBOARD
    is Screen.AssetHub -> PAGE_ASSET_HUB
    is Screen.TaskList -> PAGE_TASK_LIST
    is Screen.QuickLog -> PAGE_QUICK_LOG
    is Screen.Reports -> PAGE_REPORTS
    else -> null
}

private class BarItem(
    val page: Int?, // pager page index, or null for non-pager routes (e.g. Scan)
    val routeClasses: List<KClass<out Screen>>, // selection fallback for non-TabHost destinations
    val labelRes: Int,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@Composable
private fun FarmBottomBar(
    navController: NavHostController,
    pagerState: PagerState,
    currentDestination: NavDestination?
) {
    val scope = rememberCoroutineScope()
    // Open a pager page: animate the pager when TabHost is current, else land on a fresh
    // TabHost at that page (matching navigateToScreen semantics used by in-tab callbacks).
    val onTabPage: (Int) -> Unit = { page ->
        if (currentDestination?.hierarchy?.any { it.hasRoute(Screen.TabHost::class) } == true) {
            scope.launch { pagerState.animateScrollToPage(page) }
        } else {
            navController.goToTab(Screen.TabHost(page))
        }
    }

    val items = listOf(
        BarItem(PAGE_DASHBOARD, listOf(Screen.Dashboard::class), R.string.nav_dashboard, Icons.Rounded.Cottage) {
            onTabPage(PAGE_DASHBOARD)
        },
        // Asset deep routes (list/detail/add/edit) keep the Assets item highlighted so pushed
        // screens no longer look "misrouted" with nothing selected.
        BarItem(
            PAGE_ASSET_HUB,
            listOf(
                Screen.AssetHub::class, Screen.AssetList::class, Screen.AssetDetail::class,
                Screen.AddAsset::class, Screen.EditAsset::class, Screen.MapScreen::class
            ),
            R.string.nav_assets, Icons.Rounded.Eco
        ) {
            onTabPage(PAGE_ASSET_HUB)
        },
        BarItem(PAGE_TASK_LIST, listOf(Screen.TaskList::class, Screen.TaskDetail::class, Screen.AddTask::class, Screen.Calendar::class), R.string.nav_tasks, Icons.Rounded.TaskAlt) {
            onTabPage(PAGE_TASK_LIST)
        },
        // Scan stays a full-screen route (CameraX), not a pager page.
        BarItem(null, listOf(Screen.QrScanner::class), R.string.nav_scan, Icons.Rounded.QrCodeScanner) {
            navController.navigate(Screen.QrScanner) { launchSingleTop = true }
        },
        // build64 — the Add tab now opens the QuickActions launcher (pager page 0), which hosts
        // the "New activity" QuickLog tile and the rest of the action grid.
        BarItem(PAGE_QUICK_ACTIONS, listOf(Screen.QuickActions::class, Screen.QuickLog::class, Screen.ActivityList::class), R.string.nav_add, Icons.Rounded.AddCircle) {
            onTabPage(PAGE_QUICK_ACTIONS)
        },
        BarItem(PAGE_REPORTS, listOf(Screen.Reports::class, Screen.ReportDetail::class), R.string.nav_reports, Icons.Rounded.BarChart) {
            onTabPage(PAGE_REPORTS)
        }
    )

    NavigationBar {
        items.forEach { item ->
            // Selection tracks the live pager page while on TabHost; elsewhere the route
            // hierarchy decides (e.g. Scan highlights on QrScanner).
            val selected = when {
                currentDestination?.hierarchy?.any { it.hasRoute(Screen.TabHost::class) } == true &&
                    item.page != null -> pagerState.currentPage == item.page
                item.routeClasses.isNotEmpty() ->
                    currentDestination?.hierarchy?.any { dest ->
                        item.routeClasses.any { dest.hasRoute(it) }
                    } == true
                else -> false
            }
            NavigationBarItem(
                selected = selected,
                onClick = item.onClick,
                // Icon-only bar (owner feedback 2026-08-05): 6 text labels at 12sp mangled on
                // narrow screens (Thai wraps/ellipsizes); the icons read instantly on their own.
                icon = {
                    Icon(
                        item.icon,
                        contentDescription = stringResource(item.labelRes),
                        modifier = Modifier.size(26.dp)
                    )
                },
                label = null
            )
        }
    }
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