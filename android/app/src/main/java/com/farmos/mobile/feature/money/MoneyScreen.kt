package com.farmos.mobile.feature.money

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.farmeez.model.DashboardCard
import app.farmeez.model.NavEntry
import app.farmeez.sync.HubApi
import app.farmeez.sync.PayloadEnricher
import com.farmos.mobile.R
import com.farmos.mobile.data.local.dao.SyncKvDao
import com.farmos.mobile.data.local.entity.SyncKvEntity
import com.farmos.mobile.data.sync.CashRowStore
import com.farmos.mobile.data.sync.PairingRepository
import com.farmos.mobile.extension.ActionTile
import com.farmos.mobile.extension.ExtraTilesEntry
import com.farmos.mobile.ui.design5.D5EmptyState
import com.farmos.mobile.ui.design5.D5LargeTitle
import com.farmos.mobile.ui.design5.D5NavBar
import com.farmos.mobile.ui.theme.LocalFarmeezColors
import com.farmos.mobile.utils.CURRENCY_CODE
import com.farmos.mobile.utils.CURRENCY_SYMBOL
import com.farmos.mobile.utils.formatMoney
import com.farmos.mobile.utils.formatSatang
import dagger.hilt.android.lifecycle.HiltViewModel
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class MoneyOverview(
    val cashOnHand: Double,
    val weekIn: Double,
    val weekOut: Double
)

/** Helpers may sign in on a phone, but the farm cash book stays with owner/manager. */
internal fun moneyAllowed(role: String?): Boolean = role == "owner" || role == "manager"

data class CashCategory(val code: String, val label: String)

data class CashEntryRow(
    val day: String,
    val direction: String,
    val amount: Double,
    val category: String,
    val note: String?
)

@HiltViewModel
class MoneyViewModel @Inject constructor(
    private val pairingRepository: PairingRepository,
    private val store: CashRowStore,
    private val syncKvDao: SyncKvDao
) : ViewModel() {

    val paired: StateFlow<Boolean> = syncKvDao.observeAll()
        .map { rows -> rows.any { it.key == "device_id" && it.value.isNotBlank() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // null = not loaded yet (fail closed); missing role key becomes "" (also denied).
    val role: StateFlow<String?> = syncKvDao.observeAll()
        .map { rows -> rows.firstOrNull { it.key == "hub_user_role" }?.value ?: "" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private suspend fun api(): HubApi =
        pairingRepository.storedHubApi() ?: error("not paired")

    /** Read the stored paired role directly for every offline/online operation (fail closed). */
    private suspend fun roleAllowed(): Boolean = moneyAllowed(syncKvDao.get("hub_user_role"))

    suspend fun overview(): MoneyOverview {
        if (!roleAllowed()) return MoneyOverview(0.0, 0.0, 0.0)
        val online = runCatching {
            withContext(Dispatchers.IO) {
                val obj = api().hubGet("/api/money/overview").jsonObject
                val week = obj["this_week"]?.jsonObject
                // Cache the Hub's opening balance so offline cash on hand includes it too (N1).
                obj["opening_balance"]?.jsonPrimitive?.contentOrNull
                    ?.toBigDecimalOrNull()
                    ?.let { syncKvDao.put(SyncKvEntity(KEY_OPENING_BALANCE, it.toPlainString())) }
                MoneyOverview(
                    cashOnHand = obj["cash_on_hand"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    weekIn = week?.get("in")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    weekOut = week?.get("out")?.jsonPrimitive?.doubleOrNull ?: 0.0
                )
            }
        }.getOrNull()
        if (online != null) return online

        // Offline: exact decimal arithmetic, opening balance + cached rows. D4:
        // like the Hub, only booked rows dated up to today count; future rows are
        // the plan and stay out of cash on hand and week-to-date totals.
        val entries = store.listJson(CashRowStore.ENTITY_CASH)
        fun dayOf(row: JsonObject): LocalDate? = runCatching {
            LocalDate.parse(row["day"]?.jsonPrimitive?.contentOrNull.orEmpty().take(10))
        }.getOrNull()
        fun sum(rows: List<JsonObject>, direction: String): BigDecimal =
            rows.filter { it["direction"]?.jsonPrimitive?.contentOrNull == direction }
                .fold(BigDecimal.ZERO) { acc, row ->
                    acc + (row["amount"]?.jsonPrimitive?.contentOrNull?.toBigDecimalOrNull() ?: BigDecimal.ZERO)
                }
        val opening = syncKvDao.get(KEY_OPENING_BALANCE)?.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val today = LocalDate.now()
        val monday = today.with(java.time.DayOfWeek.MONDAY)
        val booked = entries.filter { row -> dayOf(row)?.let { !it.isAfter(today) } == true }
        val thisWeek = booked.filter { row ->
            val day = dayOf(row) ?: return@filter false
            !day.isBefore(monday) && !day.isAfter(today)
        }
        val cashOnHand = opening + sum(booked, "in") - sum(booked, "out")
        return MoneyOverview(
            cashOnHand.toDouble(),
            sum(thisWeek, "in").toDouble(),
            sum(thisWeek, "out").toDouble()
        )
    }

    companion object {
        const val KEY_OPENING_BALANCE = PairingRepository.KEY_OPENING_BALANCE
    }

    suspend fun categories(localeIsThai: Boolean): List<CashCategory> {
        if (!roleAllowed()) return emptyList()
        val online = runCatching {
            withContext(Dispatchers.IO) {
                val list = api().hubGet("/api/cash-categories").jsonArray
                list.forEach { element ->
                    val obj = element.jsonObject
                    val code = obj["code"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                    store.cache(
                        "cash_category",
                        code,
                        buildJsonObject {
                            put("code", JsonPrimitive(code))
                            put(
                                "name_en",
                                JsonPrimitive(obj["name_en"]?.jsonPrimitive?.contentOrNull ?: code)
                            )
                            put(
                                "name_th",
                                JsonPrimitive(obj["name_th"]?.jsonPrimitive?.contentOrNull ?: code)
                            )
                        }
                    )
                }
                list.mapNotNull { element ->
                    val obj = element.jsonObject
                    val code = obj["code"]?.jsonPrimitive?.contentOrNull
                        ?: return@mapNotNull null
                    val label = (if (localeIsThai) obj["name_th"] else obj["name_en"])
                        ?.jsonPrimitive?.contentOrNull ?: code
                    CashCategory(code, label)
                }
            }
        }.getOrNull()
        if (online != null) return online

        return store.listJson("cash_category").map { obj ->
            val code = obj["code"]?.jsonPrimitive?.contentOrNull ?: "other"
            val label = (if (localeIsThai) obj["name_th"] else obj["name_en"])
                ?.jsonPrimitive?.contentOrNull ?: code
            CashCategory(code, label)
        }.ifEmpty { listOf(CashCategory("other", "other")) }
    }

    suspend fun cashEntries(): List<CashEntryRow> {
        if (!roleAllowed()) return emptyList()
        return store.listJson(CashRowStore.ENTITY_CASH)
            .sortedByDescending { it["day"]?.jsonPrimitive?.contentOrNull ?: "" }
            .take(30)
            .map { obj ->
                CashEntryRow(
                    day = obj["day"]?.jsonPrimitive?.contentOrNull ?: "",
                    direction = obj["direction"]?.jsonPrimitive?.contentOrNull ?: "",
                    amount = obj["amount"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
                    category = obj["category"]?.jsonPrimitive?.contentOrNull ?: "",
                    note = obj["note"]?.jsonPrimitive?.contentOrNull
                )
            }
    }

    /** The same local rows as [cashEntries], with their ids available for UI keys. */
    suspend fun cashRows(): List<Pair<String, CashEntryRow>> {
        if (!roleAllowed()) return emptyList()
        return store.listJson(CashRowStore.ENTITY_CASH)
            .sortedByDescending { it["day"]?.jsonPrimitive?.contentOrNull ?: "" }
            .take(30)
            .map { obj ->
                (obj["id"]?.jsonPrimitive?.contentOrNull ?: "") to CashEntryRow(
                    day = obj["day"]?.jsonPrimitive?.contentOrNull ?: "",
                    direction = obj["direction"]?.jsonPrimitive?.contentOrNull ?: "",
                    amount = obj["amount"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 0.0,
                    category = obj["category"]?.jsonPrimitive?.contentOrNull ?: "",
                    note = obj["note"]?.jsonPrimitive?.contentOrNull
                )
            }
    }

    suspend fun addCashEntry(
        direction: String,
        amountText: String,
        category: String,
        note: String?,
        billBytes: ByteArray?
    ) {
        if (!roleAllowed()) return
        val entryId = UUID.randomUUID().toString()
        val photoId = if (billBytes != null) {
            val id = UUID.randomUUID().toString()
            store.queueUpload("photo", id, "bill.jpg", billBytes, emptyMap())
            id
        } else {
            null
        }
        store.record(
            CashRowStore.ENTITY_CASH,
            entryId,
            buildJsonObject {
                put("day", JsonPrimitive(LocalDate.now().toString()))
                put("direction", JsonPrimitive(direction))
                put("amount", JsonPrimitive(amountText))
                put("category", JsonPrimitive(category))
                if (!note.isNullOrBlank()) put("note", JsonPrimitive(note))
                if (photoId != null) put("photoId", JsonPrimitive(photoId))
            }
        )
    }
}

/** Sale/purchase quick-log amounts become cash-book details on Hub log rows. */
object MoneyEnricher : PayloadEnricher {

    override suspend fun enrich(entity: String, payload: JsonObject): JsonObject {
        if (entity != "log" && entity != "log_supersede") return payload
        val type = payload["activityType"]?.jsonPrimitive?.contentOrNull ?: return payload
        if (type != "SALE" && type != "PURCHASE") return payload
        val quantities = payload["quantities"] as? JsonArray ?: return payload
        // G24: only an AMOUNT row in THB is money. A sale quantity/head count
        // lives in its own QUANTITY row with the stock unit, never in THB.
        val amountIndex = quantities.indexOfFirst {
            val row = it as? JsonObject ?: return@indexOfFirst false
            row["measure"]?.jsonPrimitive?.contentOrNull == "AMOUNT" &&
                row["unit"]?.jsonPrimitive?.contentOrNull.equals(CURRENCY_CODE, ignoreCase = true) &&
                (row["value"]?.jsonPrimitive?.doubleOrNull ?: 0.0) > 0
        }
        if (amountIndex < 0) return payload
        val amount = quantities[amountIndex].jsonPrimitiveAmount() ?: return payload
        val details = payload["details"] as? JsonObject ?: JsonObject(emptyMap())
        val merged = JsonObject(
            details + mapOf(
                // Plain satang string: the Hub's Decimal reads the same figure, so
                // phone and Hub cash entries agree to the satang after sync.
                "amount_thb" to JsonPrimitive(formatSatang(amount)),
                "cash_direction" to JsonPrimitive(if (type == "SALE") "in" else "out")
            )
        )
        // G25: a purchase amount is the money paid, not stock. Leave it out of the
        // quantity list so the Hub never turns baht into a stock move; the stock
        // itself arrives from the inventory item. A sale keeps its quantity row
        // and its money row; the Hub's sale log hook does not move stock from it.
        val kept = if (type == "PURCHASE") {
            JsonArray(quantities.filterIndexed { index, _ -> index != amountIndex })
        } else {
            quantities
        }
        return JsonObject(payload + mapOf("quantities" to kept, "details" to merged))
    }

    private fun JsonElement.jsonPrimitiveAmount(): Double? =
        (this as? JsonObject)?.get("value")?.jsonPrimitive?.doubleOrNull
}

/** Dashboard money card, hidden while unpaired or for a worker account. */
object MoneyDashboardCard : DashboardCard {

    @Composable
    override fun Content(onNavigate: (String) -> Unit) {
        val viewModel: MoneyViewModel = hiltViewModel()
        val paired by viewModel.paired.collectAsState()
        val role by viewModel.role.collectAsState()
        var overview by remember { mutableStateOf<MoneyOverview?>(null) }

        LaunchedEffect(paired, role) {
            overview = if (paired && moneyAllowed(role)) {
                runCatching { viewModel.overview() }.getOrNull()
            } else {
                null
            }
        }

        overview?.let { data ->
            Card(
                onClick = { onNavigate(MoneyNavEntry.ROUTE) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.money_card_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatMoney(data.cashOnHand),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${stringResource(R.string.money_this_week)}: " +
                            "+${formatMoney(data.weekIn)} / -${formatMoney(data.weekOut)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Core cash-book navigation destination. */
object MoneyNavEntry : NavEntry {
    const val ROUTE: String = "core-money"

    override val route: String = ROUTE

    @Composable
    override fun Content(onNavigate: (String) -> Unit, onBack: () -> Unit) {
        MoneyScreen(onBack = onBack, onPair = { onNavigate("hub-pairing") })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneyScreen(
    viewModel: MoneyViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onPair: () -> Unit = {}
) {
    val paired by viewModel.paired.collectAsState()
    val role by viewModel.role.collectAsState()
    val context = LocalContext.current
    val isThai = LocalConfiguration.current.locales.get(0).language == "th"
    var overview by remember { mutableStateOf<MoneyOverview?>(null) }
    var entries by remember { mutableStateOf<List<CashEntryRow>>(emptyList()) }
    var categories by remember { mutableStateOf<List<CashCategory>>(emptyList()) }
    var tick by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }

    // SRP A3.3: typed money form values survive turning the device.
    var direction by rememberSaveable { mutableStateOf("in") }
    var amountText by rememberSaveable { mutableStateOf("") }
    var categoryCode by rememberSaveable { mutableStateOf("other") }
    var note by rememberSaveable { mutableStateOf("") }
    var billBytes by remember { mutableStateOf<ByteArray?>(null) }
    var expanded by remember { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.launch {
                billBytes = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    }.getOrNull()
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        D5NavBar(
            backLabel = stringResource(R.string.d5_farm),
            title = null,
            onBack = onBack
        )
        Column(Modifier.padding(horizontal = 16.dp)) {
            D5LargeTitle(stringResource(R.string.money_title))
        }

        if (!paired) {
            D5EmptyState(
                icon = Icons.Rounded.Link,
                message = stringResource(R.string.money_not_paired),
                buttonText = stringResource(R.string.hub_pair_with),
                onButton = onPair
            )
            return@Column
        }
        if (role == null) {
            Text(
                text = "...",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(24.dp)
            )
            return@Column
        }
        if (!moneyAllowed(role)) {
            D5EmptyState(
                icon = Icons.Rounded.Lock,
                message = stringResource(R.string.money_worker_blocked)
            )
            return@Column
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LaunchedEffect(tick) {
                loadFailed = false
                runCatching {
                    overview = viewModel.overview()
                    entries = viewModel.cashEntries()
                    categories = viewModel.categories(isThai)
                    if (categories.none { it.code == categoryCode }) {
                        categoryCode = categories.firstOrNull()?.code ?: "other"
                    }
                }.onFailure { loadFailed = true }
            }

            if (loadFailed) {
                LoadError { tick++ }
                return@Column
            }

            overview?.let { data ->
                Text(
                    text = "${stringResource(R.string.money_card_title)}: " +
                        formatMoney(data.cashOnHand),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${stringResource(R.string.money_this_week)}: " +
                        "+${formatMoney(data.weekIn)} / -${formatMoney(data.weekOut)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = direction == "in",
                    onClick = { direction = "in" },
                    label = { Text(stringResource(R.string.cash_in)) }
                )
                FilterChip(
                    selected = direction == "out",
                    onClick = { direction = "out" },
                    label = { Text(stringResource(R.string.cash_out)) }
                )
            }
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it.filter { char -> char.isDigit() || char == '.' } },
                label = { Text(stringResource(R.string.cash_amount)) },
                prefix = { Text(CURRENCY_SYMBOL) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it }
            ) {
                OutlinedTextField(
                    value = categories.firstOrNull { it.code == categoryCode }?.label ?: categoryCode,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.cash_category)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    categories.forEach { category ->
                        DropdownMenuItem(
                            text = { Text(category.label) },
                            onClick = {
                                categoryCode = category.code
                                expanded = false
                            }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.cash_note)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { photoPicker.launch("image/*") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (billBytes != null) R.string.cash_photo_added else R.string.cash_photo))
            }
            Button(
                onClick = {
                    val amount = amountText.trim()
                    if (amount.isEmpty()) return@Button
                    viewModel.launch {
                        val ok = runCatching {
                            viewModel.addCashEntry(
                                direction,
                                amount,
                                categoryCode,
                                note.ifBlank { null },
                                billBytes
                            )
                        }.isSuccess
                        if (ok) {
                            amountText = ""
                            note = ""
                            billBytes = null
                            tick++
                        }
                    }
                },
                enabled = amountText.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.cash_add))
            }

            Text(
                text = stringResource(R.string.cash_recent),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            entries.forEach { entry ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "${formatIsoDate(entry.day)} · ${entry.category}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = (if (entry.direction == "in") "+" else "-") +
                            formatMoney(entry.amount),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (entry.direction == "in") {
                            LocalFarmeezColors.current.statusOk
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                }
                entry.note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadError(onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.money_load_error),
            color = MaterialTheme.colorScheme.error
        )
        Button(onClick = onRetry) { Text(stringResource(R.string.money_retry)) }
    }
}

private fun formatIsoDate(iso: String): String =
    runCatching {
        LocalDate.parse(iso.take(10)).format(
            java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.getDefault())
        )
    }.getOrDefault(iso)

/** Money tile in the quick-actions launcher grid. */
object MoneyTileEntry : ExtraTilesEntry {

    override fun tiles(context: Context): List<ActionTile> = listOf(
        ActionTile(
            icon = Icons.Rounded.Payments,
            label = context.getString(R.string.money_title),
            accent = Color(0xFF95CB05),
            route = MoneyNavEntry.ROUTE
        )
    )
}
