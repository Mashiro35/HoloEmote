package com.yume.emotehint

import kotlin.math.abs

/** 一个表情。file 是数据包里的相对路径，比如 img/12.png */
data class Emote(
    val id: Int,
    val name: String,
    val folder: String,
    val tags: List<String>,
    val file: String,
)

/**
 * 第一层联想：不用 AI 模型，纯查表。
 *  - 关键词完全命中（越长、越靠近句尾，分越高）
 *  - 同义词扩展（同义词.txt 里同一行的词互相联想）
 *  - 拼音同音（打错同音字也能命中，比如 苦 -> 哭）
 *  - 英文单词，以及拼错一个字母的容错
 *  - 提到角色名时，优先推荐该角色的表情
 * 这个类不依赖 Android，可以单独测试。
 */
class MatchEngine(
    val emotes: List<Emote>,
    pinyinLines: Sequence<String>,
    synonymLines: Sequence<String>,
    aliasLines: Sequence<String>,
) {
    private val py = HashMap<Char, String>(60000)
    private val index = HashMap<String, MutableList<Int>>()
    private val pyIndex = HashMap<String, MutableList<Int>>()
    private val syn = HashMap<String, List<String>>()
    private val alias = HashMap<String, String>()
    private val byFolder = HashMap<String, MutableList<Int>>()
    private val englishTerms = ArrayList<String>()
    private val englishWord = Regex("[a-z0-9]+")   // 英文、数字、拼音缩写（u1s1、666、233）

    init {
        for (line in pinyinLines) {
            if (line.length >= 3 && line[1] == '\t') py[line[0]] = line.substring(2).trim()
        }
        for (line in synonymLines) {
            if (line.startsWith("#")) continue
            val words = line.trim().split(Regex("\\s+")).map { norm(it) }.filter { it.isNotEmpty() }
            if (words.size < 2) continue
            for (w in words) syn[w] = ((syn[w] ?: emptyList()) + words).distinct()
        }
        for (line in aliasLines) {
            val parts = line.split('\t')
            if (parts.size < 2) continue
            for (a in parts[1].split(' ')) if (a.isNotBlank()) alias[a.lowercase()] = parts[0]
        }
        emotes.forEachIndexed { i, e ->
            byFolder.getOrPut(e.folder) { mutableListOf() }.add(i)
            val terms = HashSet<String>()
            e.tags.forEach { terms.add(it.lowercase()) }
            terms.add(e.name.lowercase())
            for (t in terms) {
                index.getOrPut(t) { mutableListOf() }.add(i)
                pinyinOf(t)?.let { p -> pyIndex.getOrPut(p) { mutableListOf() }.add(i) }
            }
        }
        index.keys.filterTo(englishTerms) { k -> k.length >= 4 && k.all { it in 'a'..'z' } }
    }

    /** 汉字和日文假名（平假名、片假名、长音符）都按「字」来匹配 */
    private fun isCjk(c: Char) = c.code in 0x3040..0x30FF || c.code in 0x3400..0x9FFF

    /** 全角英数（ｗｗｗ、ＯＫ）转半角，再转小写 */
    private fun norm(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) sb.append(if (c.code in 0xFF01..0xFF5E) (c.code - 0xFEE0).toChar() else c)
        return sb.toString().lowercase()
    }

    /** 全是汉字的词转成 "ku si le" 这样的拼音；含其他字符就返回 null */
    fun pinyinOf(s: String): String? {
        if (s.isEmpty() || !s.all { isCjk(it) }) return null
        val sb = StringBuilder()
        for (c in s) {
            val p = py[c] ?: return null
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(p)
        }
        return sb.toString()
    }

    private val byName = HashMap<String, Int>()

    /** 中英混写的梗（栓q、芭比q、v我50）和超过 6 个字的长梗，单独按整串匹配 */
    private val mixedKeys: List<String> by lazy {
        syn.keys.filter { k ->
            (k.any { isCjk(it) } && k.any { it in 'a'..'z' || it.isDigit() }) || (k.length > 6 && k.all { isCjk(it) })
        }
    }

    init {
        emotes.forEachIndexed { i, e -> byName[e.name.lowercase()] = i }
    }

    fun findByName(name: String): Emote? = byName[name.lowercase()]?.let { emotes[it] }

    fun emotesOfFolder(folder: String): List<Emote> = byFolder[folder]?.map { emotes[it] } ?: emptyList()

    /** 所有角色文件夹，表情多的在前 */
    fun folders(): List<String> = byFolder.entries.sortedByDescending { it.value.size }.map { it.key }

    /**
     * 打分。返回 表情下标 -> 分数。
     * charBoost：提到角色名时给该角色加的分（上下文里用小一点）
     */
    fun scoreMap(text: String, charBoost: Float = 2f): HashMap<Int, Float> {
        val q = norm(text.takeLast(24))
        val score = HashMap<Int, Float>()
        if (q.isBlank()) return score
        fun hit(list: List<Int>?, w: Float) {
            list?.forEach { score[it] = (score[it] ?: 0f) + w }
        }
        val charHits = LinkedHashSet<String>()
        val n = q.length

        // 先找出被「已知的多字词」盖住的位置：这些位置上的单字不再单独匹配
        // （打「牛福」不该推荐一头牛，打「马桶」不该推荐马和桶）
        val covered = BooleanArray(n)
        for (i in 0 until n) {
            if (!isCjk(q[i])) continue
            var j = i + 1
            while (j < n && j - i < 10 && isCjk(q[j])) {
                j++
                val sub = q.substring(i, j)
                if (syn.containsKey(sub) || index.containsKey(sub)) for (k in i until j) covered[k] = true
            }
        }

        // 中文：枚举输入里所有 1~6 个字的片段
        for (i in 0 until n) {
            if (!isCjk(q[i])) continue
            var j = i
            while (j < n && j - i < 10 && isCjk(q[j])) {
                j++
                val sub = q.substring(i, j)
                val len = sub.length
                if (len == 1 && covered[i]) continue
                val recent = if (j >= n - 4) 1.3f else 1f   // 刚打的字更重要
                val synGroup = syn[sub]
                if (len <= 6 && !(synGroup == null && sub in STOP)) {
                    // 单个字容易误伤（我、长、干……），除非它是情绪词（哭、笑、困……）
                    val exactW = if (len == 1 && synGroup == null) 1.2f else 2f + len
                    hit(index[sub], exactW * recent)
                }
                // 命中梗/同义词：越长越可信（"无所谓我会出手"这种整句梗分最高）
                synGroup?.forEach { s -> if (s != sub) hit(index[s], (1.5f + 0.8f * minOf(len, 6)) * recent) }
                alias[sub]?.let { charHits.add(it) }
                if (len <= 6) {
                    val pyW = if (len == 1) 0.3f else 0.5f + 0.5f * len
                    pinyinOf(sub)?.let { p -> hit(pyIndex[p], pyW * recent) }
                }
            }
        }

        // 中英混写的梗、长梗
        for (k in mixedKeys) {
            val at = q.lastIndexOf(k)
            if (at >= 0) {
                val recent = if (at + k.length >= n - 4) 1.3f else 1f
                syn[k]?.forEach { s -> hit(index[s], (s == k).let { if (it) 3f else 2f } * recent) }
            }
        }

        // 手机 emoji（😂😭👍……）：按同义词表联想
        for ((pos, e) in emojisOf(q)) {
            val recent = if (pos >= n - 4) 1.3f else 1f
            hit(index[e], 3f * recent)
            syn[e]?.forEach { s -> if (s != e) hit(index[s], 2f * recent) }
        }

        // 英文单词、拼音缩写、数字梗
        for (m in englishWord.findAll(q)) {
            val w = m.value
            if (!useful(w)) continue
            val recent = if (m.range.last >= n - 3) 1.3f else 1f
            hit(index[w], 3f * recent)
            syn[w]?.forEach { s -> if (s != w) hit(index[s], 1.5f * recent) }
            alias[w]?.let { charHits.add(it) }
            if (w.length >= 4 && w.all { it in 'a'..'z' }) {
                for (t in englishTerms) {
                    if (t != w && abs(t.length - w.length) <= 1 && editDistanceAtMost1(t, w)) {
                        hit(index[t], 1f * recent)
                    }
                }
            }
        }

        // 提到了角色：该角色的表情都加分；同时命中其他词的再多加一些
        for (f in charHits) {
            val list = byFolder[f] ?: continue
            for (i in list) score[i] = (score[i]?.let { it + charBoost * 1.25f } ?: 0f) + charBoost
        }
        return score
    }

    /** 从一句话里取出"有意义的词"（命中了关键词、同义词或角色名的），用来记住你的选择 */
    fun keysOf(text: String): List<String> {
        val q = norm(text.takeLast(24))
        val keys = LinkedHashSet<String>()
        val n = q.length
        for (i in 0 until n) {
            if (!isCjk(q[i])) continue
            var j = i
            while (j < n && j - i < 10 && isCjk(q[j])) {
                j++
                val sub = q.substring(i, j)
                if (sub.length >= 2 && sub !in STOP && (index.containsKey(sub) || syn.containsKey(sub) || alias.containsKey(sub))) keys.add(sub)
                if (sub.length == 1 && syn.containsKey(sub)) keys.add(sub)
            }
        }
        for (m in englishWord.findAll(q)) if (m.value.length >= 3 && useful(m.value)) keys.add(m.value)
        for ((_, e) in emojisOf(q)) if (syn.containsKey(e) || index.containsKey(e)) keys.add(e)
        for (k in mixedKeys) if (q.contains(k)) keys.add(k)
        return keys.toList()
    }

    /** 纯数字只有在同义词表里时才算（666、233），其他至少两个字符 */
    private fun useful(w: String): Boolean =
        if (w.all { it.isDigit() }) syn.containsKey(w) || index.containsKey(w) else w.length >= 2

    /** 找出文字里的 emoji（去掉变体选择符 FE0F），返回 (位置, emoji) */
    private fun emojisOf(q: String): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        var i = 0
        while (i < q.length) {
            val cp = q.codePointAt(i)
            val len = Character.charCount(cp)
            val isEmoji = cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp == 0x2753 || cp == 0x2764
            if (isEmoji && cp != 0xFE0F) out.add(i to String(Character.toChars(cp)))
            i += len
        }
        return out
    }

    /**
     * 查询。
     * usage(名字)：用过几次；personal(名字)：根据你以前的选择额外加的分；
     * context：屏幕上对方最后一句话（分数打折）。
     */
    fun query(
        text: String,
        usage: (String) -> Int = { 0 },
        limit: Int = 8,
        personal: Map<String, Float> = emptyMap(),
        context: String = "",
    ): List<Emote> {
        val score = scoreMap(text)
        if (context.isNotBlank()) {
            for ((i, v) in scoreMap(context, charBoost = 0.8f)) score[i] = (score[i] ?: 0f) + v * 0.35f
        }
        for ((name, v) in personal) {
            val i = byName[name.lowercase()] ?: continue
            score[i] = (score[i] ?: 0f) + v
        }
        if (score.isEmpty()) return emptyList()
        return score.entries
            .map { it.key to it.value + minOf(usage(emotes[it.key].name), 5) * 0.3f }
            .sortedByDescending { it.second }
            .take(limit)
            .map { emotes[it.first] }
    }
}

/** 常见虚词：单独出现时不当作关键词（否则"这个""今天"会把同名表情顶上来） */
private val STOP = setOf(
    "我", "你", "他", "她", "它", "是", "的", "了", "在", "有", "也", "都", "就", "还", "很", "真",
    "吗", "呢", "吧", "啊", "哦", "这", "那", "这个", "那个", "一个", "今天", "明天", "昨天", "现在",
    "我们", "你们", "他们", "自己", "就是", "还是", "但是", "因为", "所以", "然后", "感觉", "觉得",
)

/** 两个字符串是否最多差一个字母（增、删、改） */
fun editDistanceAtMost1(a: String, b: String): Boolean {
    if (a == b) return true
    val la = a.length
    val lb = b.length
    if (abs(la - lb) > 1) return false
    var i = 0
    var j = 0
    var edits = 0
    while (i < la && j < lb) {
        if (a[i] == b[j]) { i++; j++; continue }
        edits++
        if (edits > 1) return false
        when {
            la > lb -> i++
            la < lb -> j++
            else -> { i++; j++ }
        }
    }
    return edits + (la - i) + (lb - j) <= 1
}
