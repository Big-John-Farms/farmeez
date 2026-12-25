package com.farmos.mobile.ui.design5

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Agriculture
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Cottage
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PrecisionManufacturing
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SetMeal
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Warehouse
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.ActivityType
import com.farmos.mobile.data.local.entity.AssetType
import com.farmos.mobile.ui.components.WorkKind
import com.farmos.mobile.ui.components.activityTypeIcon
import com.farmos.mobile.ui.components.workKindOf
import com.farmos.mobile.ui.theme.FarmeezColors
import com.farmos.mobile.ui.theme.LocalFarmText
import com.farmos.mobile.ui.theme.LocalFarmeezColors

/**
 * Farmeez design 5 shared building blocks (approved 2026-12-17).
 * iOS-style metrics from docs/design/GO_FIELD_DESIGN.md: 16 side margin,
 * 14 corner cards, 60 rows, 54 main buttons, 60 steppers, 104 work tiles,
 * 54 tab bar, smallest tap 44. Text styles come from LocalFarmText (scaled).
 */

// ── Color helpers ──────────────────────────────────────────────────────────

/** Design-5 shorthand over the farm theme tokens (dark or light). */
val FarmeezColors.d5bg: Color get() = bg
val FarmeezColors.d5card: Color get() = surface
val FarmeezColors.d5fill: Color get() = raised
val FarmeezColors.d5line: Color get() = line
val FarmeezColors.d5ink: Color get() = ink
val FarmeezColors.d5sub: Color get() = muted
val FarmeezColors.d5tint: Color get() = primary
val FarmeezColors.d5ont: Color get() = onPrimary
val FarmeezColors.d5red: Color get() = statusOverdue
val FarmeezColors.d5bar: Color get() = band

/** One color in every theme, with #FFF6E0 picture and text (design 5 rule 6). */
val D5OnWorkTile = Color(0xFFFFF6E0)
val D5WorkFeed = Color(0xFF96501C)
val D5WorkWater = Color(0xFF2B6475)
val D5WorkHarvest = Color(0xFF86660F)
val D5WorkMedicine = Color(0xFF9A3322)
val D5WorkCheck = Color(0xFF4F6B26)
val D5WorkFix = Color(0xFF625B50)
val D5WorkAnimals = Color(0xFF7A4A2C)
val D5WorkPlants = Color(0xFF3F6B2C)
val D5WorkFields = Color(0xFF86660F)
val D5WorkMachines = Color(0xFF9A3322)
val D5WorkSupplies = Color(0xFF6B5535)
val D5WorkFish = Color(0xFF2B6475)

val D5WorkFertilizer = Color(0xFF6A3D75)
val D5WorkBirth = Color(0xFF7A3E6B)

/** Tile background stays dark enough for the white work symbol + word. */
fun activityWorkColor(type: ActivityType): Color = when (workKindOf(type)) {
    WorkKind.FEEDING -> D5WorkFeed
    WorkKind.PLANTING -> D5WorkPlants
    WorkKind.WATERING -> D5WorkWater
    WorkKind.FERTILIZER -> D5WorkFertilizer
    WorkKind.TREATMENT -> D5WorkMedicine
    WorkKind.HARVEST -> D5WorkHarvest
    WorkKind.BIRTH -> D5WorkBirth
    WorkKind.DEATH -> D5WorkFix
    WorkKind.BUTCHERING -> D5WorkMedicine
    WorkKind.SALE -> D5WorkCheck
    WorkKind.MAINTENANCE -> D5WorkFix
    WorkKind.MOVEMENT -> D5WorkWater
    WorkKind.CHECK -> D5WorkCheck
    WorkKind.GENERAL -> D5WorkFix
}

fun assetWorkColor(type: AssetType): Color = when (type) {
    AssetType.ANIMAL -> D5WorkAnimals
    AssetType.PLANT -> D5WorkPlants
    AssetType.FIELD -> D5WorkFields
    AssetType.EQUIPMENT, AssetType.INFRASTRUCTURE -> D5WorkMachines
    AssetType.INVENTORY_ITEM -> D5WorkSupplies
    AssetType.BUILDING, AssetType.LOCATION -> D5WorkFields
}

fun activityWorkIcon(type: ActivityType): ImageVector = activityTypeIcon(type)

fun assetTypeIcon(type: AssetType): ImageVector = when (type) {
    AssetType.ANIMAL -> Icons.Rounded.Pets
    AssetType.PLANT -> Icons.Rounded.Eco
    AssetType.FIELD -> Icons.Rounded.Landscape
    AssetType.EQUIPMENT -> Icons.Rounded.PrecisionManufacturing
    AssetType.INVENTORY_ITEM -> Icons.Rounded.Inventory2
    AssetType.BUILDING -> Icons.Rounded.Cottage
    AssetType.INFRASTRUCTURE -> Icons.Rounded.Settings
    AssetType.LOCATION -> Icons.Rounded.Notifications
}

val D5Space: Dp get() = 16.dp

/** Glass card surface: soft shadow, translucent gradient fill and a lit top edge. */
@Composable
fun Modifier.d5Glass(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(16.dp), elevation: Dp = 8.dp): Modifier {
    val c = LocalFarmeezColors.current
    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = 0.35f),
            spotColor = Color.Black.copy(alpha = 0.45f)
        )
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(
                    lerp(c.d5card, c.d5fill, 0.22f),
                    c.d5card
                )
            )
        )
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    c.d5tint.copy(alpha = 0.22f),
                    c.d5line.copy(alpha = 0.35f)
                )
            ),
            shape = shape
        )
}

// ── Reading aloud (phone's own voice) ───────────────────────────────────────

class D5Speaker(context: Context, thai: Boolean) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val language = if (thai) "th" else "en"

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    runCatching {
                        val loc = if (language == "th") java.util.Locale("th", "TH") else java.util.Locale.US
                        tts?.language = loc
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        if (!ready) return
        runCatching { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "d5") }
    }

    fun shutdown() {
        runCatching { tts?.shutdown() }
        tts = null
    }
}

@Composable
fun rememberD5Speaker(): D5Speaker {
    val context = LocalContext.current
    val thai = LocalConfiguration.current.locales.get(0).language == "th"
    val speaker = remember { D5Speaker(context, thai) }
    DisposableEffect(speaker) { onDispose { speaker.shutdown() } }
    return speaker
}

// ── Screen scaffolding ──────────────────────────────────────────────────────

@Composable
fun D5Screen(
    title: String? = null,
    subtitle: String? = null,
    sayText: String? = null,
    navBackLabel: String? = null,
    navTitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(Modifier.fillMaxSize().background(c.d5bg)) {
        if (onBack != null && navBackLabel != null) {
            D5NavBar(backLabel = navBackLabel, title = navTitle, onBack = onBack, trailing = trailing)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = D5Space, vertical = 0.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.Top
        ) {
            if (title != null) {
                D5LargeTitle(title = title, sayText = sayText)
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = t.Body,
                    color = c.d5sub,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
            content()
        }
    }
}

/** Standard sub-screen header: back bar plus design-5 large title. */
@Composable
fun D5ScreenHeader(
    title: String,
    backLabel: String,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Column(Modifier.fillMaxWidth()) {
        D5NavBar(backLabel = backLabel, title = null, onBack = onBack, trailing = trailing)
        Column(Modifier.padding(horizontal = 16.dp)) {
            D5LargeTitle(title)
        }
    }
}

@Composable
fun D5LargeTitle(title: String, sayText: String? = null, modifier: Modifier = Modifier) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val context = LocalContext.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 20.dp, bottom = 4.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = t.LargeTitle,
            color = c.d5ink,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (sayText != null) {
            val speaker = rememberD5Speaker()
            val listenLabel = stringResource(R.string.d5_read_aloud)
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(c.d5fill)
                    .clickable(role = Role.Button) { speaker.speak(sayText) }
                    .semantics { contentDescription = listenLabel },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = c.d5tint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun D5NavBar(backLabel: String, title: String? = null, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = backLabel,
                tint = c.d5tint,
                modifier = Modifier.size(22.dp)
            )
            Text(backLabel, style = t.NavButton, color = c.d5tint)
        }
        if (title != null) {
            Text(
                text = title,
                style = t.RowName,
                color = c.d5ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        trailing?.invoke()
    }
}

@Composable
fun D5SectionHeader(text: String, red: Boolean = false, icon: ImageVector? = null) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp, bottom = 10.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (red) c.d5red else c.d5ink,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            text = text,
            style = t.SectionHeader,
            color = if (red) c.d5red else c.d5ink
        )
    }
}

@Composable
fun D5Group(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .d5Glass(RoundedCornerShape(16.dp), elevation = 6.dp)
    ) { content() }
}

@Composable
fun D5Row(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    icon: ImageVector? = null,
    iconColor: Color? = null,
    chevron: Boolean = false,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (icon != null) D5IconBadge(icon, iconColor ?: c.d5tint)
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = t.RowName,
                    color = c.d5ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = t.Detail,
                        color = c.d5sub,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (value != null) {
                Text(text = value, style = t.Body, color = c.d5sub, maxLines = 1)
            }
            if (chevron) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = c.d5sub,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (divider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 14.dp),
                thickness = 1.dp,
                color = c.d5line
            )
        }
    }
}

@Composable
fun D5InfoRow(label: String, value: String) {
    D5Row(title = label, value = value, divider = true)
}

@Composable
fun D5IconBadge(icon: ImageVector, color: Color, size: Dp = 40.dp, iconSize: Dp = 24.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(24))
            .background(color),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = D5OnWorkTile, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun D5CheckCircle(checked: Boolean, label: String, onToggle: () -> Unit) {
    val c = LocalFarmeezColors.current
    Box(
        modifier = Modifier
            .size(width = 56.dp, height = 60.dp)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(if (checked) c.d5tint else Color.Transparent)
                .border(2.5.dp, c.d5tint, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = c.d5ont,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun D5EmptyState(
    icon: ImageVector,
    message: String,
    buttonText: String? = null,
    onButton: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(c.d5fill)
                .border(1.dp, c.d5line, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = c.d5sub, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = message,
            style = t.Body,
            color = c.d5sub,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (buttonText != null && onButton != null) {
            Spacer(Modifier.height(10.dp))
            D5MainButton(text = buttonText, onClick = onButton)
        }
    }
}

@Composable
fun D5WorkTile(
    icon: ImageVector,
    label: String,
    color: Color,
    imageModel: Any? = null,
    onClick: () -> Unit
) {
    val t = LocalFarmText.current
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 136.dp)
            .shadow(
                elevation = 10.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.35f),
                spotColor = Color.Black.copy(alpha = 0.45f)
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(lerp(color, Color.White, 0.16f), color, lerp(color, Color.Black, 0.28f))
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.04f))
                ),
                shape = shape
            )
            .clickable(onClick = onClick)
    ) {
        if (imageModel != null) {
            coil.compose.AsyncImage(
                model = imageModel,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
        // Readability scrim: light at top, deeper at the label.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = if (imageModel != null) 0.18f else 0.0f),
                            Color.Black.copy(alpha = if (imageModel != null) 0.52f else 0.18f)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(25.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(25.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = D5OnWorkTile, modifier = Modifier.size(28.dp))
            }
            Text(
                text = label,
                style = t.RowName,
                color = D5OnWorkTile,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun D5MainButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    secondary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = if (secondary) 12.dp else 20.dp)
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (secondary) c.d5card else if (enabled) c.d5tint else c.d5fill)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val fg = if (secondary) c.d5tint else c.d5ont
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = t.Button, color = fg, textAlign = TextAlign.Center)
    }
}

@Composable
fun D5ToolbarTextButton(text: String, onClick: () -> Unit) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = t.NavButton, fontWeight = FontWeight.SemiBold, color = c.d5tint)
    }
}

@Composable
fun D5Stepper(
    value: String,
    unit: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 26.dp, bottom = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = value, style = t.Amount, color = c.d5ink, maxLines = 1)
        Text(text = unit, style = t.Body, color = c.d5sub)
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            D5StepButton(Icons.Rounded.Remove, stringResource(R.string.d5_less), Modifier.weight(1f), onMinus)
            D5StepButton(Icons.Rounded.Add, stringResource(R.string.d5_more), Modifier.weight(1f), onPlus)
        }
    }
}

@Composable
private fun D5StepButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalFarmeezColors.current
    Box(
        modifier = modifier
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.d5card)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = c.d5tint, modifier = Modifier.size(28.dp))
    }
}

@Composable
fun D5Segmented(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(c.d5fill)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) c.d5tint else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = if (selected) t.Button else t.Body,
                    color = if (selected) c.d5ont else c.d5ink,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun D5UndoBar(visible: Boolean, message: String, undoLabel: String, onUndo: () -> Unit) {
    if (!visible) return
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.d5ink)
            .padding(start = 18.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(message, style = t.Body, color = c.d5bg)
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onUndo)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                undoLabel,
                style = t.Button,
                color = c.d5bg,
                fontWeight = FontWeight.Bold,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
            )
        }
    }
}

data class D5Tab(val label: String, val icon: ImageVector, val selected: Boolean, val centerAction: Boolean = false, val onClick: () -> Unit)

@Composable
fun D5TabBar(tabs: List<D5Tab>) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 16.dp,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.4f),
                spotColor = Color.Black.copy(alpha = 0.5f)
            )
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        lerp(c.d5bar, c.d5card, 0.45f),
                        c.d5bar
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(c.d5tint.copy(alpha = 0.30f), c.d5bar.copy(alpha = 0f))
                ),
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
            )
            .then(Modifier.navigationBarsPadding())
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                if (tab.centerAction) {
                    // Persistent scan action: raised glowing circle in the middle of the bar.
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(onClick = tab.onClick)
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .shadow(
                                    elevation = if (tab.selected) 14.dp else 8.dp,
                                    shape = CircleShape,
                                    clip = false,
                                    ambientColor = c.d5tint.copy(alpha = 0.45f),
                                    spotColor = c.d5tint.copy(alpha = 0.65f)
                                )
                                .clip(CircleShape)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(lerp(c.d5tint, Color.White, 0.18f), c.d5tint)
                                    )
                                )
                                .border(1.5.dp, Color.White.copy(alpha = 0.32f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = tab.label,
                                tint = c.d5ont,
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }
                } else {
                    val indicatorColor = if (tab.selected) c.d5tint.copy(alpha = 0.16f) else Color.Transparent
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(indicatorColor)
                            .clickable(onClick = tab.onClick)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            tab.icon,
                            contentDescription = null,
                            tint = if (tab.selected) c.d5tint else c.d5sub,
                            modifier = Modifier.size(if (tab.selected) 28.dp else 26.dp)
                        )
                        Text(
                            text = tab.label,
                            style = t.Tab,
                            color = if (tab.selected) c.d5tint else c.d5sub,
                            fontWeight = if (tab.selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

/** Design-5 text field (card fill, 54 min height, 14 corner, body text). */
@Composable
fun D5Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    readOnly: Boolean = false
) {
    val c = LocalFarmeezColors.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = LocalFarmText.current.Detail) },
        readOnly = readOnly,
        singleLine = singleLine,
        minLines = minLines,
        textStyle = LocalFarmText.current.Body,
        shape = RoundedCornerShape(14.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = c.d5card,
            unfocusedContainerColor = c.d5card,
            disabledContainerColor = c.d5card,
            focusedTextColor = c.d5ink,
            unfocusedTextColor = c.d5ink,
            focusedIndicatorColor = c.d5tint,
            unfocusedIndicatorColor = c.d5line,
            focusedLabelColor = c.d5tint,
            unfocusedLabelColor = c.d5sub,
            cursorColor = c.d5tint
        ),
        modifier = modifier.fillMaxWidth()
    )
}

/** Section card wrapper kept for simple pages. */
@Composable
fun D5Card(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable () -> Unit) {
    val c = LocalFarmeezColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.d5card)
            .padding(padding)
    ) { content() }
}

/** Small status line label (used inside cards). */
@Composable
fun D5Detail(text: String, color: Color? = null, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = LocalFarmText.current.Detail,
        color = color ?: LocalFarmeezColors.current.d5sub,
        modifier = modifier
    )
}

/** Two-column grid helper (2 equal columns, 12 gap) matching the prototype tiles. */
@Composable
fun D5TwoColumn(rows: List<@Composable RowScope.() -> Unit>, gap: Dp = 12.dp, top: Dp = 16.dp) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = top),
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        rows.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                pair.forEach { cell ->
                    Row(Modifier.weight(1f), content = cell)
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ── Extra icons used by screens ─────────────────────────────────────────────
val D5IconToday = Icons.Rounded.Today
val D5IconRecord = Icons.Rounded.Add
val D5IconScan = Icons.Rounded.QrCodeScanner
val D5IconFarm = Icons.Rounded.Cottage
val D5IconMore = Icons.Rounded.MoreHoriz
val D5IconGear = Icons.Rounded.Settings
val D5IconChart = Icons.Rounded.BarChart
val D5IconSave = Icons.Rounded.CloudUpload
val D5IconCamera = Icons.Rounded.PhotoCamera
val D5IconMic = Icons.Rounded.Mic
val D5IconLate = Icons.Rounded.Schedule
val D5IconEdit = Icons.Rounded.Edit
val D5IconPeople = Icons.Rounded.Groups
val D5IconMoney = Icons.Rounded.Payments
val D5IconDocuments = Icons.Rounded.Description
val D5IconSensors = Icons.Rounded.Sensors
val D5IconCalendar = Icons.Rounded.CalendarMonth
val D5IconNotifications = Icons.Rounded.Notifications
val D5IconWarehouse = Icons.Rounded.Warehouse
val D5IconFish = Icons.Rounded.SetMeal

/**
 * Design-5 date picker: three plain dropdowns (day, month name, year) so any
 * part of the date is directly selectable and shown as "day mon year".
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FarmDatePickerDialog(
    initialMillis: Long?,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
    utcDate: Boolean = false,
    zone: java.time.ZoneId? = null
) {
    val c = LocalFarmeezColors.current
    val t = LocalFarmText.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales.get(0)
    val dateZone = zone ?: if (utcDate) java.time.ZoneOffset.UTC else java.time.ZoneId.systemDefault()
    val start = (initialMillis ?: System.currentTimeMillis())
        .let { java.time.Instant.ofEpochMilli(it).atZone(dateZone).toLocalDate() }
    var day by remember { mutableStateOf(start.dayOfMonth) }
    var month by remember { mutableStateOf(start.monthValue) }
    var year by remember { mutableStateOf(start.year) }
    var menu by remember { mutableStateOf<String?>(null) }
    val monthNames = remember(locale) {
        (1..12).map { java.time.Month.of(it).getDisplayName(java.time.format.TextStyle.FULL, locale) }
    }
    val years = remember { ((start.year - 5)..(start.year + 10)).toList() }
    val maxDay = remember(month, year) { java.time.YearMonth.of(year, month).lengthOfMonth() }
    val safeDay = day.coerceAtMost(maxDay)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.d5_pick_date), style = t.SectionHeader, color = c.d5ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DateDrop(label = stringResource(R.string.d5_day), value = safeDay.toString(),
                    options = (1..maxDay).map { it.toString() }, expanded = menu == "d",
                    onToggle = { menu = if (menu == "d") null else "d" },
                    onSelect = { day = it.toInt(); menu = null })
                DateDrop(label = stringResource(R.string.d5_month), value = monthNames[month - 1],
                    options = monthNames, expanded = menu == "m",
                    onToggle = { menu = if (menu == "m") null else "m" },
                    onSelect = { month = monthNames.indexOf(it) + 1; menu = null })
                DateDrop(label = stringResource(R.string.d5_year), value = year.toString(),
                    options = years.map { it.toString() }, expanded = menu == "y",
                    onToggle = { menu = if (menu == "y") null else "y" },
                    onSelect = { year = it.toInt(); menu = null })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val picked = java.time.LocalDate.of(year, month, safeDay)
                    .atStartOfDay(dateZone).toInstant().toEpochMilli()
                onPick(picked)
            }) { Text(stringResource(R.string.date_confirm), color = c.d5tint) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = c.d5sub)
            }
        }
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DateDrop(
    label: String,
    value: String,
    options: List<String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelect: (String) -> Unit
) {
    val c = LocalFarmeezColors.current
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { onToggle() }) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label, style = LocalFarmText.current.Detail) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = onToggle) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option, color = c.d5ink) },
                    onClick = { onSelect(option) }
                )
            }
        }
    }
}

/** "17 Dec 2026" — the one display format for dates across the app. */
fun formatDayMonYear(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.getDefault()))

fun formatDayMonYear(date: java.time.LocalDate): String =
    date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.getDefault()))
