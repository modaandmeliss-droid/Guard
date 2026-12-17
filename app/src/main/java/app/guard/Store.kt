package app.guard

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException

/** Файли Guard лежать у приватній папці додатка всередині профілю, під своїми іменами. */
object Store {
    const val PHOTOS = "photos"
    const val FILES = "files"
    const val MAX_IMPORT_BYTES = 100L * 1024L * 1024L

    fun dir(context: Context, kind: String): File =
        File(context.filesDir, "vault/$kind").also { it.mkdirs() }

    fun mimeOf(file: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"

    fun list(context: Context, kind: String): List<FileTile> =
        dir(context, kind).listFiles().orEmpty()
            .filter { it.isFile && it.canonicalFile.parentFile == dir(context, kind).canonicalFile }
            .sortedByDescending { it.lastModified() }
            .map { FileTile(it, mimeOf(it)) }

    fun contentUri(file: File): Uri = Uri.Builder()
        .scheme("content")
        .authority(GuardProvider.AUTHORITY)
        .appendPath(file.parentFile!!.name)
        .appendPath(file.name)
        .build()

    fun add(context: Context, uri: Uri) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val kind = if (mime.startsWith("image/") || mime.startsWith("video/")) PHOTOS else FILES

        var name = displayName(resolver, uri) ?: uri.lastPathSegment ?: "file"
        if (File(name).extension.isEmpty()) {
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.let { name += ".$it" }
        }

        val safeName = File(name).name
        val target = unique(dir(context, kind), safeName)
        val input = resolver.openInputStream(uri) ?: throw IOException("File is unavailable")
        try {
            input.use { src ->
                target.outputStream().buffered().use { dst ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = src.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMPORT_BYTES) throw IOException("File exceeds the 100 MB limit")
                        dst.write(buffer, 0, count)
                    }
                }
            }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private fun unique(dir: File, name: String): File {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trimStart('.').ifBlank { "file" }
        val base = File(clean).nameWithoutExtension
        val ext = File(clean).extension.let { if (it.isEmpty()) "" else ".$it" }
        var file = File(dir, clean)
        var n = 1
        while (file.exists()) {
            file = File(dir, "$base ($n)$ext")
            n++
        }
        return file
    }
}
