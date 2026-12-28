package com.yume.emotehint

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * 读取当前输入框里的文字（跳过密码框），在本机匹配表情，弹出可拖动的推荐栏。
 *  - 点一下：复制（或直接分享给当前 App，在设置里选）
 *  - 长按：上方弹出大图预览（GIF 会播放），下面是操作菜单（发到当前 App / 系统分享 / 收藏 / 改关键词）
 *  - 「更多」：展开面板，可按角色、收藏、最近筛选，上下翻
 *  - 输入框刚点开还没打字：显示收藏和最近用过的
 */
class EmoteService : AccessibilityService() {
    companion object {
        const val MAX_RESULTS = 400
        const val GRID_LIMIT = 150
        const val PREVIEW_DP = 160
        private const val TAB_ALL = "全部"
        private const val TAB_FAV = "⭐收藏"
        private const val TAB_RECENT = "最近"
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var wm: WindowManager
    private lateinit var store: Store

    private var root: LinearLayout? = null
    private var strip: LinearLayout? = null
    private var tabs: LinearLayout? = null
    private var panel: LinearLayout? = null
    private var gridScroll: ScrollView? = null
    private var grid: GridLayout? = null
    private var previewBox: LinearLayout? = null
    private var previewImage: ImageView? = null
    private var previewText: TextView? = null

    private var pending: Runnable? = null
    private var lastText = ""
    private var dismissed = false        // 点了 ✕：等这条消息发出去（输入框清空）后再出现
    private var currentPkg: String? = null
    private var results: List<Emote> = emptyList()
    private var expanded = false
    private var tab = TAB_ALL
    private var menuFor: Emote? = null    // 正在显示长按菜单的表情
    private var confirmDelete = false     // 删除要点两次

    override fun onServiceConnected() {
        wm = getSystemService(WindowManager::class.java)!!
        store = Store(this)
        worker.execute { PackStore.load(this) }   // 提前在后台加载数据
    }

    override fun onAccessibilityEvent(ev: AccessibilityEvent) {
        val pkg = ev.packageName?.toString() ?: return
        if (pkg == packageName) return
        when (ev.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // 切到别的 App 就收起（输入法自己的窗口变化不算）
                if (pkg != currentPkg && pkg != imePackage()) hide()
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                val src = ev.source ?: return
                if (!src.isEditable || src.isPassword) return
                if (!store.enabled || !store.appAllowed(pkg)) return
                currentPkg = pkg
                val text = if (src.isShowingHintText) "" else src.text?.toString() ?: ""
                if (text.isEmpty() && store.showOnFocus) {
                    lastText = ""
                    dismissed = false
                    showQuickList()
                }
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                val src = ev.source
                if (ev.isPassword || src?.isPassword == true) { hide(); return }
                if (!store.enabled || !store.appAllowed(pkg)) { hide(); return }
                val text = if (src?.isShowingHintText == true) ""
                else ev.text?.joinToString("")?.takeIf { it.isNotEmpty() } ?: src?.text?.toString() ?: ""
                currentPkg = pkg
                // 输入框从两个字以上一下子变空：多半是发出去了（一个字一个字删掉的不算）
                val prev = lastText
                if (store.logPhrases && text.isEmpty() && prev.length >= 2) {
                    val app = applicationContext
                    worker.execute { PhraseLog.record(app, prev) }
                }
                val context = if (store.useContext && src != null) readContext(src) else ""
                schedule(text, context)
            }
        }
    }

    private fun imePackage(): String? =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')

    /** 上下文：输入框上方、离它最近的一段文字（通常是对方最后一句话） */
    private fun readContext(input: AccessibilityNodeInfo): String {
        val root = rootInActiveWindow ?: return ""
        val inputBox = Rect().also { input.getBoundsInScreen(it) }
        var best = ""
        var bestBottom = -1
        var visited = 0
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || visited > 400) return
            visited++
            val t = n.text?.toString()
            if (!t.isNullOrBlank() && !n.isEditable && n.isVisibleToUser) {
                val r = Rect().also { n.getBoundsInScreen(it) }
                if (r.bottom <= inputBox.top && r.bottom > bestBottom && t.length <= 200) {
                    bestBottom = r.bottom
                    best = t
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        return best.takeLast(40)
    }

    private fun schedule(text: String, context: String) {
        if (text == lastText) return
        lastText = text
        pending?.let { main.removeCallbacks(it) }
        if (text.isBlank()) { dismissed = false; hide(); return }
        if (dismissed) return
        val r = Runnable {
            worker.execute {
                val engine = PackStore.load(this) ?: return@execute
                val personal = store.personalBoost(engine.keysOf(text))
                val result = engine.query(text, store::usage, MAX_RESULTS, personal, context)
                main.post { if (text == lastText && !dismissed) show(result) }
            }
        }
        pending = r
        main.postDelayed(r, store.delayMs.toLong())   // 打字停顿一下再匹配
    }

    /** 输入框为空时：收藏 + 最近用过的 */
    private fun showQuickList() {
        worker.execute {
            val engine = PackStore.load(this) ?: return@execute
            val names = (store.favorites() + store.recent()).distinct()
            val list = names.mapNotNull { engine.findByName(it) }
            main.post { if (lastText.isEmpty() && list.isNotEmpty()) show(list) }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun size() = dp(store.thumbDp)

    private fun chip(text: String, selected: Boolean, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(if (selected) 0xFF202124.toInt() else 0xFFDDDDDD.toInt())
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(if (selected) 0xFFE8EAED.toInt() else 0x33FFFFFF)
        }
        setOnClickListener { onClick() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlay() {
        if (root != null) return
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xEE202124.toInt())
            }
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val handle = TextView(this).apply {
            text = "⋮⋮"
            textSize = 18f
            setTextColor(0xFFBBBBBB.toInt())
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val s = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        scroll.addView(s)
        val close = TextView(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(0xFFBBBBBB.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { dismissed = true; hide() }
        }
        row.addView(handle)
        row.addView(scroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(close)

        // 展开面板：上面一排筛选标签，下面是可上下滑动的网格
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val tabScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val t = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        tabScroll.addView(t)
        val g = GridLayout(this)
        val gs = ScrollView(this).apply { addView(g) }
        p.addView(tabScroll)
        p.addView(gs, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (resources.displayMetrics.heightPixels * 0.38).toInt(),
        ))
        // 长按时显示的大图预览（动图会播放）
        val pv = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(6), 0, dp(6))
        }
        val pImg = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { menuFor?.let { tapAction(it, false) } }
        }
        val pTxt = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFBBBBBB.toInt())
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(12), dp(4), dp(12), 0)
        }
        pv.addView(pImg, LinearLayout.LayoutParams(dp(PREVIEW_DP), dp(PREVIEW_DP)))
        pv.addView(pTxt)
        r.addView(pv)
        r.addView(row)
        r.addView(p)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = store.prefs.getInt("y", (resources.displayMetrics.heightPixels * 0.30).toInt())
            horizontalMargin = 0.02f
        }

        // 按住左边的 ⋮⋮ 上下拖动，位置会记住
        var downY = 0f
        var startY = 0
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; startY = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    lp.y = (startY + (e.rawY - downY)).toInt().coerceAtLeast(0)
                    wm.updateViewLayout(r, lp)
                }
                MotionEvent.ACTION_UP -> store.prefs.edit().putInt("y", lp.y).apply()
            }
            true
        }

        wm.addView(r, lp)
        root = r
        strip = s
        panel = p
        tabs = t
        grid = g
        gridScroll = gs
        previewBox = pv
        previewImage = pImg
        previewText = pTxt
    }

    private fun tapAction(e: Emote, inGrid: Boolean) {
        if (store.tapShares) {
            use(e)
            hide()
            Sender.shareTo(this, e, currentPkg)
        } else {
            Sender.copy(this, e)
            use(e)
            Toast.makeText(this, "已复制「${e.name}」，在输入框长按粘贴", Toast.LENGTH_SHORT).show()
            if (inGrid) setExpanded(false)
            if (menuFor != null) { menuFor = null; renderStrip() }
        }
    }

    private fun tile(e: Emote, inGrid: Boolean): View =
        Tiles.make(this, e, size(), store.isFavorite(e.name),
            onClick = { tapAction(e, inGrid) },
            onLongClick = { menuFor = e; confirmDelete = false; renderStrip() })

    private fun use(e: Emote) {
        val text = lastText
        worker.execute {
            val keys = PackStore.load(this)?.keysOf(text) ?: emptyList()
            store.recordUse(e.name, keys)
        }
    }

    private fun show(list: List<Emote>) {
        if (list.isEmpty()) { hide(); return }
        ensureOverlay()
        results = list
        menuFor = null
        renderStrip()
        if (expanded) renderPanel()
        root?.visibility = View.VISIBLE
    }

    /** 上面一排：普通状态显示推荐 +「更多」；长按某张后显示它的操作菜单 */
    private fun renderStrip() {
        val s = strip ?: return
        s.removeAllViews()
        val size = size()
        val m = menuFor
        if (m == null) {
            confirmDelete = false
            previewImage?.let { Preview.stop(it) }
            previewBox?.visibility = View.GONE
        }
        if (m != null) {
            previewBox?.visibility = View.VISIBLE
            previewText?.text = m.name + "  ·  " + m.tags.take(8).joinToString(" ")
            fun action(label: String, f: () -> Unit) =
                s.addView(chip(label, false) { menuFor = null; f() },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        .apply { setMargins(dp(3), 0, dp(3), 0) })
            if (!confirmDelete) previewImage?.let { Preview.show(this, m, dp(PREVIEW_DP), it) }
            action("↗ 发到当前App") { use(m); hide(); Sender.shareTo(this, m, currentPkg) }
            action("⋯ 系统分享") { use(m); hide(); Sender.share(this, m) }
            action(if (store.isFavorite(m.name)) "☆ 取消收藏" else "⭐ 收藏") {
                val on = store.toggleFavorite(m.name)
                Toast.makeText(this, if (on) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
                renderStrip(); if (expanded) renderPanel()
            }
            action("✎ 改关键词") {
                hide()
                startActivity(Intent(this, EditActivity::class.java)
                    .putExtra("name", m.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            s.addView(chip(if (confirmDelete) "确认删除？" else "🗑 删除", confirmDelete) {
                if (!confirmDelete) {
                    confirmDelete = true
                    renderStrip()
                } else {
                    confirmDelete = false
                    menuFor = null
                    results = results.filter { it.name != m.name }
                    worker.execute { PackStore.remove(this, m.name) }
                    Toast.makeText(this, "已删除「${m.name}」", Toast.LENGTH_SHORT).show()
                    if (results.isEmpty()) hide() else { renderStrip(); if (expanded) renderPanel() }
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(dp(3), 0, dp(3), 0) })
            action("返回") { renderStrip() }
            return
        }
        val rowCount = store.rowCount
        for (e in results.take(rowCount)) {
            s.addView(tile(e, false), LinearLayout.LayoutParams(size, size).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val more = TextView(this).apply {
            text = if (expanded) "收起\n▲" else "更多\n${results.size}"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply {
                cornerRadius = size / 8f
                setColor(0x33FFFFFF)
            }
            setOnClickListener { setExpanded(!expanded) }
        }
        s.addView(more, LinearLayout.LayoutParams(size, size).apply { setMargins(dp(3), 0, dp(3), 0) })
    }

    private fun setExpanded(on: Boolean) {
        expanded = on
        if (on) tab = TAB_ALL
        panel?.visibility = if (on) View.VISIBLE else View.GONE
        renderStrip()
        if (on) renderPanel()
    }

    /** 展开面板：筛选标签 + 网格 */
    private fun renderPanel() {
        val t = tabs ?: return
        val g = grid ?: return
        val engine = PackStore.load(this)

        // 标签：全部 / 收藏 / 最近 / 结果里出现最多的几个角色
        t.removeAllViews()
        val chars = results.map { it.folder }
            .filter { it != "未分类" && !it.startsWith("待确认") }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(12).map { it.key }
        for (name in listOf(TAB_ALL, TAB_FAV, TAB_RECENT) + chars) {
            val label = if (name in chars) name.split(' ').first() else name
            t.addView(chip(label, name == tab) { tab = name; renderPanel(); gridScroll?.scrollTo(0, 0) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { setMargins(dp(3), 0, dp(3), 0) })
        }

        val list: List<Emote> = when (tab) {
            TAB_ALL -> results.drop(store.rowCount)
            TAB_FAV -> store.favorites().mapNotNull { engine?.findByName(it) }
            TAB_RECENT -> store.recent().mapNotNull { engine?.findByName(it) }
            else -> {
                // 这个角色：先放和当前输入相关的，再放它的其他表情
                val related = results.filter { it.folder == tab }
                (related + (engine?.emotesOfFolder(tab) ?: emptyList())).distinctBy { it.name }
            }
        }

        g.removeAllViews()
        val size = size()
        val cell = size + dp(6)
        val width = (resources.displayMetrics.widthPixels * 0.96f).toInt() - dp(8)
        g.columnCount = maxOf(1, width / cell)
        if (list.isEmpty()) {
            g.addView(TextView(this).apply {
                text = when (tab) { TAB_FAV -> "还没有收藏。长按表情 → ⭐ 收藏"; TAB_RECENT -> "还没有用过的表情"; else -> "没有更多了" }
                setTextColor(0xFFAAAAAA.toInt())
                setPadding(dp(12), dp(12), dp(12), dp(12))
            })
            return
        }
        for (e in list.take(GRID_LIMIT)) {
            g.addView(tile(e, true), GridLayout.LayoutParams().apply {
                this.width = size
                height = size
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
    }

    private fun hide() {
        pending?.let { main.removeCallbacks(it) }
        expanded = false
        menuFor = null
        previewImage?.let { Preview.stop(it) }
        previewBox?.visibility = View.GONE
        panel?.visibility = View.GONE
        root?.visibility = View.GONE
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        worker.shutdown()
        super.onDestroy()
    }
}
