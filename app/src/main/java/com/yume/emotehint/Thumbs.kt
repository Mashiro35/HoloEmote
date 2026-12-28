package com.yume.emotehint

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.util.concurrent.Executors

/**
 * 缩略图加载：优先用电脑上预先生成的 thumbs/<id>.png（已挑好非空白的一帧）；
 * 没有的话再直接解码原图。带内存缓存。
 */
object Thumbs {
    private val cache = LruCache<String, Bitmap>(400)
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(ctx: Context, e: Emote, sizePx: Int, done: (Bitmap?) -> Unit) {
        cache.get(e.file)?.let { done(it); return }
        val dir = PackStore.dir(ctx)
        pool.execute {
            val thumb = File(dir, "thumbs/${e.id}.png")
            val usePre = !e.file.startsWith("user/") && thumb.exists()
            val bmp = (if (usePre) decode(thumb, sizePx) else null) ?: decode(PackStore.fileOf(ctx, e.file), sizePx)
            if (bmp != null) cache.put(e.file, bmp)
            main.post { done(bmp) }
        }
    }

    private fun decode(f: File, size: Int): Bitmap? {
        if (!f.exists()) return null
        // ImageDecoder 支持的格式最多（GIF/WebP/HEIF/AVIF 等），失败再用 BitmapFactory
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1f, size.toFloat() / maxOf(w, h))
                decoder.setTargetSize(maxOf(1, (w * scale).toInt()), maxOf(1, (h * scale).toInt()))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (t: Throwable) {
            // 继续用下面的方法
        }
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= size && bounds.outHeight / (sample * 2) >= size) sample *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (t: Throwable) {
            null
        }
    }
}
