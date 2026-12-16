package app.guard

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import java.util.concurrent.Executors

class GridAdapter(context: Context) : BaseAdapter() {
    private val inflater = LayoutInflater.from(context)
    private val density = context.resources.displayMetrics.density
    private val workers = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    var items: List<Tile> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getCount() = items.size

    override fun getItem(position: Int): Tile = items[position]

    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: inflater.inflate(R.layout.item_tile, parent, false)
        val icon = view.findViewById<ImageView>(R.id.icon)
        val label = view.findViewById<TextView>(R.id.label)
        val tile = getItem(position)
        icon.tag = tile
        label.text = tile.label

        when {
            tile is AppTile -> {
                show(icon, label, ICON_DP, labelVisible = true)
                icon.setImageDrawable(tile.icon)
            }
            tile is FileTile && tile.visual -> {
                show(icon, label, PHOTO_DP, labelVisible = false)
                icon.scaleType = ImageView.ScaleType.CENTER_CROP
                bindThumbnail(icon, tile)
            }
            else -> {
                show(icon, label, ICON_DP, labelVisible = true)
                icon.setImageResource(R.drawable.ic_file)
            }
        }
        return view
    }

    fun release() = workers.shutdownNow()

    private fun show(icon: ImageView, label: TextView, dp: Int, labelVisible: Boolean) {
        val px = (dp * density).toInt()
        val params = icon.layoutParams
        if (params.width != px) {
            params.width = px
            params.height = px
            icon.layoutParams = params
        }
        icon.scaleType = ImageView.ScaleType.FIT_CENTER
        label.visibility = if (labelVisible) View.VISIBLE else View.GONE
    }

    private fun bindThumbnail(icon: ImageView, tile: FileTile) {
        val cached = cache.get(tile.file.path)
        if (cached != null) {
            icon.setImageBitmap(cached)
            return
        }
        icon.setImageDrawable(null)
        workers.execute {
            val bitmap = runCatching { thumbnail(tile) }.getOrNull() ?: return@execute
            cache.put(tile.file.path, bitmap)
            icon.post { if (icon.tag === tile) icon.setImageBitmap(bitmap) }
        }
    }

    private fun thumbnail(tile: FileTile): Bitmap {
        val size = Size(THUMB_PX, THUMB_PX)
        return if (tile.mime.startsWith("video/")) {
            ThumbnailUtils.createVideoThumbnail(tile.file, size, null)
        } else {
            ThumbnailUtils.createImageThumbnail(tile.file, size, null)
        }
    }

    private companion object {
        const val ICON_DP = 52
        const val PHOTO_DP = 88
        const val THUMB_PX = 256
    }
}
