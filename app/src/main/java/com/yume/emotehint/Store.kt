package com.yume.emotehint

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.File

/**
 * 设置和个人数据（都只存在手机本地）：
 *  - 设置：一排几个、缩略图大小、弹出延迟、点击动作、只在哪些 App 启用、是否读上下文
 *  - 收藏、最近使用、使用次数（按表情名字记，重新导入数据包也不会丢）
 *  - 学习：你打了什么词之后选了哪张表情
 *  - 关键词修改：在手机上改过的关键词
 */
class Store(ctx: Context) {
    private val app = ctx.applicationContext
    val prefs: SharedPreferences = app.getSharedPreferences("emote", Context.MODE_PRIVATE)

    // ---------- 设置 ----------
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", true)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()
    var rowCount: Int
        get() = prefs.getInt("rowCount", 8)
        set(v) = prefs.edit().putInt("rowCount", v).apply()
    var thumbDp: Int
        get() = prefs.getInt("thumbDp", 64)
        set(v) = prefs.edit().putInt("thumbDp", v).apply()
    var delayMs: Int
        get() = prefs.getInt("delayMs", 250)
        set(v) = prefs.edit().putInt("delayMs", v).apply()
    /** 点击表情：true = 直接分享给当前 App；false = 复制到剪贴板 */
    var tapShares: Boolean
        get() = prefs.getBoolean("tapShares", false)
        set(v) = prefs.edit().putBoolean("tapShares", v).apply()
    var showOnFocus: Boolean
        get() = prefs.getBoolean("showOnFocus", true)
        set(v) = prefs.edit().putBoolean("showOnFocus", v).apply()
    var useContext: Boolean
        get() = prefs.getBoolean("useContext", false)
        set(v) = prefs.edit().putBoolean("useContext", v).apply()
    /** 记录我发出去的话（整理常用语用，只存在本机） */
    var logPhrases: Boolean
        get() = prefs.getBoolean("logPhrases", false)
        set(v) = prefs.edit().putBoolean("logPhrases", v).apply()
    var onlySelectedApps: Boolean
        get() = prefs.getBoolean("onlySelectedApps", false)
        set(v) = prefs.edit().putBoolean("onlySelectedApps", v).apply()
    var selectedApps: Set<String>
        get() = prefs.getStringSet("apps", DEFAULT_APPS.keys) ?: DEFAULT_APPS.keys
        set(v) = prefs.edit().putStringSet("apps", HashSet(v)).apply()

    fun appAllowed(pkg: String) = !onlySelectedApps || pkg in selectedApps

    // ---------- 收藏 / 最近 / 次数 ----------
    fun favorites(): List<String> =
        prefs.getString("favs", "")!!.split('\n').filter { it.isNotBlank() }

    fun isFavorite(name: String) = name in favorites()

    fun toggleFavorite(name: String): Boolean {
        val list = favorites().toMutableList()
        val now = if (list.remove(name)) false else { list.add(0, name); true }
        prefs.edit().putString("favs", list.joinToString("\n")).apply()
        return now
    }

    fun recent(): List<String> =
        prefs.getString("recent", "")!!.split('\n').filter { it.isNotBlank() }

    fun usage(name: String) = prefs.getInt("u_$name", 0)

    /** 用了一张表情：记次数、记最近、记住这句话里的词和这张表情的关系 */
    fun recordUse(name: String, keys: List<String>) {
        val r = recent().toMutableList()
        r.remove(name)
        r.add(0, name)
        prefs.edit()
            .putInt("u_$name", usage(name) + 1)
            .putString("recent", r.take(40).joinToString("\n"))
            .apply()
        if (keys.isNotEmpty()) {
            synchronized(learnLock) {
                val j = learnJson()
                for (k in keys.take(6)) {
                    val m = j.optJSONObject(k) ?: JSONObject().also { j.put(k, it) }
                    m.put(name, m.optInt(name, 0) + 1)
                }
                learnFile().writeText(j.toString())
            }
        }
    }

    /** 根据这句话里的词，算出你以前选过的表情该加多少分 */
    fun personalBoost(keys: List<String>): Map<String, Float> {
        if (keys.isEmpty()) return emptyMap()
        val out = HashMap<String, Float>()
        synchronized(learnLock) {
            val j = learnJson()
            for (k in keys) {
                val m = j.optJSONObject(k) ?: continue
                val w = if (k.length >= 2) 4f else 2.5f
                for (name in m.keys()) out[name] = (out[name] ?: 0f) + w * (1 + minOf(m.optInt(name), 3))
            }
        }
        return out
    }

    fun clearLearning() = synchronized(learnLock) { learnFile().delete(); cachedLearn = null }

    private fun learnFile() = File(app.filesDir, "learn.json")
    private fun learnJson(): JSONObject {
        cachedLearn?.let { return it }
        val f = learnFile()
        val j = if (f.exists()) runCatching { JSONObject(f.readText()) }.getOrElse { JSONObject() } else JSONObject()
        cachedLearn = j
        return j
    }

    // ---------- 删除（数据包里的表情只是隐藏，可以恢复） ----------
    fun hidden(): Set<String> =
        prefs.getString("hidden", "")!!.split('\n').filter { it.isNotBlank() }.toSet()

    fun hide(name: String) {
        prefs.edit().putString("hidden", (hidden() + name).joinToString("\n")).apply()
        val fav = favorites().filter { it != name }
        val rec = recent().filter { it != name }
        prefs.edit().putString("favs", fav.joinToString("\n")).putString("recent", rec.joinToString("\n")).apply()
    }

    fun restoreAllHidden() = prefs.edit().remove("hidden").apply()

    // ---------- 关键词修改 ----------
    /** 名字 -> (角色文件夹, 关键词) */
    fun overrides(): Map<String, Pair<String, List<String>>> {
        val f = File(app.filesDir, "overrides.tsv")
        if (!f.exists()) return emptyMap()
        return f.readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 3) null else p[0] to (p[1] to p[2].split(' ').filter { it.isNotBlank() })
        }.toMap()
    }

    fun saveOverride(name: String, folder: String, tags: List<String>) {
        val all = overrides().toMutableMap()
        all[name] = folder to tags
        File(app.filesDir, "overrides.tsv").writeText(
            all.entries.joinToString("\n") { (n, v) -> n + "\t" + v.first + "\t" + v.second.joinToString(" ") } + "\n"
        )
    }

    /** 导出成电脑上 build_emote_index 能读的格式 */
    fun exportOverridesCsv(): File {
        val dir = File(PackStore.dir(app), "export").apply { mkdirs() }
        val f = File(dir, "手动修正_手机.csv")
        val sb = StringBuilder("\uFEFF原名,角色（留空=自动识别）,中文关键词（空格分隔）\n")
        for ((n, v) in overrides()) {
            fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
            sb.append(q(n)).append(',').append(q(v.first)).append(',').append(q(v.second.joinToString(" "))).append('\n')
        }
        f.writeText(sb.toString())
        return f
    }

    companion object {
        private val learnLock = Any()
        @Volatile private var cachedLearn: JSONObject? = null

        val DEFAULT_APPS = linkedMapOf(
            "com.tencent.mm" to "微信",
            "com.tencent.mobileqq" to "QQ",
            "com.discord" to "Discord",
            "tv.danmaku.bili" to "哔哩哔哩",
            "org.telegram.messenger" to "Telegram",
            "com.sina.weibo" to "微博",
            "com.xingin.xhs" to "小红书",
        )
    }
}
