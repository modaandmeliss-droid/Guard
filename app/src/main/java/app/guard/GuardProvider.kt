package app.guard

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Віддає файли Guard програмам профілю лише для читання й лише за виданим дозволом. */
class GuardProvider : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY)

    override fun getType(uri: Uri): String = Store.mimeOf(resolve(uri))

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor {
        val file = resolve(uri)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
            addRow(arrayOf(file.name, file.length()))
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0

    private fun resolve(uri: Uri): File {
        val (kind, name) = uri.pathSegments.takeIf { it.size == 2 } ?: throw FileNotFoundException(uri.toString())
        if (kind != Store.PHOTOS && kind != Store.FILES) throw FileNotFoundException(uri.toString())
        val dir = Store.dir(requireNotNull(context), kind)
        val file = File(dir, name)
        if (file.canonicalFile.parentFile != dir.canonicalFile || !file.isFile) throw FileNotFoundException(uri.toString())
        return file
    }

    companion object {
        const val AUTHORITY = "app.guard.files"
    }
}
