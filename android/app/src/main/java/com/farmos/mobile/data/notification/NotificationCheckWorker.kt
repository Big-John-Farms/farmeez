package com.farmos.mobile.data.notification

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.farmos.mobile.R
import com.farmos.mobile.data.backup.PhoneBackup
import com.farmos.mobile.data.local.dao.AssetDao
import com.farmos.mobile.data.local.dao.EquipmentDetailsDao
import com.farmos.mobile.data.local.dao.InventoryDetailsDao
import com.farmos.mobile.data.local.dao.PlantDetailsDao
import com.farmos.mobile.data.local.dao.ReminderDao
import com.farmos.mobile.data.local.dao.TaskDao
import com.farmos.mobile.data.local.dao.WeatherCacheDao
import com.farmos.mobile.data.local.entity.NotificationType
import com.farmos.mobile.data.local.entity.ReminderType
import com.farmos.mobile.data.prefs.UserPrefsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import timber.log.Timber

// docs/02 §12 — periodic (15 min) repository-layer check. Every trigger maps to a
// NotificationType and posts via NotificationPoster (per-day dedup lives there). Each check is
// isolated — one bad DAO call never fails the whole worker.
@HiltWorker
class NotificationCheckWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val taskDao: TaskDao,
    private val plantDetailsDao: PlantDetailsDao,
    private val animalDetailsDao: com.farmos.mobile.data.local.dao.AnimalDetailsDao,
    private val reminderDao: ReminderDao,
    private val equipmentDetailsDao: EquipmentDetailsDao,
    private val inventoryDetailsDao: InventoryDetailsDao,
    private val weatherCacheDao: WeatherCacheDao,
    private val assetDao: AssetDao,
    private val poster: NotificationPoster,
    private val prefsRepository: UserPrefsRepository
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // docs/02 §12 (Step 24) — master notifications switch; skip every trigger when off.
        if (!prefsRepository.prefs.first().notificationsEnabled) return Result.success()
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val startOfDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .atStartOfDay(zone).toInstant().toEpochMilli()
        val endOfDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val horizon = now + HORIZON_MS

        runCatching { checkTasksDue(startOfDay, endOfDay) }.onFailure { Timber.e(it, "task-due check failed") }
        runCatching { checkTasksUpcoming(now, horizon) }.onFailure { Timber.e(it, "task-upcoming check failed") }
        runCatching { checkTasksOverdue(now) }.onFailure { Timber.e(it, "task-overdue check failed") }
        runCatching { checkHarvestDue(now, horizon) }.onFailure { Timber.e(it, "harvest-due check failed") }
        runCatching { checkVaccinationsDue(horizon) }.onFailure { Timber.e(it, "vaccination check failed") }
        runCatching { checkExpectedBirth(horizon) }.onFailure { Timber.e(it, "expected-birth check failed") }
        runCatching { checkExpiry(now, horizon) }.onFailure { Timber.e(it, "expiry check failed") }
        runCatching { checkMaintenanceDue(horizon) }.onFailure { Timber.e(it, "maintenance-due check failed") }
        runCatching { checkLowStock() }.onFailure { Timber.e(it, "low-stock check failed") }
        runCatching { checkWeather() }.onFailure { Timber.e(it, "weather check failed") }
        runCatching { checkBackupReminder(now) }.onFailure { Timber.e(it, "backup-reminder check failed") }
        runCatching { checkPhoneBackupReminder(now) }.onFailure { Timber.e(it, "phone-backup check failed") }
        return Result.success()
    }

    // docs/02 §12 — Task Due: dueDate inside today, status != COMPLETED (DAO already filters).
    private suspend fun checkTasksDue(startOfDay: Long, endOfDay: Long) {
        taskDao.getToday(startOfDay, endOfDay).first().forEach { task ->
            poster.post(
                type = NotificationType.TASK_DUE,
                title = applicationContext.getString(R.string.notif_task_due, task.title),
                body = task.title,
                relatedTaskId = task.id
            )
        }
    }

    // docs/02 §12 — Task Overdue: dueDate before now, status != COMPLETED.
    private suspend fun checkTasksOverdue(now: Long) {
        taskDao.getOverdue(now).first().forEach { task ->
            poster.post(
                type = NotificationType.TASK_OVERDUE,
                title = applicationContext.getString(R.string.notif_task_overdue, task.title),
                body = task.title,
                relatedTaskId = task.id
            )
        }
    }

    // build61 — Upcoming: dueDate in the next 3 days (after today), any worker's task.
    private suspend fun checkTasksUpcoming(now: Long, horizon: Long) {
        taskDao.getDueBetween(now, horizon).first().forEach { task ->
            poster.post(
                type = NotificationType.TASK_UPCOMING,
                title = applicationContext.getString(R.string.notif_task_upcoming, task.title),
                body = task.title,
                relatedTaskId = task.id
            )
        }
    }

    // build61 — Expected birth: BREEDING set expectedBirthDate; remind when it nears.
    private suspend fun checkExpectedBirth(horizon: Long) {
        animalDetailsDao.getExpectedBirthDue(System.currentTimeMillis(), horizon).first().forEach { details ->
            val name = assetName(details.assetId)
            poster.post(
                type = NotificationType.BIRTH_EXPECTED,
                title = applicationContext.getString(R.string.notif_birth_expected, name ?: "\u2014"),
                body = name ?: "\u2014",
                relatedAssetId = details.assetId
            )
        }
    }

    // build61 — Inventory expiry: expiryDate within the next 3 days (spoilage warning).
    private suspend fun checkExpiry(now: Long, horizon: Long) {
        inventoryDetailsDao.getExpiring(now, horizon).first().forEach { details ->
            val name = assetName(details.assetId)
            poster.post(
                type = NotificationType.EXPIRY_REMINDER,
                title = applicationContext.getString(R.string.notif_expiry_due, name ?: "\u2014"),
                body = name ?: "\u2014",
                relatedAssetId = details.assetId
            )
        }
    }

    // docs/02 §12 — Harvest Due: expectedHarvestDate within the next 3 days.
    private suspend fun checkHarvestDue(now: Long, horizon: Long) {
        plantDetailsDao.getHarvestDue(now, horizon).first().forEach { row ->
            poster.post(
                type = NotificationType.HARVEST_REMINDER,
                title = applicationContext.getString(R.string.notif_harvest_due, row.asset.name),
                body = row.asset.name,
                relatedAssetId = row.asset.id
            )
        }
    }

    // docs/02 §12 — Vaccination Due: VACCINATION reminder rows due within 3 days and not completed.
    private suspend fun checkVaccinationsDue(horizon: Long) {
        reminderDao.getUpcoming().first()
            .filter { it.type == ReminderType.VACCINATION && !it.isCompleted && it.dueDate <= horizon }
            .forEach { reminder ->
                val name = assetName(reminder.assetId)
                poster.post(
                    type = NotificationType.VACCINATION_REMINDER,
                    title = applicationContext.getString(R.string.notif_vaccination_due, name ?: "\u2014"),
                    body = name ?: "\u2014",
                    relatedAssetId = reminder.assetId
                )
            }
    }

    // docs/02 §12 — Maintenance Due: nextServiceDate reached within the next 3 days.
    private suspend fun checkMaintenanceDue(horizon: Long) {
        equipmentDetailsDao.getMaintenanceDue(horizon).first().forEach { row ->
            poster.post(
                type = NotificationType.MAINTENANCE_DUE,
                title = applicationContext.getString(R.string.notif_maintenance_due, row.asset.name),
                body = row.asset.name,
                relatedAssetId = row.asset.id
            )
        }
    }

    // docs/02 §12 — Inventory Low: quantity <= minimumStock (DAO filters archived).
    private suspend fun checkLowStock() {
        inventoryDetailsDao.getLowStockAssets().first().forEach { row ->
            val details = row.details
            poster.post(
                type = NotificationType.LOW_INVENTORY,
                title = applicationContext.getString(R.string.notif_low_stock, row.asset.name),
                body = applicationContext.getString(
                    R.string.notif_low_stock_body,
                    trim(details?.quantity ?: 0.0),
                    details?.unit.orEmpty(),
                    trim(details?.minimumStock ?: 0.0)
                ),
                relatedAssetId = row.asset.id
            )
        }
    }

    // docs/02 §12 — Weather Alert: threshold-shaped payloads written by WeatherRepository
    // from the farm's own sensors through the Hub (DATA_SOURCES.md: no external weather
    // service). No Hub and no readings means no cache row, so nothing is posted.
    private suspend fun checkWeather() {
        val cached = weatherCacheDao.getLatest() ?: return
        if (cached.payloadJson.isBlank()) return
        val payload = runCatching { JSONObject(cached.payloadJson) }.getOrNull() ?: return
        val alertRes = when {
            listOf("rain", "precip", "precipitation", "precipitation_mm")
                .any { payload.optDouble(it, -1.0) >= 35.0 } -> R.string.notif_weather_rain
            listOf("temp", "temperature", "temp_c")
                .any { payload.optDouble(it, -1.0) >= 40.0 } -> R.string.notif_weather_heat
            listOf("windSpeed", "wind", "wind_kph")
                .any { payload.optDouble(it, -1.0) >= 60.0 } -> R.string.notif_weather_wind
            else -> return
        }
        poster.post(
            type = NotificationType.WEATHER_ALERT,
            title = applicationContext.getString(R.string.notif_weather_alert),
            body = applicationContext.getString(alertRes)
        )
    }

    // docs/02 §12 — Backup Reminder: last successful backup older than 24h. Silent while the key
    // is unset (fresh installs / pre-Step-22) — avoids a day-one nag before backup infra exists.
    private suspend fun checkBackupReminder(now: Long) {
        val prefs = applicationContext.getSharedPreferences("farm_prefs", Context.MODE_PRIVATE)
        val lastBackup = prefs.getLong("last_backup_timestamp", -1L)
        if (lastBackup == -1L || now - lastBackup <= BACKUP_WINDOW_MS) return
        poster.post(
            type = NotificationType.BACKUP_REMINDER,
            title = applicationContext.getString(R.string.notif_backup_reminder),
            body = applicationContext.getString(R.string.notif_backup_reminder_body)
        )
    }

    // A2.7 (G31) — 7-day reminder for the folder backup the farmer set up. Silent when no
    // folder was chosen (nothing was promised) and whenever a file is younger than a week.
    private suspend fun checkPhoneBackupReminder(now: Long) {
        val prefs = prefsRepository.prefs.first()
        if (prefs.backupFolderUri.isNullOrBlank()) return
        if (!PhoneBackup.isReminderDue(prefs.phoneBackupAt, now)) return
        poster.post(
            type = NotificationType.PHONE_BACKUP_REMINDER,
            title = applicationContext.getString(R.string.notif_phone_backup_reminder),
            body = applicationContext.getString(R.string.notif_phone_backup_reminder_body)
        )
    }

    private suspend fun assetName(assetId: String?): String? =
        assetId?.let { assetDao.getById(it).first()?.name }

    private fun trim(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()

    private companion object {
        const val HORIZON_MS = 3L * 24 * 60 * 60 * 1000
        const val BACKUP_WINDOW_MS = 24L * 60 * 60 * 1000
    }
}
