package com.yume.emotehint

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * 在手机上自己添加的表情。单独存在 files/user/ 里，
 * 重新导入数据包不会被删掉。
 */
object UserEmotes {
    const val DEFAULT_FOLDER = "我的表情"
    private const val PREFIX = "my_"

    fun dir(ctx: Context) = File(ctx.filesDir, "user").apply { mkdirs() }
    private fun listFile(ctx: Context) = File(dir(ctx), "emotes.tsv")

    fun isUser(name: String) = name.startsWith(PREFIX)

    fun list(ctx: Context): List<Emote> {
        val f = listFile(ctx)
        if (!f.exists()) return emptyList()
        return f.readLines().mapIndexedNotNull { i, line ->
            val p = line.split('\t')
            if (p.size < 4) null
            else Emote(1_000_000 + i, p[0], p[1], p[2].split(' ').filter { it.isNotBlank() }, p[3])
        }
    }

    private fun save(ctx: Context, list: List<Emote>) {
        listFile(ctx).writeText(list.joinToString("") { e ->
            e.name + "\t" + e.folder + "\t" + e.tags.joinToString(" ") + "\t" + e.file + "\n"
        })
    }

    /** 把一张图片复制进来，返回新表情 */
    fun add(ctx: Context, uri: Uri, folder: String, tags: List<String>): Emote {
        val cr = ctx.contentResolver
        val ext = extOf(ctx, uri)
        val name = PREFIX + System.currentTimeMillis().toString(36) + (0..999).random()
        val rel = "user/$name$ext"
        cr.openInputStream(uri).use { input ->
            requireNotNull(input) { "打不开这张图片" }
            File(ctx.filesDir, rel).outputStream().use { input.copyTo(it) }
        }
        val list = list(ctx).toMutableList()
        val e = Emote(1_000_000 + list.size, name, folder.ifBlank { DEFAULT_FOLDER }, tags, rel)
        list.add(e)
        save(ctx, list)
        return e
    }

    fun update(ctx: Context, name: String, folder: String, tags: List<String>) {
        save(ctx, list(ctx).map { if (it.name == name) it.copy(folder = folder.ifBlank { DEFAULT_FOLDER }, tags = tags) else it })
    }

    fun delete(ctx: Context, name: String) {
        val list = list(ctx)
        list.find { it.name == name }?.let { File(ctx.filesDir, it.file).delete() }
        save(ctx, list.filter { it.name != name })
    }

    private fun extOf(ctx: Context, uri: Uri): String {
        when (ctx.contentResolver.getType(uri)?.lowercase()) {
            "image/gif" -> return ".gif"
            "image/png" -> return ".png"
            "image/jpeg", "image/jpg" -> return ".jpg"
            "image/webp" -> return ".webp"
            "image/avif" -> return ".avif"
            "image/heic", "image/heif" -> return ".heic"
        }
        val display = runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: ""
        val ext = display.substringAfterLast('.', "").lowercase()
        return if (ext in setOf("gif", "png", "jpg", "jpeg", "webp", "avif", "heic")) ".$ext" else ".png"
    }
}
