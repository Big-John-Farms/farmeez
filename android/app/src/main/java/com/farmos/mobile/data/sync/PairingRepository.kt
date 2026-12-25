package com.farmos.mobile.data.sync

import android.os.Build
import androidx.room.withTransaction
import app.farmeez.model.Capabilities
import app.farmeez.model.HubInfo
import app.farmeez.model.PairCompleteRequest
import app.farmeez.sync.HubApi
import app.farmeez.sync.HubApiException
import app.farmeez.sync.createHubApi
import app.farmeez.sync.fingerprintGroups
import app.farmeez.sync.parsePairingUri
import app.farmeez.sync.rootCaDer
import app.farmeez.sync.sha256Hex
import app.farmeez.sync.verifyRootCa
import com.farmos.mobile.BuildConfig
import com.farmos.mobile.data.local.FarmDatabase
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.prefs.UserPrefsRepository
import java.io.IOException
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class PairingError {
    INVALID_QR,
    INVALID_ADDRESS,
    CODE_REQUIRED,
    MISMATCH,
    UNREACHABLE,
    UNAUTHORIZED,
    FORBIDDEN,
    RATE_LIMITED,
    DEMO_ACTIVE,
    GENERIC
}

class PairingFailure(
    val reason: PairingError,
    val detail: String? = null,
    cause: Throwable? = null
) : Exception(detail ?: reason.name, cause)

data class HubStatus(
    val paired: Boolean = false,
    val hubName: String? = null,
    val hubUrl: String? = null,
    val username: String? = null,
    val role: String? = null,
    val everPaired: Boolean = false,
    val unpairedByHub: Boolean = false
)

/** A QR-verified or fingerprint-confirmed Hub ready for the sign-in form. */
data class PreparedPairing(
    val hubUrl: String,
    val hubId: String,
    val hubName: String,
    val caDer: ByteArray,
    val code: String,
    val singleScan: Boolean = false,
    val targetName: String? = null,
    val syncEpoch: String? = null
)

/** Manual entry result: the downloaded root CA and its grouped first fingerprint. */
data class ManualFingerprint(
    val hubUrl: String,
    val caDer: ByteArray,
    val fingerprint: String
)

data class PairingResult(
    val hubName: String,
    val username: String,
    val role: String?,
    val displayName: String? = null
)

data class StoredHub(
    val hubUrl: String,
    val hubId: String,
    val deviceId: String,
    val hubName: String?,
    val caDer: ByteArray,
    val username: String?,
    val role: String?
)

@Singleton
class PairingRepository @Inject constructor(
    private val database: FarmDatabase,
    private val tokenStore: TokenStore,
    // Optional so plain unit tests keep their two-argument construction. Hilt supplies it.
    private val prefsRepository: UserPrefsRepository? = null
) {
    internal var caFetcher: RootCaFetcher = OneOffCaFetch
    internal var apiFactory: (String, ByteArray, suspend () -> String?) -> HubApi =
        { baseUrl, caDer, tokenProvider ->
            createHubApi(PinnedTrust.okHttpClient(caDer), baseUrl, tokenProvider)
        }

    /** the sample farm is offline; pairing waits until the farmer leaves demo mode. */
    suspend fun demoActive(): Boolean =
        prefsRepository?.prefs?.first()?.demoMode == true

    private suspend fun refuseInDemo() {
        if (demoActive()) throw PairingFailure(PairingError.DEMO_ACTIVE)
    }

    fun observeStatus(): Flow<HubStatus> =
        database.syncKvDao().observeAll().map { rows ->
            val map = rows.associate { it.key to it.value }
            statusFromMap(map)
        }.distinctUntilChanged()

    suspend fun currentStatus(): HubStatus =
        statusFromMap(database.syncKvDao().getAll().associate { it.key to it.value })

    private fun statusFromMap(map: Map<String, String>): HubStatus {
        val paired = !map[KEY_DEVICE_ID].isNullOrBlank()
        val everPaired = !map[KEY_HUB_ID].isNullOrBlank() || !map["last_sync_at"].isNullOrBlank()
        val unpairedByHub = map["sync_state"] == "UNPAIRED_BY_HUB"
        if (!paired) {
            return HubStatus(everPaired = everPaired, unpairedByHub = unpairedByHub)
        }
        return HubStatus(
            paired = true,
            hubName = map[KEY_HUB_NAME],
            hubUrl = map[KEY_HUB_URL],
            username = map[KEY_HUB_USER],
            role = map[KEY_HUB_ROLE],
            everPaired = true
        )
    }

    private fun normalizeHubUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.contains("://") && !trimmed.startsWith("https://")) {
            throw PairingFailure(PairingError.INVALID_ADDRESS)
        }
        // A bare host such as 192.0.2.105:8080 gets HTTPS added for the user.
        val withoutTrailingSlash = trimmed.trimEnd('/')
        val url = if (trimmed.startsWith("https://")) withoutTrailingSlash else "https://$withoutTrailingSlash"
        if (url.length <= "https://".length || url.any { it.isWhitespace() }) {
            throw PairingFailure(PairingError.INVALID_ADDRESS)
        }
        return url
    }

    private suspend fun fetchInfo(api: HubApi): HubInfo = try {
        api.hubInfo()
    } catch (e: IOException) {
        throw PairingFailure(PairingError.UNREACHABLE, cause = e)
    } catch (e: HubApiException) {
        throw PairingFailure(PairingError.UNREACHABLE, cause = e)
    } catch (e: Exception) {
        throw PairingFailure(PairingError.UNREACHABLE, cause = e)
    }

    private suspend fun fetchRootBytes(hubUrl: String): ByteArray = try {
        caFetcher.fetch(hubUrl)
    } catch (e: IOException) {
        throw PairingFailure(PairingError.UNREACHABLE, cause = e)
    } catch (e: Exception) {
        throw PairingFailure(PairingError.UNREACHABLE, cause = e)
    }

    /** QR flow steps 2–5: parse, fetch /ca.crt, verify hash, check Hub id. */
    suspend fun prepareFromQr(uri: String): PreparedPairing {
        refuseInDemo()
        val payload = try {
            parsePairingUri(uri)
        } catch (e: Exception) {
            throw PairingFailure(PairingError.INVALID_QR, cause = e)
        }
        val hubUrl = normalizeHubUrl(payload.hub)
        val caBytes = fetchRootBytes(hubUrl)
        val caDer = try {
            verifyRootCa(caBytes, payload.ca)
        } catch (e: app.farmeez.sync.FingerprintMismatchException) {
            throw PairingFailure(PairingError.MISMATCH, cause = e)
        } catch (e: Exception) {
            throw PairingFailure(PairingError.GENERIC, cause = e)
        }
        val api = apiFactory(hubUrl, caDer) { null }
        val info = fetchInfo(api)
        if (info.hubId != payload.hid) throw PairingFailure(PairingError.MISMATCH)
        return PreparedPairing(
            hubUrl = hubUrl,
            hubId = info.hubId,
            hubName = info.name.ifBlank { hubUrl },
            caDer = caDer,
            code = payload.pc.trim(),
            singleScan = payload.p == 1,
            targetName = payload.u?.trim()?.takeIf { it.isNotEmpty() },
            syncEpoch = info.syncEpoch
        )
    }

    /** Manual flow: fetch /ca.crt once, return DER + fingerprint groups for confirmation. */
    suspend fun prepareManual(hubUrlRaw: String): ManualFingerprint {
        refuseInDemo()
        val hubUrl = normalizeHubUrl(hubUrlRaw)
        val caBytes = fetchRootBytes(hubUrl)
        val caDer = try {
            rootCaDer(caBytes)
        } catch (e: Exception) {
            throw PairingFailure(PairingError.GENERIC, cause = e)
        }
        return ManualFingerprint(
            hubUrl = hubUrl,
            caDer = caDer,
            fingerprint = fingerprintGroups(sha256Hex(caDer))
        )
    }

    /** Manual flow after the user confirms the fingerprint: pin and read Hub info. */
    suspend fun confirmManual(fingerprint: ManualFingerprint, code: String): PreparedPairing {
        refuseInDemo()
        val api = apiFactory(fingerprint.hubUrl, fingerprint.caDer) { null }
        val info = fetchInfo(api)
        return PreparedPairing(
            hubUrl = fingerprint.hubUrl,
            hubId = info.hubId,
            hubName = info.name.ifBlank { fingerprint.hubUrl },
            caDer = fingerprint.caDer,
            code = code.trim(),
            syncEpoch = info.syncEpoch
        )
    }

    /** Outbox rows a switch to this Hub would clear: unsent work of the old Hub.
     *  Zero for the same Hub, or when nothing was ever paired. */
    suspend fun unsentCountForSwitch(targetHubId: String): Int {
        val oldHubId = database.syncKvDao().get(KEY_HUB_ID)
        if (oldHubId.isNullOrBlank() || oldHubId == targetHubId) return 0
        return database.syncOutboxDao().getAll().count { it.state != "SENT" }
    }

    /** Sign-in + pair/complete; stores token and pairing metadata on success. */
    suspend fun pair(
        prepared: PreparedPairing,
        username: String,
        password: String?,
        extra: Map<String, String> = emptyMap()
    ): PairingResult {
        refuseInDemo()
        val api = apiFactory(prepared.hubUrl, prepared.caDer) { null }
        val singleScan = prepared.singleScan
        val request = PairCompleteRequest(
            code = prepared.code,
            username = if (singleScan) null else username.trim(),
            password = if (singleScan) null else password?.takeIf { it.isNotEmpty() },
            deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android" },
            platform = "android",
            appVersion = BuildConfig.VERSION_NAME,
            appCapabilities = Capabilities.CORE.all.toList(),
            extra = extra.filterValues { it.isNotBlank() }
        )
        val response = try {
            api.pairComplete(request)
        } catch (e: HubApiException) {
            throw PairingFailure(
                when (e.status) {
                    401 -> PairingError.UNAUTHORIZED
                    403 -> PairingError.FORBIDDEN
                    429 -> PairingError.RATE_LIMITED
                    else -> PairingError.GENERIC
                },
                cause = e
            )
        } catch (e: IOException) {
            throw PairingFailure(PairingError.UNREACHABLE, cause = e)
        } catch (e: Exception) {
            throw PairingFailure(PairingError.GENERIC, cause = e)
        }
        if (response.hubId != prepared.hubId) throw PairingFailure(PairingError.MISMATCH)
        try {
            tokenStore.saveToken(response.token)
        } catch (e: Exception) {
            throw PairingFailure(PairingError.GENERIC, cause = e)
        }
        val caB64 = Base64.getEncoder().encodeToString(prepared.caDer)
        val oldHubId = database.syncKvDao().get(KEY_HUB_ID)
        val hubChanged = !oldHubId.isNullOrBlank() && oldHubId != response.hubId
        val oldEpoch = database.syncKvDao().get(KEY_EPOCH)
        val epochChanged = !prepared.syncEpoch.isNullOrBlank() && prepared.syncEpoch != oldEpoch
        try {
            database.withTransaction {
                put(KEY_HUB_URL, prepared.hubUrl)
                put(KEY_HUB_ID, response.hubId)
                put(KEY_DEVICE_ID, response.deviceId)
                put(KEY_HUB_NAME, prepared.hubName)
                put(KEY_HUB_CA, caB64)
                put(KEY_HUB_USER, response.user.username)
                put(KEY_HUB_USER_ID, response.user.id)
                response.user.role?.let { put(KEY_HUB_ROLE, it) }
                if (prepared.syncEpoch.isNullOrBlank()) {
                    database.syncKvDao().remove(KEY_EPOCH)
                } else {
                    put(KEY_EPOCH, prepared.syncEpoch)
                }
                put(KEY_FIRST_SYNC_PROMPT, "1")
                database.syncKvDao().remove(KEY_SYNC_STATE)
                if (hubChanged) {
                    // Different Hub: do not push old-Hub revs/outbox; first-sync asks before upload.
                    database.assetDao().clearRevs()
                    database.activityDao().clearRevs()
                    database.taskDao().clearRevs()
                    database.photoDao().clearRevs()
                    database.photoDao().reofferUploaded()
                    database.syncOutboxDao().clear()
                    database.syncKvDao().remove(KEY_CURSOR)
                    // N1: the opening balance belongs to the old Hub's cash book. Keeping it
                    // would add the old farm's opening money to the new Hub's offline total.
                    database.syncKvDao().remove(KEY_OPENING_BALANCE)
                } else if (epochChanged) {
                    // Same Hub restored from an older copy: keep the queued work, but
                    // re-offer it against the new epoch with no stale revisions.
                    database.assetDao().clearRevs()
                    database.activityDao().clearRevs()
                    database.taskDao().clearRevs()
                    database.photoDao().clearRevs()
                    database.photoDao().reofferUploaded()
                    database.syncOutboxDao().reopenSent()
                    database.syncOutboxDao().clearPendingBaseRevs()
                    database.syncKvDao().remove(KEY_CURSOR)
                }
            }
        } catch (e: Exception) {
            // Avoid an orphan token when the metadata write fails.
            runCatching { tokenStore.clearToken() }
            throw PairingFailure(PairingError.GENERIC, cause = e)
        }
        val displayName = response.user.displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: prepared.targetName
        return PairingResult(
            hubName = prepared.hubName,
            username = response.user.username,
            role = response.user.role,
            displayName = displayName
        )
    }

    private suspend fun put(key: String, value: String) {
        database.syncKvDao().put(SyncKvEntity(key, value))
    }

    /** Unpair removes credentials/pairing metadata but keeps all farm data and cursor. */
    suspend fun unpair() {
        tokenStore.clearToken()
        database.withTransaction {
            listOf(KEY_HUB_URL, KEY_DEVICE_ID, KEY_HUB_NAME, KEY_HUB_CA, KEY_HUB_USER, KEY_HUB_ROLE, KEY_HUB_USER_ID)
                .forEach { database.syncKvDao().remove(it) }
        }
    }

    /** 401 device_revoked: clear token/device pairing but keep farm data and Hub cursor. */
    suspend fun markRevokedByHub() {
        tokenStore.clearToken()
        database.withTransaction {
            listOf(KEY_HUB_URL, KEY_DEVICE_ID, KEY_HUB_NAME, KEY_HUB_CA, KEY_HUB_USER, KEY_HUB_ROLE, KEY_HUB_USER_ID)
                .forEach { database.syncKvDao().remove(it) }
            put(KEY_SYNC_STATE, "UNPAIRED_BY_HUB")
        }
    }

    suspend fun storedHub(): StoredHub? {
        val map = database.syncKvDao().getAll().associate { it.key to it.value }
        val deviceId = map[KEY_DEVICE_ID]?.takeIf { it.isNotBlank() } ?: return null
        val hubUrl = map[KEY_HUB_URL]?.takeIf { it.isNotBlank() } ?: return null
        val hubId = map[KEY_HUB_ID]?.takeIf { it.isNotBlank() } ?: return null
        val caB64 = map[KEY_HUB_CA]?.takeIf { it.isNotBlank() } ?: return null
        val caDer = runCatching { Base64.getDecoder().decode(caB64) }.getOrNull() ?: return null
        return StoredHub(
            hubUrl = hubUrl,
            hubId = hubId,
            deviceId = deviceId,
            hubName = map[KEY_HUB_NAME],
            caDer = caDer,
            username = map[KEY_HUB_USER],
            role = map[KEY_HUB_ROLE]
        )
    }

    /** API client for the stored Hub, or null when not paired. Token is loaded per request. */
    suspend fun storedHubApi(): HubApi? {
        // demo mode makes no network calls, so nothing gets a client.
        if (demoActive()) return null
        val hub = storedHub() ?: return null
        return apiFactory(hub.hubUrl, hub.caDer) { tokenStore.loadToken() }
    }

    companion object {
        const val KEY_HUB_URL = "hub_url"
        const val KEY_HUB_ID = "hub_id"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_HUB_NAME = "hub_name"
        const val KEY_HUB_CA = "hub_ca_der"
        const val KEY_HUB_USER = "hub_user_name"
        const val KEY_HUB_ROLE = "hub_user_role"
        const val KEY_HUB_USER_ID = "hub_user_id"
        const val KEY_EPOCH = "hub_epoch"
        const val KEY_CURSOR = "cursor"
        const val KEY_SYNC_STATE = "sync_state"
        const val KEY_FIRST_SYNC_PROMPT = "first_sync_prompt"
        /** Cached Hub opening balance (N1); dropped whenever the paired Hub changes. */
        const val KEY_OPENING_BALANCE = "cash_opening_balance"
    }
}
