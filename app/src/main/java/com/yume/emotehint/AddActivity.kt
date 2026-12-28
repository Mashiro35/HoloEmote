package com.yume.emotehint

import android.app.Activity
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * 添加自己的图片 / GIF。两种进来的方式：
 *  1. 在本 App 主界面点「添加图片/GIF」选图；
 *  2. 在相册、微信、QQ 等任何 App 里对图片点「分享」→「表情联想」。
 */
class AddActivity : Activity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    private fun incomingUris(): List<Uri> {
        val i = intent
        val out = ArrayList<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> (i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))?.let { out.add(it) }
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { out.addAll(it) }
        }
        i.clipData?.let { c -> for (k in 0 until c.itemCount) c.getItemAt(k).uri?.let { if (it !in out) out.add(it) } }
        return out
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "添加表情"
        val uris = incomingUris()
        if (uris.isEmpty()) {
            Toast.makeText(this, "没有收到图片", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        col.addView(TextView(this).apply { text = "共 ${uris.size} 张"; textSize = 15f })

        // 预览
        val previews = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(HorizontalScrollView(this).apply { addView(previews) })
        val size = dp(96)
        for (u in uris) {
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            previews.addView(iv, LinearLayout.LayoutParams(size, size).apply { setMargins(dp(3), dp(8), dp(3), dp(8)) })
            Thread {
                val bmp = runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
                        val s = minOf(1f, size.toFloat() / maxOf(info.size.width, info.size.height))
                        d.setTargetSize(maxOf(1, (info.size.width * s).toInt()), maxOf(1, (info.size.height * s).toInt()))
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                }.getOrNull()
                runOnUiThread { if (bmp != null) iv.setImageBitmap(bmp) }
            }.start()
        }

        col.addView(TextView(this).apply { text = "放到哪个角色（可以直接输入新名字）"; setPadding(0, dp(12), 0, 0) })
        val folder = AutoCompleteTextView(this).apply {
            setText(UserEmotes.DEFAULT_FOLDER)
            threshold = 1
        }
        col.addView(folder)
        Thread {
            val folders = PackStore.load(this)?.folders() ?: emptyList()
            val all = (listOf(UserEmotes.DEFAULT_FOLDER) + folders).distinct()
            runOnUiThread {
                folder.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, all))
            }
        }.start()

        col.addView(TextView(this).apply { text = "关键词（空格分隔，比如：哭 难过 破防）"; setPadding(0, dp(12), 0, 0) })
        val tags = EditText(this).apply { minLines = 2 }
        col.addView(tags)
        if (uris.size > 1) {
            col.addView(TextView(this).apply {
                text = "这些关键词会用在全部 ${uris.size} 张上，之后可以长按单张再改。"
                textSize = 12f
            })
        }

        val save = Button(this).apply { text = "保存" }
        col.addView(save)
        save.setOnClickListener {
            val tagList = tags.text.toString().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tagList.isEmpty()) {
                Toast.makeText(this, "至少写一个关键词，不然打字时联想不到它", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            save.isEnabled = false
            save.text = "正在保存……"
            val f = folder.text.toString().trim()
            Thread {
                var ok = 0
                var fail = 0
                for (u in uris) {
                    try { UserEmotes.add(this, u, f, tagList); ok++ } catch (t: Throwable) { fail++ }
                }
                PackStore.reload(this)
                runOnUiThread {
                    Toast.makeText(this, "已添加 $ok 张" + (if (fail > 0) "，$fail 张失败" else ""), Toast.LENGTH_LONG).show()
                    finish()
                }
            }.start()
        }
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
