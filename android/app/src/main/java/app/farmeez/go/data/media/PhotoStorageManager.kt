package app.farmeez.go.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

// docs/01 §8 (photos), docs/02 §18 (attachment rules) — app-private storage only:
// filesDir/FarmData/Photos, never external/shared storage (docs/04 §9). Each capture
// writes a full JPEG plus a downscaled thumbnail; the PhotoEntity row lands when the
// parent activity saves (QuickLogViewModel), and unsaved files are deleted on discard.
@Serializable
data class CapturedPhotoRef(
    val id: String,
    val localUri: String,
    val thumbnailUri: String
)

@Singleton
class PhotoStorageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private fun photoDir(): File = File(context.filesDir, "FarmData/Photos").apply { mkdirs() }

    /** Moves a CameraX JPEG into /FarmData/Photos + writes an EXIF-rotated 512px thumbnail. */
    suspend fun saveCapturedFile(source: File): CapturedPhotoRef {
        val id = UUID.randomUUID().toString()
        val dir = photoDir()
        val full = File(dir, "$id.jpg")
        val thumb = File(dir, "${id}_thumb.jpg")
        withContext(Dispatchers.IO) {
            if (!source.renameTo(full)) {
                source.copyTo(full, overwrite = true)
                source.delete()
            }
            writeThumbnail(full, thumb)
        }
        return CapturedPhotoRef(id = id, localUri = full.absolutePath, thumbnailUri = thumb.absolutePath)
    }

    /** Best-effort removal of a captured photo's files (cancel path / unsaved drafts). */
    fun delete(photo: CapturedPhotoRef) {
        File(photo.localUri).delete()
        File(photo.thumbnailUri).delete()
    }

    private fun writeThumbnail(src: File, dst: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 512 || bounds.outHeight / (sample * 2) >= 512) sample *= 2
        val decoded = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return
        val rotated = applyExifRotation(decoded, src.path)
        if (rotated !== decoded) decoded.recycle()
        val scaled = scaleDown(rotated, maxSide = 512)
        if (scaled !== rotated) rotated.recycle()
        FileOutputStream(dst).use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        scaled.recycle()
    }

    private fun applyExifRotation(bitmap: Bitmap, path: String): Bitmap {
        val degrees = try {
            when (
                ExifInterface(path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) {
            0f
        }
        if (degrees == 0f) return bitmap
        return Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true
        )
    }

    private fun scaleDown(src: Bitmap, maxSide: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxSide && h <= maxSide) return src
        val scale = maxSide.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(
            src,
            (w * scale).toInt().coerceAtLeast(1),
            (h * scale).toInt().coerceAtLeast(1),
            true
        )
    }
}
