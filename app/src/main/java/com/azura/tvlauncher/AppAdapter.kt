package com.azura.tvlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView

/** What one tile of the home grid shows: an app, or a folder with the apps inside it. */
sealed class Tile {
    abstract val key: String

    data class App(val app: AppInfo) : Tile() {
        override val key get() = app.packageName
    }

    data class Group(val id: String, val name: String, val apps: List<AppInfo>) : Tile() {
        override val key get() = "folder:$id"
    }
}

class AppAdapter(
    private val onClick: (Tile) -> Unit,
    private val onLongClick: (Tile) -> Unit,
    /**
     * How solid a tile's picture is while it is not highlighted, 0 to 255: below 255 the
     * background photo shows through (Settings › Cards and app tiles). The highlighted tile is
     * always solid. Set on the pictures themselves, which costs nothing extra to draw.
     */
    private val restAlpha: Int = 255,
) : ListAdapter<Tile, AppAdapter.Holder>(DIFF) {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val card: androidx.cardview.widget.CardView = view.findViewById(R.id.tileCard)
        /** The tile colour as the theme gives it (see-through with glass), and the same made solid. */
        val restColor: Int = card.cardBackgroundColor.defaultColor
        val banner: ImageView = view.findViewById(R.id.banner)
        val icon: ImageView = view.findViewById(R.id.icon)
        val label: TextView = view.findViewById(R.id.label)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        val holder = Holder(view)
        view.setOnFocusChangeListener { v, focused ->
            val scale = if (focused) 1.08f else 1f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
            holder.label.isSelected = focused
            solidity(holder, focused)
        }
        view.setOnClickListener { (it.tag as? Tile)?.let(onClick) }
        view.setOnLongClickListener { v ->
            (v.tag as? Tile)?.let(onLongClick)
            true
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val tile = getItem(position)
        holder.itemView.tag = tile
        solidity(holder, holder.itemView.isFocused)
        when (tile) {
            is Tile.App -> {
                holder.label.text = tile.app.label
                if (tile.app.banner != null) {
                    holder.banner.setImageDrawable(tile.app.banner)
                    holder.icon.visibility = View.GONE
                } else {
                    holder.banner.setImageDrawable(null)
                    holder.icon.setImageDrawable(tile.app.icon)
                    holder.icon.visibility = View.VISIBLE
                }
            }
            is Tile.Group -> {
                holder.label.text = holder.itemView.context.getString(R.string.folder_label, tile.name, tile.apps.size)
                holder.banner.setImageDrawable(folderArt(holder.itemView.context, tile.apps))
                holder.icon.visibility = View.GONE
            }
        }
    }

    private fun solidity(holder: Holder, focused: Boolean) {
        if (restAlpha >= 255) return
        val alpha = if (focused) 255 else restAlpha
        holder.banner.imageAlpha = alpha
        holder.icon.imageAlpha = alpha
        holder.card.setCardBackgroundColor(if (focused) holder.restColor or 0xFF000000.toInt() else holder.restColor)
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Tile>() {
            override fun areItemsTheSame(a: Tile, b: Tile) = a.key == b.key
            override fun areContentsTheSame(a: Tile, b: Tile) = when {
                a is Tile.App && b is Tile.App -> a.app.label == b.app.label && (a.app.banner == null) == (b.app.banner == null)
                a is Tile.Group && b is Tile.Group -> a.name == b.name && a.apps.joinToString("|") { it.packageName } == b.apps.joinToString("|") { it.packageName }
                else -> false
            }
        }

        /** A folder's picture: its first four apps, two by two. */
        fun folderArt(context: Context, apps: List<AppInfo>): Drawable {
            val w = 320
            val h = 180
            val gap = 8
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val cw = (w - 3 * gap) / 2
            val ch = (h - 3 * gap) / 2
            apps.take(4).forEachIndexed { i, app ->
                val left = gap + (i % 2) * (cw + gap)
                val top = gap + (i / 2) * (ch + gap)
                // A copy, so the app's own tile keeps the size it was laid out with.
                val source = app.banner ?: app.icon
                val d = source.constantState?.newDrawable(context.resources)?.mutate() ?: return@forEachIndexed
                if (app.banner != null) {
                    d.setBounds(left, top, left + cw, top + ch)
                } else {
                    val side = minOf(cw, ch)
                    d.setBounds(left + (cw - side) / 2, top + (ch - side) / 2, left + (cw + side) / 2, top + (ch + side) / 2)
                }
                d.draw(canvas)
            }
            return BitmapDrawable(context.resources, bitmap)
        }
    }
}
