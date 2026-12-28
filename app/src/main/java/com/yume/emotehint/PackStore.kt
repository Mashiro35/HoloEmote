package com.yume.emotehint

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.zip.ZipInputStream

/** 数据包存在 App 自己的私有目录里：/data/data/com.yume.emotehint/files/pack */
object PackStore {
    @Volatile
    private var engine: MatchEngine? = null

    fun dir(ctx: Context) = File(ctx.filesDir, "pack")

    /** 表情文件的实际位置：自己添加的在 files/user/，数据包里的在 files/pack/ */
    fun fileOf(ctx: Context, rel: String): File =
        if (rel.startsWith("user/")) File(ctx.filesDir, rel) else File(dir(ctx), rel)

    fun load(ctx: Context): MatchEngine? {
        engine?.let { return it }
        synchronized(this) {
            engine?.let { return it }
            val d = dir(ctx)
            val f = File(d, "emotes.tsv")
            val user = UserEmotes.list(ctx)
            if (!f.exists() && user.isEmpty()) return null
            val store = Store(ctx)
            val fixes = store.overrides()   // 在手机上改过的关键词优先
            val hidden = store.hidden()     // 在手机上删除（隐藏）的表情
            val packed = if (!f.exists()) emptyList() else f.readLines().drop(1).mapNotNull { line ->
                val p = line.split('\t')
                if (p.size < 5 || p[1] in hidden) null
                else {
                    val fix = fixes[p[1]]
                    Emote(
                        p[0].toInt(), p[1],
                        fix?.first?.takeIf { it.isNotBlank() } ?: p[2],
                        fix?.second ?: p[3].split(' ').filter { it.isNotBlank() },
                        p[4],
                    )
                }
            }
            fun lines(name: String): Sequence<String> {
                val file = File(d, name)
                return if (file.exists()) file.readLines().asSequence() else emptySequence()
            }
            val e = MatchEngine(packed + user, lines("pinyin.txt"), lines("synonyms.txt"), lines("aliases.tsv"))
            engine = e
            return e
        }
    }

    fun reset() {
        engine = null
    }

    /** 删除一张表情：自己添加的直接删文件；数据包里的隐藏起来（可在主界面恢复） */
    fun remove(ctx: Context, name: String) {
        if (UserEmotes.isUser(name)) UserEmotes.delete(ctx, name) else Store(ctx).hide(name)
        reload(ctx)
    }

    /** 改了关键词之后，在后台重建索引 */
    fun reload(ctx: Context) {
        reset()
        load(ctx)
    }

    /** 从用户选的 zip 解压数据包，返回表情数量 */
    fun importZip(ctx: Context, uri: Uri, progress: (String) -> Unit): Int {
        val target = dir(ctx)
        val tmp = File(ctx.filesDir, "pack_tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val root = tmp.canonicalPath + File.separator
        var count = 0
        ctx.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "打不开这个文件" }
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = File(tmp, entry.name)
                    if (!out.canonicalPath.startsWith(root)) continue  // 防止路径穿越
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                        count++
                        if (count % 200 == 0) progress("正在解压：$count 个文件")
                    }
                }
            }
        }
        require(File(tmp, "emotes.tsv").exists()) { "这不是表情数据包（缺少 emotes.tsv）" }
        reset()
        target.deleteRecursively()
        if (!tmp.renameTo(target)) {
            tmp.copyRecursively(target, overwrite = true)
            tmp.deleteRecursively()
        }
        progress("正在建立索引……")
        return (load(ctx)?.emotes?.size ?: 0)
    }
}
