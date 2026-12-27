package com.example.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.px(value: Int) = (value * resources.displayMetrics.density).toInt()
private fun surface(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }
private fun pressSurface(fill: Int, ripple: Int, radius: Float) = RippleDrawable(
    ColorStateList.valueOf(ripple), surface(fill, radius), surface(android.graphics.Color.WHITE, radius))

internal class ClipboardPanel(
    context: Context, private val colors: Palette, private val scope: CoroutineScope,
    private val repository: ClipboardRepository, private val settings: () -> AppSettings,
    private val onHistoryToggle: (Boolean) -> Unit, back: () -> Unit, private val paste: (ClipboardEntry) -> Unit,
) : LinearLayout(context) {
    private val selected = linkedSetOf<Long>()
    private var entries = emptyList<ClipboardEntry>()
    private var editing = false
    private var pinnedTab = false
    private var updating = false
    private var refreshJob: Job? = null
    private val refreshSignal = MutableStateFlow(0L)
    private val titleFont = ResourcesCompat.getFont(context, R.font.hind_siliguri_semibold)
    private val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val tabs = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val actions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val list = RecyclerView(context).apply {
        layoutManager = GridLayoutManager(context, 2)
        itemAnimator = null
        clipToPadding = false
        setPadding(context.px(4), 0, context.px(4), context.px(4))
        contentDescription = "Clipboard cards"
    }
    private val empty = label("", 14f).apply { gravity = Gravity.CENTER; setTextColor(colors.superColor); visibility = GONE }
    private val history = Switch(context).apply {
        showText = false
        switchMinWidth = context.px(30)
        thumbTintList = ColorStateList.valueOf(colors.keyText)
        trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colors.accent, colors.wideKey))
        layoutParams = LayoutParams(context.px(46), LayoutParams.MATCH_PARENT)
        setOnClickListener { onHistoryToggle(isChecked) }
    }
    private val mode = button("✎", "Edit clipboard") { editing = !editing; selected.clear(); render() }
    private val recent = button("Recent", "Clipboard Recent") { switchTab(false) }
    private val pinned = button("Pinned", "Clipboard Pinned") { switchTab(true) }
    private val pinSelection = button("Pin", "Pin selected clips") { changePins(selected.toSet(), !pinnedTab) }
    private val editSelection = button("Edit", "Edit selected clip") {
        entries.singleOrNull { it.id in selected }?.takeIf { it.text != null }?.let { openEditor(it) }
    }
    private val deleteSelection = button("Delete", "Delete selected clips") {
        val ids = selected.toSet()
        update { repository.delete(ids); true }
    }
    private val cards = Cards()
    init {
        orientation = VERTICAL
        setBackgroundColor(colors.background)
        header.addView(button("‹", "Back to keyboard", back))
        header.addView(label("Clipboard", 20f).apply { typeface = titleFont }, LayoutParams(0, context.px(42), 1f))
        header.addView(history); header.addView(mode)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, context.px(44)))
        fun addControls(row: LinearLayout, vararg controls: TextView) {
            row.setPadding(context.px(5), 0, context.px(5), 0)
            controls.forEach { row.addView(it, LayoutParams(0, context.px(35), 1f).apply { setMargins(context.px(2), 0, context.px(2), 0) }) }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, context.px(39)))
        }
        addControls(tabs, recent, pinned)
        addControls(actions, pinSelection, editSelection, deleteSelection, button("+", "Add clipboard text") { openEditor(null) })
        list.adapter = cards
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        render()
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshJob = scope.launch {
            combine(repository.updates, refreshSignal) { _, _ -> settings().clipboardRetentionHours }.collectLatest { retention ->
                val snapshot = withContext(Dispatchers.IO) { runCatching { repository.list(retention) }.getOrNull() }
                if (snapshot != null) { entries = snapshot; render() }
            }
        }
    }
    override fun onDetachedFromWindow() {
        refreshJob?.cancel()
        refreshJob = null
        super.onDetachedFromWindow()
    }
    fun settingsChanged() { render(); refreshSignal.value++ }

    private fun switchTab(showPinned: Boolean) {
        if (pinnedTab == showPinned) return
        pinnedTab = showPinned
        selected.clear()
        render(scrollToTop = true)
    }
    private fun changePins(ids: Set<Long>, pin: Boolean) {
        if (ids.isNotEmpty()) update { repository.pin(ids, pin) }
    }
    private fun update(action: () -> Boolean) {
        if (updating) return
        updating = true
        scope.launch {
            val success = withContext(Dispatchers.IO) { runCatching(action).getOrDefault(false) }
            updating = false
            selected.clear()
            if (isAttachedToWindow && !success) Toast.makeText(context, "Couldn't update the clipboard. Check the pin limit.", Toast.LENGTH_SHORT).show()
            render()
        }
    }
    private fun render(scrollToTop: Boolean = false) {
        history.isChecked = settings().clipboardHistory
        history.contentDescription = "Clipboard history: ${if (settings().clipboardHistory) "on" else "off"}"
        mode.text = if (editing) "✓" else "✎"
        actions.visibility = if (editing) VISIBLE else GONE
        val pinCount = entries.count { it.pinned }
        setTab(recent, "Recent", entries.size - pinCount, !pinnedTab)
        setTab(pinned, "Pinned", pinCount, pinnedTab)
        val visible = entries.filter { it.pinned == pinnedTab }
        selected.retainAll(visible.map { it.id }.toSet())
        pinSelection.text = if (pinnedTab) "Unpin" else "Pin"
        pinSelection.contentDescription = if (pinnedTab) "Unpin selected clips" else "Pin selected clips"
        pinSelection.isEnabled = selected.isNotEmpty() && !updating
        editSelection.isEnabled = selected.size == 1 && visible.any { it.id in selected && it.text != null } && !updating
        deleteSelection.isEnabled = selected.isNotEmpty() && !updating
        list.visibility = if (visible.isEmpty()) GONE else VISIBLE
        empty.visibility = if (visible.isEmpty()) VISIBLE else GONE
        empty.text = when {
            pinnedTab -> "Tap the pin on a clip to keep it here."
            !settings().clipboardHistory -> "Turn on history to save new copies."
            else -> "Copy text or an image to see it here."
        }
        val showLatest = !pinnedTab && !list.canScrollVertically(-1) &&
            visible.firstOrNull()?.id != cards.currentList.firstOrNull()?.clip?.id
        cards.submitList(visible.map { CardRow(it, it.id in selected, editing) }) {
            if ((scrollToTop || showLatest) && visible.isNotEmpty()) list.scrollToPosition(0)
        }
    }
    private fun setTab(view: TextView, text: String, count: Int, active: Boolean) {
        view.text = if (count == 0) text else "$text  $count"
        view.isSelected = active
        view.setTextColor(if (active) colors.onAccent else colors.keyText)
        view.background = pressSurface(if (active) colors.accent else colors.key, colors.wideKeyPressed, context.px(9).toFloat())
    }
    private fun openEditor(entry: ClipboardEntry?) {
        context.startActivity(Intent(context, ClipboardEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("clip_id", entry?.id ?: -1L).putExtra("text", entry?.text.orEmpty()))
    }
    private fun label(text: String, size: Float): TextView = TextView(context).apply {
        this.text = text; textSize = size; setTextColor(colors.keyText); gravity = Gravity.CENTER_VERTICAL
    }
    private fun button(text: String, description: String, click: () -> Unit): TextView = label(text, if (text.length > 1) 12f else 25f).apply {
        gravity = Gravity.CENTER; contentDescription = description; typeface = titleFont
        layoutParams = LayoutParams(context.px(42), LayoutParams.MATCH_PARENT)
        background = pressSurface(android.graphics.Color.TRANSPARENT, colors.wideKeyPressed, context.px(8).toFloat())
        isFocusable = true; setOnClickListener { click() }
    }
    private data class CardRow(val clip: ClipboardEntry, val selected: Boolean, val editing: Boolean)
    private inner class Cards : ListAdapter<CardRow, CardHolder>(object : DiffUtil.ItemCallback<CardRow>() {
        override fun areItemsTheSame(oldItem: CardRow, newItem: CardRow) = oldItem.clip.id == newItem.clip.id
        override fun areContentsTheSame(oldItem: CardRow, newItem: CardRow) = oldItem == newItem
    }) {
        override fun getItemViewType(position: Int) = if (getItem(position).clip.file != null) 1 else 0
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardHolder {
            val box = FrameLayout(context).apply {
                layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    setMargins(context.px(3), context.px(3), context.px(3), context.px(4))
                }
            }
            val body = LinearLayout(context).apply {
                orientation = VERTICAL; isFocusable = true; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = context.px(56)
                val padding = context.px(8)
                setPadding(context.px(10), padding, if (viewType == 1) padding else context.px(46), padding)
                foreground = pressSurface(android.graphics.Color.TRANSPARENT, colors.wideKeyPressed, context.px(10).toFloat())
            }
            val text = label("", 14f).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END }
            val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = surface(colors.wideKey, context.px(6).toFloat()) }
            if (viewType == 1) body.addView(image, LayoutParams(LayoutParams.MATCH_PARENT, context.px(84)))
            else body.addView(text, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            box.addView(body, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            val pin = ImageButton(context).apply {
                setImageResource(R.drawable.ic_push_pin)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                isFocusable = true
                layoutParams = FrameLayout.LayoutParams(context.px(40), context.px(40), Gravity.TOP or Gravity.END).apply {
                    topMargin = context.px(4); marginEnd = context.px(4)
                }
            }
            box.addView(pin)
            return CardHolder(box, body, text, image, pin)
        }
        override fun onBindViewHolder(holder: CardHolder, position: Int) {
            val row = getItem(position)
            val item = row.clip
            holder.itemView.background = surface(if (row.selected) colors.wideKey else colors.key, context.px(10).toFloat()).apply {
                if (row.selected) setStroke(context.px(1), this@ClipboardPanel.colors.accent)
            }
            holder.thumbnail?.cancel()
            holder.text.text = item.text.orEmpty()
            if (item.file != null) {
                holder.image.setImageDrawable(null)
                holder.thumbnail = scope.launch {
                    val bitmap = withContext(Dispatchers.IO) { runCatching { repository.thumbnail(item) }.getOrNull() }
                    holder.image.setImageBitmap(bitmap)
                }
            }
            holder.body.contentDescription = item.text?.let { "Clipboard: ${it.take(80)}" } ?: "Clipboard image"
            holder.body.isSelected = row.selected
            holder.body.setOnClickListener {
                if (editing) { if (!selected.add(item.id)) selected.remove(item.id); render() }
                else paste(item)
            }
            holder.body.setOnLongClickListener { editing = true; selected.add(item.id); render(); true }
            holder.pin.contentDescription = "${if (item.pinned) "Unpin" else "Pin"} clip: ${item.text?.take(80) ?: "image"}"
            holder.pin.isSelected = item.pinned
            holder.pin.setColorFilter(if (item.pinned) colors.onAccent else colors.superColor)
            holder.pin.background = pressSurface(if (item.pinned) colors.accent else colors.key,
                colors.wideKeyPressed, context.px(9).toFloat())
            holder.pin.setOnClickListener { changePins(setOf(item.id), !item.pinned) }
        }
        override fun onViewRecycled(holder: CardHolder) {
            holder.thumbnail?.cancel()
            holder.image.setImageDrawable(null)
            super.onViewRecycled(holder)
        }
    }
    private class CardHolder(view: View, val body: LinearLayout, val text: TextView, val image: ImageView,
        val pin: ImageButton) : RecyclerView.ViewHolder(view) { var thumbnail: Job? = null }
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
