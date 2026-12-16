package app.guard

import android.content.ComponentName
import android.graphics.drawable.Drawable
import java.io.File

sealed class Tile(val label: String)

class AppTile(
    label: String,
    val icon: Drawable,
    val pkg: String,
    val component: ComponentName,
) : Tile(label)

class FileTile(val file: File, val mime: String) : Tile(file.name) {
    val visual: Boolean
        get() = mime.startsWith("image/") || mime.startsWith("video/")
}
