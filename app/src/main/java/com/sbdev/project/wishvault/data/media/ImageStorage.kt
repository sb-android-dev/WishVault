package com.sbdev.project.wishvault.data.media

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores item photos in app-private storage. Picked images are copied so they survive the
 * picker's temporary URI permission expiring.
 */
@Singleton
class ImageStorage @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dir: File get() = File(context.filesDir, "images").apply { mkdirs() }

    /** A fresh file + content URI for the camera to write into. */
    fun newCameraTarget(): Pair<File, Uri> {
        val file = File(dir, "photo_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    suspend fun importFromUri(source: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(dir, "img_${UUID.randomUUID()}.jpg")
            context.contentResolver.openInputStream(source)?.use { input ->
                file.outputStream().use { input.copyTo(it) }
            } ?: return@runCatching null
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    /** Deletes a photo previously stored by this class; ignores remote URLs. */
    suspend fun deleteIfLocal(imageUrl: String?) = withContext(Dispatchers.IO) {
        val path = imageUrl?.let { Uri.parse(it) }?.takeIf { it.scheme == "file" }?.path ?: return@withContext
        val file = File(path)
        if (file.parentFile == dir) file.delete()
    }

    /** Deletes every stored photo (when the phone's data is cleared at sign-out). */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { it.delete() }
    }
}
