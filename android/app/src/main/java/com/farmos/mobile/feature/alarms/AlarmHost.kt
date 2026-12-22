package com.farmos.mobile.feature.alarms

import android.content.Context
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.farmos.mobile.R
import com.farmos.mobile.data.alarms.AlarmCheck
import com.farmos.mobile.data.alarms.HubAlarm
import com.farmos.mobile.ui.theme.FarmeezAlarm
import com.farmos.mobile.ui.theme.FarmeezOnAlarm

/**
 * The urgent alarm layer over every screen while the app is open, and the red
 * bar that stays until the Hub resolves the alert.
 *
 * Alarms are core: identical with or without an extension.
 */
@Composable
fun AlarmHost(viewModel: AlarmViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.start() }
    LaunchedEffect(state.ringing?.id) {
        if (state.ringing != null) AlarmSignals.start(context) else AlarmSignals.stop()
    }
    DisposableEffect(Unit) {
        onDispose { AlarmSignals.stop() }
    }

    Box(Modifier.fillMaxSize()) {
        if (!state.checking && (state.check is AlarmCheck.Offline || state.bar.isNotEmpty())) {
            AlarmBar(
                offline = state.check is AlarmCheck.Offline,
                alarms = state.bar,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        state.ringing?.let { alarm ->
            AlarmOverlay(
                alarm = alarm,
                ackError = state.ackError,
                acking = state.acking,
                onGoing = viewModel::acknowledge,
            )
        }
    }
}

@Composable
private fun AlarmBar(offline: Boolean, alarms: List<HubAlarm>, modifier: Modifier = Modifier) {
    val background = if (offline) FarmeezOnAlarm else FarmeezAlarm
    val textColor = if (offline) FarmeezAlarm else FarmeezOnAlarm
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(background)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = textColor)
        Text(
            text = if (offline) {
                stringResource(R.string.alarm_cannot_check)
            } else {
                stringResource(R.string.alarm_bar, alarms.size)
            },
            color = textColor,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun AlarmOverlay(
    alarm: HubAlarm,
    ackError: Boolean,
    acking: Boolean,
    onGoing: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(FarmeezAlarm),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            Icon(
                Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = FarmeezOnAlarm,
                modifier = Modifier.padding(4.dp),
            )
            Text(
                text = pointWord(alarm.point),
                color = FarmeezOnAlarm,
                style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            alarm.value?.let {
                Text(
                    text = stringResource(R.string.alarm_value, it),
                    color = FarmeezOnAlarm,
                    style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                )
            }
            alarm.place?.let {
                Text(
                    text = stringResource(R.string.alarm_place, it),
                    color = FarmeezOnAlarm,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                )
            }
            if (alarm.message.isNotBlank()) {
                Text(alarm.message, color = FarmeezOnAlarm, textAlign = TextAlign.Center)
            }
            alarm.acknowledgedBy?.let {
                Text(
                    text = stringResource(R.string.alarm_acknowledged_by, it),
                    color = FarmeezOnAlarm,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                text = stringResource(R.string.alarm_how_long, minutesSince(alarm.triggeredAt)),
                color = FarmeezOnAlarm,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            )
            alarm.firstStep?.let { step ->
                Text(
                    text = stringResource(R.string.alarm_do_now, step),
                    color = FarmeezOnAlarm,
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
            if (ackError) {
                Text(
                    text = stringResource(R.string.alarm_not_saved),
                    color = FarmeezOnAlarm,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
            Button(
                onClick = onGoing,
                enabled = !acking,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FarmeezOnAlarm,
                    contentColor = FarmeezAlarm,
                ),
            ) {
                Text(stringResource(R.string.alarm_im_going))
            }
        }
    }
}

@Composable
private fun pointWord(point: String): String = when (point) {
    "do_mg_l" -> stringResource(R.string.alarm_point_do)
    "do_falling" -> stringResource(R.string.alarm_point_do_falling)
    "do_lost" -> stringResource(R.string.alarm_point_do_lost)
    "offline" -> stringResource(R.string.alarm_point_offline)
    else -> point.ifBlank { stringResource(R.string.alarm_point_other) }
}

private fun minutesSince(startedAt: Long): Int {
    if (startedAt <= 0L) return 0
    return ((System.currentTimeMillis() - startedAt) / 60_000L).toInt().coerceAtLeast(0)
}

/** Alarm sound and vibration, repeated while it rings. */
object AlarmSignals {
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null

    fun start(context: Context) {
        if (player == null) {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            player = MediaPlayer.create(context.applicationContext, uri)?.apply {
                isLooping = true
                runCatching { start() }
            }
        }
        val vib = context.getSystemService(Vibrator::class.java) ?: return
        vibrator = vib
        val pattern = longArrayOf(0, 700, 400)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(pattern, 0)
        }
    }

    fun stop() {
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        vibrator?.cancel()
        vibrator = null
    }
}
