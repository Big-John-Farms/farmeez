package com.farmos.mobile.ui.navigation

import com.farmos.mobile.data.local.entity.AssetType
import kotlinx.serialization.Serializable

// docs/03 §5 — full type-safe route set (Gemini's pattern extended to the whole app).
@Serializable
sealed interface Screen {
    @Serializable data object Splash : Screen
    @Serializable data object Today : Screen
    @Serializable data object Record : Screen
    @Serializable data object Farm : Screen
    @Serializable data object Dashboard : Screen
    @Serializable data object QuickActions : Screen
    // build64 — swipeable bottom-nav host: one destination containing a HorizontalPager of the
    // six tab screens (Dashboard, Assets, Tasks, Scan, Add, Reports). `page` is the tab index.
    @Serializable data class TabHost(val page: Int = 0) : Screen
    @Serializable data object Notifications : Screen
    @Serializable data object Calendar : Screen
    @Serializable data object AssetHub : Screen
    @Serializable data class AssetList(val type: AssetType) : Screen
    @Serializable data class AssetDetail(val assetId: String, val type: AssetType) : Screen
    @Serializable data class EditAsset(val assetId: String) : Screen
    @Serializable data class AddAsset(val type: AssetType) : Screen
    @Serializable data object TaskList : Screen
    @Serializable data class TaskDetail(val taskId: String) : Screen
    @Serializable data class AddTask(val taskId: String? = null, val dueDate: Long? = null) : Screen
    @Serializable data object ActivityList : Screen
    @Serializable data class QuickLog(
        val assetId: String? = null,
        val activityType: String? = null,
        val taskId: String? = null
    ) : Screen
    @Serializable data class RecordAmount(val activityType: String? = null) : Screen
    @Serializable data object Reports : Screen
    @Serializable data class ReportDetail(val reportType: String) : Screen
    @Serializable data object Settings : Screen
    @Serializable data object QrScanner : Screen
    @Serializable data class Camera(val returnTo: String) : Screen
    @Serializable data object MapScreen : Screen
    @Serializable data object BackupRestore : Screen
    @Serializable data object HubPairing : Screen
}

// build56 — deep-link keys for MainActivity.EXTRA_DEEP_LINK_TAB. Kept OUT of the Screen
// sealed interface: a companion object there breaks kotlinx.serialization's route
// serializers ("Serializer for class 'Companion' is not found" — owner bug report: the
// Tasks + button crashed the app, build56 APK).
const val NAV_NOTIFICATIONS = "notifications"
