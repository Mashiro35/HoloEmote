package com.yume.emotehint

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** 改一张表情的角色和关键词。改动存在手机上，也可以在主界面导出给电脑。 */
class EditActivity : Activity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra("name") ?: run { finish(); return }
        val store = Store(this)
        title = "修改关键词"
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        setContentView(col)
        Thread {
            val e = PackStore.load(this)?.findByName(name)
            runOnUiThread {
                if (e == null) { Toast.makeText(this, "找不到这个表情", Toast.LENGTH_SHORT).show(); finish(); return@runOnUiThread }
                val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                col.addView(iv, LinearLayout.LayoutParams(dp(180), dp(180)))
                Preview.show(this, e, dp(180), iv)   // 动图会播放
                col.addView(TextView(this).apply { text = "原名：${e.name}"; setPadding(0, dp(12), 0, dp(8)) })
                col.addView(TextView(this).apply { text = "角色（文件夹名，不改就留着）" })
                val folder = EditText(this).apply { setText(e.folder) }
                col.addView(folder)
                col.addView(TextView(this).apply { text = "中文关键词（空格分隔）"; setPadding(0, dp(12), 0, 0) })
                val tags = EditText(this).apply { setText(e.tags.joinToString(" ")); minLines = 3 }
                col.addView(tags)
                col.addView(Button(this).apply {
                    text = "保存"
                    setOnClickListener {
                        val f = folder.text.toString().trim()
                        val t = tags.text.toString().split(Regex("\\s+")).filter { it.isNotBlank() }
                        if (UserEmotes.isUser(e.name)) UserEmotes.update(this@EditActivity, e.name, f, t)
                        else store.saveOverride(e.name, f, t)
                        Thread { PackStore.reload(this@EditActivity) }.start()
                        Toast.makeText(this@EditActivity, "已保存，几秒后生效", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                })
                col.addView(Button(this).apply {
                    text = if (UserEmotes.isUser(e.name)) "删除这张" else "删除这张（可以在主界面恢复）"
                    var armed = false
                    setOnClickListener {
                        if (!armed) { armed = true; text = "再点一次确认删除"; return@setOnClickListener }
                        Thread { PackStore.remove(this@EditActivity, e.name) }.start()
                        Toast.makeText(this@EditActivity, "已删除", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                })
            }
        }.start()
    }
}
