package com.yume.emotehint

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/** 一个表情格子：图片加载出来之前（或者加载失败时）显示表情名字，不会是一块空白 */
object Tiles {
    fun make(ctx: Context, e: Emote, sizePx: Int, favorite: Boolean, onClick: () -> Unit, onLongClick: () -> Unit): View {
        val frame = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = sizePx / 8f
                setColor(0x22FFFFFF)
            }
            setOnClickListener { onClick() }
            setOnLongClickListener { onLongClick(); true }
        }
        val label = TextView(ctx).apply {
            text = e.name
            textSize = 9f
            setTextColor(0xFFAAAAAA.toInt())
            gravity = Gravity.CENTER
            maxLines = 3
        }
        val iv = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            tag = e.file
        }
        frame.addView(label, FrameLayout.LayoutParams(sizePx, sizePx))
        frame.addView(iv, FrameLayout.LayoutParams(sizePx, sizePx))
        if (favorite) {
            frame.addView(TextView(ctx).apply { text = "⭐"; textSize = 9f },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END))
        }
        Thumbs.load(ctx, e, sizePx) { bmp ->
            if (iv.tag == e.file && bmp != null) {
                iv.setImageBitmap(bmp)
                label.visibility = View.GONE
            } else if (bmp == null) {
                label.text = e.name + "\n（图片读不出）"
            }
        }
        return frame
    }
}
