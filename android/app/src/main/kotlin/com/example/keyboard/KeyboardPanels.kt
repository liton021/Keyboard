package com.example.keyboard

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.px(value: Int) = (value * resources.displayMetrics.density).toInt()
private fun surface(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

internal class ClipboardPanel(
    context: Context, private val colors: Palette, private val scope: CoroutineScope,
    private val repository: ClipboardRepository, private val settings: () -> AppSettings,
    private val onHistoryToggle: () -> Unit, back: () -> Unit, private val paste: (ClipboardEntry) -> Unit,
) : LinearLayout(context) {
    private val selected = linkedSetOf<Long>()
    private var entries = emptyList<ClipboardEntry>()
    private var editing = false
    private val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val actions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; visibility = GONE }
    private val list = RecyclerView(context).apply {
        layoutManager = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
        itemAnimator = null
        clipToPadding = false
        setPadding(context.px(2), 0, context.px(2), context.px(2))
        contentDescription = "Clipboard cards"
    }
    private val history = Switch(context).apply {
        showText = false
        switchMinWidth = context.px(34)
        thumbTintList = android.content.res.ColorStateList.valueOf(colors.keyText)
        trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colors.accent, colors.wideKey))
        layoutParams = LayoutParams(context.px(40), LayoutParams.MATCH_PARENT)
        setOnClickListener { onHistoryToggle(); post { refresh() } }
    }
    private val mode = button("✎", "Edit clipboard") { editing = !editing; selected.clear(); render() }
    private val cards = Cards()
    init {
        orientation = VERTICAL
        setBackgroundColor(colors.background)
        header.addView(button("‹", "Back to keyboard", back))
        header.addView(label("Clipboard", 19f), LayoutParams(0, context.px(42), 1f))
        header.addView(history); header.addView(mode)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, context.px(42)))
        actions.addView(button("Pin", "Pin selected clips") { update { repository.pin(it, true) } }, LayoutParams(0, context.px(34), 1f))
        actions.addView(button("Unpin", "Unpin selected clips") { update { repository.pin(it, false) } }, LayoutParams(0, context.px(34), 1f))
        actions.addView(button("Edit", "Edit selected clip") {
            entries.firstOrNull { it.id in selected && it.text != null }?.let { openEditor(it) }
        }, LayoutParams(0, context.px(34), 1f))
        actions.addView(button("Delete", "Delete selected clips") { update { repository.delete(it); true } }, LayoutParams(0, context.px(34), 1f))
        actions.addView(button("+", "Add clipboard text") { openEditor(null) }, LayoutParams(0, context.px(34), 0.6f))
        addView(actions)
        list.adapter = cards
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        refresh()
    }
    fun refresh() {
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) { repository.list(settings().clipboardRetentionHours) }
            entries = snapshot
            render()
        }
    }
    private fun update(action: (Set<Long>) -> Boolean) {
        val ids = selected.toSet()
        if (ids.isEmpty()) return
        scope.launch {
            // Freeze the selection until the serialized storage update completes.
            mode.isEnabled = false; actions.isEnabled = false
            val success = withContext(Dispatchers.IO) { action(ids) }
            mode.isEnabled = true; actions.isEnabled = true
            if (!success) Toast.makeText(context, "Pin limit reached. Remove a pinned clip first.", Toast.LENGTH_SHORT).show()
            selected.removeAll(ids); refresh()
        }
    }
    private fun render() {
        history.isChecked = settings().clipboardHistory
        history.contentDescription = "Clipboard history: ${if (settings().clipboardHistory) "on" else "off"}"
        mode.text = if (editing) "✓" else "✎"
        actions.visibility = if (editing) VISIBLE else GONE
        cards.rows = buildList {
            add("Recent")
            addAll(entries.filterNot { it.pinned })
            if (entries.none { !it.pinned }) add(if (settings().clipboardHistory) "Copied text and images appear here" else "Clipboard history is paused")
            if (entries.any { it.pinned }) { add("Pinned"); addAll(entries.filter { it.pinned }) }
        }
        cards.notifyDataSetChanged()
    }
    private fun openEditor(entry: ClipboardEntry?) {
        context.startActivity(Intent(context, ClipboardEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("clip_id", entry?.id ?: -1L).putExtra("text", entry?.text.orEmpty()))
    }
    private fun label(text: String, size: Float): TextView = TextView(context).apply {
        this.text = text; textSize = size; setTextColor(colors.keyText); gravity = Gravity.CENTER_VERTICAL
    }
    private fun button(text: String, description: String, click: () -> Unit): TextView = label(text, if (text.length > 1) 12f else 25f).apply {
        gravity = Gravity.CENTER; contentDescription = description
        layoutParams = LayoutParams(context.px(40), LayoutParams.MATCH_PARENT)
        isClickable = true; setOnClickListener { click() }
    }
    private inner class Cards : RecyclerView.Adapter<CardHolder>() {
        var rows = emptyList<Any>()
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardHolder {
            val box = LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = StaggeredGridLayoutManager.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    setMargins(context.px(3), context.px(3), context.px(3), context.px(3))
                    isFullSpan = viewType == 0
                }
            }
            return CardHolder(box)
        }
        override fun onBindViewHolder(holder: CardHolder, position: Int) {
            val box = holder.itemView as LinearLayout
            box.removeAllViews()
            val item = rows[position]
            if (item is String) {
                box.background = null; box.setPadding(context.px(2), context.px(4), 0, context.px(1))
                box.addView(label(item, 12f).apply { alpha = 0.65f })
                box.setOnClickListener(null); box.setOnLongClickListener(null); box.contentDescription = null
                return
            }
            item as ClipboardEntry
            box.background = surface(if (item.id in selected) colors.wideKey else colors.key, context.px(7).toFloat())
            box.setPadding(context.px(9), context.px(8), context.px(9), context.px(8))
            if (item.file != null) {
                val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; tag = item.id }
                box.addView(image, LayoutParams(LayoutParams.MATCH_PARENT, context.px(126)))
                scope.launch {
                    val bitmap = withContext(Dispatchers.IO) { repository.thumbnail(item) }
                    if (image.tag == item.id) image.setImageBitmap(bitmap)
                }
            } else box.addView(label(item.text.orEmpty(), 14f).apply {
                maxLines = 5; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            box.contentDescription = if (item.text == null) "Clipboard image${if (item.pinned) ", pinned" else ""}" else "Clipboard: ${item.text.take(80)}"
            box.setOnClickListener {
                if (editing) { if (!selected.add(item.id)) selected.remove(item.id); render() }
                else paste(item)
            }
            box.setOnLongClickListener { editing = true; selected.add(item.id); render(); true }
        }
    }
    private class CardHolder(view: View) : RecyclerView.ViewHolder(view)
}

internal class EmojiPanel(
    context: Context, private val colors: Palette, private val scope: CoroutineScope,
    private val catalog: EmojiCatalog, private val personal: PersonalRepository,
    private val remember: () -> Boolean, private val convert: (String) -> String,
    back: () -> Unit, private val insert: (String) -> Unit, delete: () -> Unit,
) : LinearLayout(context) {
    private var category = "Recent"
    private var recent = emptyList<String>()
    private var preferred = emptyMap<String, String>()
    private var rawQuery = ""
    private var banglaSearch = false
    private var searching = false
    private val title = label("Emoji", 18f)
    private val search = label("⌕", 25f).apply { contentDescription = "Search emoji" }
    private val tabs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
    private val tabRow = LinearLayout(context)
    private val searchKeys = LinearLayout(context).apply { orientation = VERTICAL; visibility = GONE }
    private val footer = LinearLayout(context)
    private val emojiAdapter = Emojis()
    private val grid = RecyclerView(context).apply {
        layoutManager = GridLayoutManager(context, maxOf(6, resources.displayMetrics.widthPixels / context.px(43)))
        adapter = emojiAdapter; itemAnimator = null; contentDescription = "Emoji grid"
    }
    init {
        orientation = VERTICAL; setBackgroundColor(colors.background)
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(button("‹", "Back to keyboard", back), LayoutParams(context.px(40), context.px(38)))
        header.addView(title, LayoutParams(0, context.px(38), 1f))
        header.addView(search, LayoutParams(context.px(40), context.px(38)))
        header.addView(button("⌫", "Emoji backspace") {
            if (searching) { rawQuery = rawQuery.dropLast(1); render() } else delete()
        }, LayoutParams(context.px(44), context.px(38)))
        addView(header)
        tabs.addView(tabRow); addView(tabs, LayoutParams(LayoutParams.MATCH_PARENT, context.px(34)))
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(searchKeys, LayoutParams(LayoutParams.MATCH_PARENT, context.px(100)))
        footer.addView(button("ABC", "Return to letters", back), LayoutParams(0, context.px(32), 1f))
        footer.addView(label("", 11f), LayoutParams(0, context.px(32), 3f))
        addView(footer)
        search.setOnClickListener { searching = !searching; rawQuery = ""; searchKeys.visibility = if (searching) VISIBLE else GONE; render() }
        buildSearchKeys(); render(); refreshRecents()
    }
    fun refreshRecents() {
        scope.launch {
            recent = withContext(Dispatchers.IO) { if (remember()) personal.recentEmoji() else emptyList() }
            preferred = recent.asReversed().associateBy { EmojiCatalog.variantKey(it) }
            render()
        }
    }
    private fun render() {
        val query = if (banglaSearch) convert(rawQuery) else rawQuery
        footer.visibility = VISIBLE
        tabs.visibility = if (searching) GONE else VISIBLE
        title.text = if (searching) query.ifEmpty { "Search emoji…" } else if (category == "Recent") {
            if (recent.isEmpty()) "Emoji" else "Recently used"
        } else category
        tabRow.removeAllViews()
        val icons = listOf("◷", "😀", "👋", "🐾", "🍎", "🚗", "⚽", "💡", "♥", "🏳️")
        (listOf("Recent") + catalog.categories).forEachIndexed { index, name ->
            tabRow.addView(button(icons.getOrElse(index) { "•" }, "Emoji category: $name") {
                category = name; render(); grid.scrollToPosition(0)
            }.apply { alpha = if (name == category) 1f else 0.55f }, LayoutParams(context.px(38), LayoutParams.MATCH_PARENT))
        }
        emojiAdapter.entries = if (searching && query.isNotEmpty()) catalog.palette("", query)
            else if (category == "Recent") recent.mapNotNull(catalog::entry).ifEmpty { catalog.palette("Smileys & Emotion").take(32) }
            else catalog.palette(category).map { entry -> catalog.entry(preferred[EmojiCatalog.variantKey(entry.text)].orEmpty()) ?: entry }
        emojiAdapter.notifyDataSetChanged()
    }
    private fun showVariants(text: String) {
        val variants = catalog.variants(text)
        if (variants.size <= 1) return
        tabs.visibility = VISIBLE
        tabRow.removeAllViews()
        tabRow.addView(button("×", "Close emoji variants") { render() }, LayoutParams(context.px(36), LayoutParams.MATCH_PARENT))
        variants.forEach { entry -> tabRow.addView(button(entry.text, "Emoji variant: ${entry.name}") {
            select(entry.text)
        }, LayoutParams(context.px(40), LayoutParams.MATCH_PARENT)) }
    }
    private fun select(text: String) {
        insert(text)
        if (remember()) {
            recent = (listOf(text) + recent.filterNot { it == text }).take(90)
            preferred = recent.asReversed().associateBy { EmojiCatalog.variantKey(it) }
        }
    }
    private fun buildSearchKeys() {
        for (letters in listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")) {
            val row = LinearLayout(context)
            for (letter in letters) row.addView(button(letter.toString(), "Emoji search key $letter") {
                rawQuery += letter; render()
            }, LayoutParams(0, 0, 1f).apply { height = LayoutParams.MATCH_PARENT })
            searchKeys.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        val bottom = LinearLayout(context)
        bottom.addView(button("বাংলা / EN", "Emoji search language") { banglaSearch = !banglaSearch; render() }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        bottom.addView(button("Space", "Emoji search space") { rawQuery += " "; render() }, LayoutParams(0, LayoutParams.MATCH_PARENT, 2f))
        bottom.addView(button("Done", "Close emoji search") { searching = false; searchKeys.visibility = GONE; rawQuery = ""; render() }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        searchKeys.addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }
    private fun label(text: String, size: Float): TextView = EmojiSupport.text(context).apply {
        this.text = text; textSize = size; setTextColor(colors.keyText); gravity = Gravity.CENTER; includeFontPadding = false
    }
    private fun button(text: String, description: String, click: () -> Unit): TextView = label(text, if (text.length > 3) 12f else 21f).apply {
        contentDescription = description; setOnClickListener { click() }
    }
    private inner class Emojis : RecyclerView.Adapter<EmojiHolder>() {
        var entries = emptyList<EmojiCatalog.Entry>()
        override fun getItemCount() = entries.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = EmojiHolder(label("", 27f).apply {
            layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, context.px(43))
        })
        override fun onBindViewHolder(holder: EmojiHolder, position: Int) {
            val entry = entries[position]
            (holder.itemView as TextView).apply {
                text = entry.text; contentDescription = "Emoji: ${entry.name}"
                setOnClickListener { select(entry.text) }
                setOnLongClickListener { showVariants(entry.text); true }
            }
        }
    }
    private class EmojiHolder(view: View) : RecyclerView.ViewHolder(view)
}
