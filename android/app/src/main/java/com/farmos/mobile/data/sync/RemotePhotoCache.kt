package com.farmos.mobile.data.sync

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Downloads Hub photos through the pinned client into an LRU-bounded local cache. */
@Singleton
class RemotePhotoCache @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pairingRepository: PairingRepository
) {
    private val mutex = Mutex()

    private fun dir(thumb: Boolean): File =
        File(context.filesDir, "FarmData/PhotoCache/${if (thumb) "thumb" else "full"}").apply { mkdirs() }

    suspend fun cachedFile(photoId: String, thumb: Boolean): File? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = File(dir(thumb), "$photoId.jpg")
            if (file.isFile && file.length() > 0) {
                file.setLastModified(System.currentTimeMillis())
                return@withLock file
            }
            val api = pairingRepository.storedHubApi() ?: return@withLock null
            try {
                val bytes = api.downloadPhoto(photoId, thumb)
                if (bytes.isEmpty()) return@withLock null
                file.writeBytes(bytes)
                enforceLimitLocked()
                file
            } catch (e: Exception) {
                // Never print credentials or response bodies; just note the download failed.
                Timber.w("Photo download failed for %s thumb=%s", photoId, thumb)
                null
            }
        }
    }

    suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        mutex.withLock { cacheFiles().sumOf { it.length() } }
    }

    private fun cacheFiles(): List<File> {
        val list = mutableListOf<File>()
        for (sub in listOf("thumb", "full")) {
            val d = File(context.filesDir, "FarmData/PhotoCache/$sub")
            if (d.isDirectory) d.listFiles()?.filter { it.isFile }?.let { list.addAll(it) }
        }
        return list
    }

    private fun enforceLimitLocked(maxBytes: Long = MAX_CACHE_BYTES) {
        val files = cacheFiles().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            val len = file.length()
            if (file.delete()) total -= len
        }
    }

    companion object {
        const val MAX_CACHE_BYTES = 500L * 1024 * 1024
    }
}
