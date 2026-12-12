package com.example.screenshotorganizer.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class OrganizerRepository(private val context: Context) {
    private val dao = ScreenshotDatabase.get(context).screenshots()
    val items = dao.observeAll()
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var autoOrganize: Boolean
        get() = preferences.getBoolean("autoOrganize", true)
        set(value) { preferences.edit().putBoolean("autoOrganize", value).apply() }
    var autoMove: Boolean
        get() = preferences.getBoolean("autoMove", false)
        set(value) { preferences.edit().putBoolean("autoMove", value).apply() }
    var ageDays: Int
        get() = preferences.getInt("ageDays", 90)
        set(value) { preferences.edit().putInt("ageDays", value.coerceAtLeast(1)).apply() }

    fun hasReadPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED ||
            (Build.VERSION.SDK_INT >= 34 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED)
    }

    private fun hasFullReadPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun scan() = scanLock.withLock {
        withContext(Dispatchers.IO) {
            if (!hasReadPermission()) return@withContext
            val known = dao.all().associateBy { it.uri }
            val found = mutableSetOf<String>()
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val pathColumn = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
            val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                pathColumn, MediaStore.Images.Media.DATE_ADDED)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val labeler = ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS)
            try {
                val cursor = context.contentResolver.query(collection, projection, null, null, null)
                    ?: return@withContext
                cursor.use {
                    while (it.moveToNext()) {
                        val path = it.getString(2).orEmpty()
                        val bucket = it.getString(1).orEmpty()
                        if (!path.contains("screenshot", true) && !bucket.contains("screenshot", true)) continue
                        val uri = ContentUris.withAppendedId(collection, it.getLong(0))
                        val key = uri.toString()
                        found.add(key)
                        val previous = known[key]
                        if (previous != null) {
                            if (previous.path != path) dao.put(previous.copy(path = path))
                            continue
                        }
                        try {
                            val image = InputImage.fromFilePath(context, uri)
                            val text = recognizer.process(image).await().text
                            val labels = labeler.process(image).await().map { label -> label.text }.distinct()
                            val digest = MessageDigest.getInstance("SHA-256")
                            context.contentResolver.openInputStream(uri)?.use { stream ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = stream.read(buffer)
                                    if (count < 0) break
                                    digest.update(buffer, 0, count)
                                }
                            } ?: continue
                            val hash = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
                            dao.put(Screenshot(key, Classifier.classify(text, labels), labels.joinToString(", "),
                                text, it.getLong(3) * 1000, hash, path))
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Unreadable images can be retried on the next scan.
                        }
                    }
                }
                if (hasFullReadPermission()) known.keys.filterNot { it in found }.forEach { dao.delete(it) }
            } finally {
                recognizer.close()
                labeler.close()
            }
        }
    }

    suspend fun all(): List<Screenshot> = dao.all()
    suspend fun forget(uri: String) = dao.delete(uri)

    fun albumPath(category: String): String =
        "${Environment.DIRECTORY_PICTURES}/Screenshots/${category.replace("/", "-")}/"

    fun needsMove(item: Screenshot): Boolean {
        val target = albumPath(item.category).trimEnd('/')
        return !item.path.replace('\\', '/').trimEnd('/').contains(target, ignoreCase = true)
    }

    fun move(item: Screenshot) {
        val uri = Uri.parse(item.uri)
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply { put(MediaStore.Images.Media.RELATIVE_PATH, albumPath(item.category)) }
            check(context.contentResolver.update(uri, values, null, null) > 0) { "Could not move image" }
        } else {
            val source = File(item.path)
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "Screenshots/${item.category.replace("/", "-")}")
            check(folder.isDirectory || folder.mkdirs()) { "Could not create album" }
            val destination = File(folder, source.name)
            check(!destination.exists() && source.renameTo(destination)) { "Could not move image" }
            val values = ContentValues().apply { put(MediaStore.Images.Media.DATA, destination.absolutePath) }
            try {
                check(context.contentResolver.update(uri, values, null, null) > 0)
            } catch (e: Exception) {
                destination.renameTo(source)
                throw e
            }
        }
    }

    companion object { private val scanLock = Mutex() }
}
