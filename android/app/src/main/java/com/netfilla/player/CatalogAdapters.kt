package com.netfilla.player

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy

private fun formatSubText(item: MediaEntry): String {
    val numRating = item.rating.toDoubleOrNull()
    return if (numRating != null && numRating > 0.0) {
        val clean = if (numRating % 1.0 == 0.0) numRating.toInt().toString() else "%.1f".format(numRating)
        if (item.categoryName.isNotEmpty()) "★ $clean · ${item.categoryName}" else "★ $clean"
    } else {
        item.categoryName
    }
}

class PosterAdapter(
    private val onClick: (MediaEntry) -> Unit
) : RecyclerView.Adapter<PosterAdapter.VH>() {
    private var items: MutableList<MediaEntry> = mutableListOf()

    fun submit(list: List<MediaEntry>) {
        items = list.toMutableList()
        notifyDataSetChanged()
    }

    fun appendItems(more: List<MediaEntry>) {
        if (more.isEmpty()) return
        val start = items.size
        items.addAll(more)
        notifyItemRangeInserted(start, more.size)
    }

    override fun getItemCount(): Int = items.size

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val img: ImageView = v.findViewById(R.id.img_poster)
        val liveBadge: TextView = v.findViewById(R.id.txt_live_badge)
        val title: TextView = v.findViewById(R.id.txt_title)
        val sub: TextView = v.findViewById(R.id.txt_sub)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_poster_card, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val item = items[pos]
        h.title.text = item.name
        val sub = formatSubText(item)
        if (sub.isNotEmpty()) {
            h.sub.visibility = View.VISIBLE
            h.sub.text = sub
        } else {
            h.sub.visibility = View.GONE
        }
        h.liveBadge.visibility = if (item.mediaType == "live") View.VISIBLE else View.GONE

        val imgUrl = item.poster.ifEmpty { item.logo }
        if (imgUrl.startsWith("http")) {
            Glide.with(h.img)
                .load(imgUrl)
                .thumbnail(0.2f)
                .dontAnimate()
                .diskCacheStrategy(DiskCacheStrategy.ALL)
                .override(220, 330)
                .centerCrop()
                .into(h.img)
        } else {
            Glide.with(h.img).clear(h.img)
            h.img.setImageDrawable(null)
        }
        h.itemView.setOnClickListener { onClick(item) }
    }
}

class TopSeriesAdapter(
    private val onClick: (MediaEntry) -> Unit
) : RecyclerView.Adapter<TopSeriesAdapter.VH>() {
    private var items: List<MediaEntry> = emptyList()

    fun submit(list: List<MediaEntry>) {
        items = list.take(10)
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val rank: TextView = v.findViewById(R.id.txt_rank)
        val img: ImageView = v.findViewById(R.id.img_poster)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_top_series, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val item = items[pos]
        h.rank.text = (pos + 1).toString()
        if (item.poster.startsWith("http")) {
            Glide.with(h.img)
                .load(item.poster)
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .override(280, 420)
                .centerCrop()
                .into(h.img)
        } else {
            Glide.with(h.img).clear(h.img)
            h.img.setImageDrawable(null)
        }
        h.itemView.setOnClickListener { onClick(item) }
    }
}

class ContinueAdapter(
    private val onClick: (MediaEntry) -> Unit
) : RecyclerView.Adapter<ContinueAdapter.VH>() {
    private var items: MutableList<MediaEntry> = mutableListOf()

    fun submit(list: List<MediaEntry>) {
        items = list.toMutableList()
        notifyDataSetChanged()
    }

    fun appendItems(more: List<MediaEntry>) {
        if (more.isEmpty()) return
        val start = items.size
        items.addAll(more)
        notifyItemRangeInserted(start, more.size)
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val thumb: ImageView = v.findViewById(R.id.img_thumb)
        val title: TextView = v.findViewById(R.id.txt_title)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_continue_card, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val item = items[pos]
        h.title.text = item.name
        val url = item.backdrop.ifEmpty { item.poster }.ifEmpty { item.logo }
        if (url.startsWith("http")) {
            Glide.with(h.thumb).load(url).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).override(320, 184).centerCrop().into(h.thumb)
        } else {
            Glide.with(h.thumb).clear(h.thumb)
            h.thumb.setImageDrawable(null)
        }
        h.itemView.setOnClickListener { onClick(item) }
    }
}

class CategoryChipAdapter(
    private val onSelect: (String) -> Unit
) : RecyclerView.Adapter<CategoryChipAdapter.VH>() {
    private var cats: List<CategoryItem> = emptyList()
    private var selectedId: String = "ALL"

    fun submit(allLabel: String, list: List<CategoryItem>, activeId: String) {
        cats = listOf(CategoryItem("ALL", allLabel)) + list
        selectedId = activeId
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val txt: TextView = v.findViewById(R.id.txt_chip)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_category_chip, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = cats.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val cat = cats[pos]
        val active = cat.id == selectedId
        h.txt.text = cat.name
        h.txt.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip_inactive)
        h.txt.setTextColor(if (active) 0xFF09090B.toInt() else 0xFFA1A1AA.toInt())
        h.itemView.setOnClickListener {
            selectedId = cat.id
            notifyDataSetChanged()
            onSelect(cat.id)
        }
    }
}

class LiveChannelAdapter(
    private val isFav: (MediaEntry) -> Boolean,
    private val onToggleFav: (MediaEntry) -> Unit,
    private val onClick: (MediaEntry) -> Unit
) : RecyclerView.Adapter<LiveChannelAdapter.VH>() {
    private var items: MutableList<MediaEntry> = mutableListOf()

    fun submit(list: List<MediaEntry>) {
        items = list.toMutableList()
        notifyDataSetChanged()
    }

    fun appendItems(more: List<MediaEntry>) {
        if (more.isEmpty()) return
        val start = items.size
        items.addAll(more)
        notifyItemRangeInserted(start, more.size)
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val logo: ImageView = v.findViewById(R.id.img_logo)
        val initials: TextView = v.findViewById(R.id.txt_initials)
        val name: TextView = v.findViewById(R.id.txt_name)
        val category: TextView = v.findViewById(R.id.txt_category)
        val fav: TextView = v.findViewById(R.id.btn_fav)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_live_channel, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val ch = items[pos]
        h.name.text = ch.name
        h.category.text = ch.categoryName.ifEmpty { "Live TV" }
        val saved = isFav(ch)
        h.fav.text = if (saved) "★" else "☆"
        h.fav.setTextColor(if (saved) 0xFFFACC15.toInt() else 0xFFA1A1AA.toInt())

        if (ch.logo.startsWith("http")) {
            h.initials.visibility = View.GONE
            h.logo.visibility = View.VISIBLE
            Glide.with(h.logo).load(ch.logo).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).override(100, 100).fitCenter().into(h.logo)
        } else {
            Glide.with(h.logo).clear(h.logo)
            h.logo.visibility = View.GONE
            h.initials.visibility = View.VISIBLE
            h.initials.text = ch.name.take(2).uppercase().ifEmpty { "TV" }
        }

        h.itemView.setOnClickListener { onClick(ch) }
        h.fav.setOnClickListener {
            onToggleFav(ch)
            notifyItemChanged(h.bindingAdapterPosition)
        }
    }
}

class EpisodeAdapter(
    private val fallbackBackdrop: String,
    private val onClick: (EpisodeItem, Int) -> Unit
) : RecyclerView.Adapter<EpisodeAdapter.VH>() {
    private var items: List<EpisodeItem> = emptyList()

    fun submit(list: List<EpisodeItem>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val still: ImageView = v.findViewById(R.id.img_still)
        val title: TextView = v.findViewById(R.id.txt_ep_title)
        val meta: TextView = v.findViewById(R.id.txt_ep_meta)
        val plot: TextView = v.findViewById(R.id.txt_ep_plot)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_episode, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val ep = items[pos]
        h.title.text = "Ep. ${ep.episodeNum} — ${ep.title}"
        val metaParts = listOfNotNull(
            ep.duration.takeIf { it.isNotEmpty() },
            ep.ext.uppercase().takeIf { it.isNotEmpty() }
        )
        h.meta.text = metaParts.joinToString(" · ")
        h.plot.text = ep.plot
        h.plot.visibility = if (ep.plot.isNotEmpty()) View.VISIBLE else View.GONE

        val imgUrl = ep.still.ifEmpty { fallbackBackdrop }
        if (imgUrl.startsWith("http")) {
            Glide.with(h.still).load(imgUrl).diskCacheStrategy(DiskCacheStrategy.AUTOMATIC).override(240, 140).centerCrop().into(h.still)
        } else {
            Glide.with(h.still).clear(h.still)
            h.still.setImageDrawable(null)
        }
        h.itemView.setOnClickListener { onClick(ep, pos) }
    }
}
