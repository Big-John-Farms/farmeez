package com.farmos.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.farmos.mobile.R
import com.farmos.mobile.data.local.entity.PhotoEntity
import com.farmos.mobile.data.sync.RemotePhotoCache
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RemotePhotoEntryPoint {
    fun remotePhotoCache(): RemotePhotoCache
}

/** Local file when present, otherwise downloads through the pinned Hub client cache. */
@Composable
fun rememberPhotoModel(photo: PhotoEntity, thumbnail: Boolean): Any? {
    val local = if (thumbnail) (photo.thumbnailUri ?: photo.localUri) else photo.localUri
    if (local.isNotBlank()) {
        val file = File(local)
        if (file.exists()) return file
    }
    val context = LocalContext.current
    var file by remember(photo.id, photo.rev, thumbnail) { mutableStateOf<File?>(null) }
    LaunchedEffect(photo.id, photo.localUri, photo.rev, thumbnail) {
        val cache = EntryPointAccessors.fromApplication(
            context.applicationContext,
            RemotePhotoEntryPoint::class.java
        ).remotePhotoCache()
        file = cache.cachedFile(photo.id, thumbnail)
    }
    return file
}

@Composable
fun PhotoModelViewerDialog(photo: PhotoEntity, onDismiss: () -> Unit) {
    val model = rememberPhotoModel(photo, thumbnail = false)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (model != null) {
                AsyncImage(
                    model = model,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
            ) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = Color.White
                )
            }
        }
    }
}
