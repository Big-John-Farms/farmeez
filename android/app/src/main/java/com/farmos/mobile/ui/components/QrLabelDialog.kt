package com.farmos.mobile.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.AssetEntity
import com.farmos.mobile.utils.QRGenerator

// docs/03 — QR label is the physical identifier of an asset; scanning it opens the detail
// (docs/02 §3). Rendered from the same QRGenerator the scanner's getByQrCode() resolves.
@Composable
fun QrLabelDialog(
    asset: AssetEntity,
    onDismiss: () -> Unit
) {
    val bitmap = remember(asset.qrCodeId) {
        QRGenerator.generateBitmap(asset.qrCodeId.orEmpty())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.qr_label_title)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = asset.qrCodeId,
                        modifier = Modifier.size(220.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(asset.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    asset.qrCodeId.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.qr_label_scan_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.camera_done))
            }
        }
    )
}
