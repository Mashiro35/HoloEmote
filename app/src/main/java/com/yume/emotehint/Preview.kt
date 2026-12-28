package com.yume.emotehint

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import java.util.concurrent.Executors

/** 大图预览：GIF / 动态 WebP 会动起来播放，静态图直接显示 */
object Preview {
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun show(ctx: Context, e: Emote, maxPx: Int, iv: ImageView) {
        stop(iv)
        iv.tag = e.file
        pool.execute {
            val f = PackStore.fileOf(ctx, e.file)
            val d = try {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)) { dec, info, _ ->
                    val w = info.size.width
                    val h = info.size.height
                    val s = minOf(1f, maxPx.toFloat() / maxOf(w, h))
                    dec.setTargetSize(maxOf(1, (w * s).toInt()), maxOf(1, (h * s).toInt()))
                }
            } catch (t: Throwable) {
                null
            }
            main.post {
                if (iv.tag != e.file) return@post
                if (d != null) {
                    iv.setImageDrawable(d)
                    (d as? AnimatedImageDrawable)?.apply { repeatCount = AnimatedImageDrawable.REPEAT_INFINITE; start() }
                } else {
                    Thumbs.load(ctx, e, maxPx) { b -> if (iv.tag == e.file && b != null) iv.setImageBitmap(b) }
                }
            }
        }
    }

    fun stop(iv: ImageView) {
        (iv.drawable as? AnimatedImageDrawable)?.stop()
        iv.setImageDrawable(null)
        iv.tag = null
    }
}
