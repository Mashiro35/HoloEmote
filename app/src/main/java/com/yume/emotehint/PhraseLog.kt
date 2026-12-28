package com.yume.emotehint

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 记录「我发出去的话」，用来整理自己的常用语。
 * - 默认关闭，在设置里打开才记录；只保存在本机 files/phrases.json
 * - 只在允许弹出推荐的 App 里记录，密码框不记录
 * - 网址、长串数字（电话、验证码、账号）不记录
 */
object PhraseLog {
    private const val FILE = "phrases.json"
    private const val MAX_ENTRIES = 5000
    private val lock = Any()
    @Volatile private var cache: JSONObject? = null

    private val urlRe = Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE)
    private val digitsRe = Regex("\\d{6,}")
    private val mentionRe = Regex("@\\S+")
    private val splitRe = Regex("[\\s，。！？、；：,.!?;:~～…（）()\\[\\]【】「」『』\"“”]+")

    private fun file(ctx: Context) = File(ctx.filesDir, FILE)

    private fun load(ctx: Context): JSONObject = cache ?: synchronized(lock) {
        cache ?: (try { JSONObject(file(ctx).readText()) } catch (e: Exception) { JSONObject() }).also { cache = it }
    }

    private fun save(ctx: Context, j: JSONObject) {
        try { file(ctx).writeText(j.toString()) } catch (_: Exception) {}
    }

    /** 一句话发出去时调用 */
    fun record(ctx: Context, raw: String) {
        var t = raw.trim()
        if (t.length < 2 || t.length > 120) return
        if (urlRe.containsMatchIn(t) || digitsRe.containsMatchIn(t)) return
        t = mentionRe.replace(t, "").trim()
        if (t.length < 2) return
        val items = LinkedHashSet<String>()
        if (t.length <= 40) items.add(t)                     // 整句
        for (seg in t.split(splitRe)) {                       // 按标点拆开的小段
            val s = seg.trim()
            if (s.length in 1..20 && s != t) items.add(s)
        }
        if (items.isEmpty()) return
        synchronized(lock) {
            val j = load(ctx)
            for (s in items) j.put(s, j.optInt(s, 0) + 1)
            if (j.length() > MAX_ENTRIES) trim(j)
            save(ctx, j)
        }
    }

    /** 太多时，去掉只出现过一次的 */
    private fun trim(j: JSONObject) {
        val keys = j.keys().asSequence().toList()
        for (k in keys) if (j.optInt(k) <= 1) j.remove(k)
    }

    fun count(ctx: Context): Int = load(ctx).length()

    fun clear(ctx: Context) = synchronized(lock) {
        cache = JSONObject()
        file(ctx).delete()
    }

    /** 导出成 CSV（次数从高到低），返回文件 */
    fun exportCsv(ctx: Context): File {
        val j = load(ctx)
        val list = j.keys().asSequence().map { it to j.optInt(it) }.sortedByDescending { it.second }.toList()
        val dir = File(PackStore.dir(ctx), "export").apply { mkdirs() }
        val f = File(dir, "我的常用语.csv")
        val sb = StringBuilder("\uFEFF常用语,次数\n")
        for ((s, n) in list) sb.append('"').append(s.replace("\"", "\"\"")).append("\",").append(n).append('\n')
        f.writeText(sb.toString())
        return f
    }
}
