package com.yume.emotehint

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var a11yStatus: TextView
    private lateinit var results: LinearLayout
    private lateinit var store: Store
    private val pickZip = 42
    private val pickImages = 43

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        fun title(t: String) = col.addView(TextView(this).apply {
            text = t; textSize = 17f; setPadding(0, dp(18), 0, dp(6))
            paint.isFakeBoldText = true
        })
        fun note(t: String) = col.addView(TextView(this).apply { text = t; textSize = 14f; setLineSpacing(0f, 1.2f) })
        fun button(t: String, f: () -> Unit) = col.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        fun switch(t: String, get: Boolean, set: (Boolean) -> Unit) = col.addView(Switch(this).apply {
            text = t; isChecked = get; setPadding(0, dp(6), 0, dp(6))
            setOnCheckedChangeListener { _, on -> set(on) }
        })
        fun slider(label: String, min: Int, max: Int, value: Int, unit: String, set: (Int) -> Unit) {
            val tv = TextView(this).apply { text = "$label：$value$unit"; setPadding(0, dp(8), 0, 0) }
            col.addView(tv)
            col.addView(SeekBar(this).apply {
                this.max = max - min
                progress = value - min
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        tv.text = "$label：${p + min}$unit"; set(p + min)
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }

        title("1. 导入表情数据包")
        status = TextView(this).apply { textSize = 14f }
        col.addView(status)
        button("选择表情数据包（.zip）导入") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(i, pickZip)
        }

        button("添加自己的图片 / GIF") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(i, pickImages)
        }
        note("也可以在相册、微信、QQ 里对图片点「分享」→「表情联想」直接添加。自己添加的表情在「我的表情」里，重新导入数据包不会丢。")

        title("2. 开启无障碍服务")
        a11yStatus = TextView(this).apply { textSize = 14f }
        col.addView(a11yStatus)
        button("打开无障碍设置") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        note("在列表里找到「表情联想」并打开。如果提示受限设置不能开：去 设置 → 应用 → 表情联想 → 右上角 ⋮ → 允许受限制的设置，然后再回来开。")

        title("3. 荣耀手机防止被杀后台")
        note("设置 → 应用和服务 → 应用启动管理 → 表情联想：关闭自动管理，打开 允许自启动、允许关联启动、允许后台活动。")
        button("打开本应用的系统设置") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        title("4. 设置")
        switch("启用弹出推荐", store.enabled) { store.enabled = it }
        switch("点一下就直接发到当前 App（关掉 = 点一下复制，再长按粘贴）", store.tapShares) { store.tapShares = it }
        switch("点开空输入框时，显示收藏和最近用过的", store.showOnFocus) { store.showOnFocus = it }
        switch("参考对方最后一句话（读取屏幕上输入框上方的文字，只在本机使用）", store.useContext) { store.useContext = it }
        switch("记录我发出去的话，用来整理我的常用语（只存在本机，默认关闭）", store.logPhrases) { store.logPhrases = it }
        slider("一排显示几个", 3, 12, store.rowCount, " 个") { store.rowCount = it }
        slider("表情大小", 40, 96, store.thumbDp, " dp") { store.thumbDp = it }
        slider("打字停顿多久弹出", 100, 1000, store.delayMs, " 毫秒") { store.delayMs = it }

        switch("只在下面勾选的 App 里弹出", store.onlySelectedApps) { store.onlySelectedApps = it }
        val selected = store.selectedApps.toMutableSet()
        for ((pkg, label) in Store.DEFAULT_APPS) {
            col.addView(CheckBox(this).apply {
                text = label
                isChecked = pkg in selected
                setOnCheckedChangeListener { _, on ->
                    if (on) selected.add(pkg) else selected.remove(pkg)
                    store.selectedApps = selected
                }
            })
        }
        val other = EditText(this).apply {
            hint = "其他 App 的包名，多个用逗号分隔"
            setText(selected.filter { it !in Store.DEFAULT_APPS.keys }.joinToString(","))
        }
        col.addView(other)
        button("保存其他包名") {
            val extra = other.text.toString().split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
            selected.removeAll { it !in Store.DEFAULT_APPS.keys }
            selected.addAll(extra)
            store.selectedApps = selected
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
        }

        title("5. 使用方法")
        note("在输入框打字，停顿一下就会弹出推荐栏。\n" +
            "· 点一下：复制（或直接发出，看上面的设置）。\n" +
            "· 长按：大图预览 + 菜单 —— 发到当前 App / 系统分享 / 收藏 / 改关键词 / 删除（点两次确认）。\n" +
            "· 「更多」：展开面板，可以按 全部 / 收藏 / 最近 / 角色 筛选，上下翻。\n" +
            "· 按住左边 ⋮⋮ 上下拖动位置；✕ 收起，发完这条消息后恢复。\n" +
            "· 你选过的表情会被记住，下次打类似的话会排在前面。")

        title("6. 关键词修改、删除和学习记录")
        button("导出在手机上改过的关键词（发给电脑）") {
            if (store.overrides().isEmpty()) {
                Toast.makeText(this, "还没有改过任何关键词", Toast.LENGTH_SHORT).show()
            } else {
                val f = store.exportOverridesCsv()
                Sender.shareFile(this, "export/" + f.name, "text/csv")
            }
        }
        note("把导出的「手动修正_手机.csv」放到电脑上的表情文件夹里，重新生成索引和数据包，改动就会一直保留。")
        button("导出我的常用语（发给电脑）") {
            if (PhraseLog.count(this) == 0) {
                Toast.makeText(this, "还没有记录。先在设置里打开「记录我发出去的话」，正常聊几天再来导出", Toast.LENGTH_LONG).show()
            } else {
                val f = PhraseLog.exportCsv(this)
                Sender.shareFile(this, "export/" + f.name, "text/csv")
            }
        }
        button("清除常用语记录") {
            PhraseLog.clear(this)
            Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show()
        }
        note("常用语只记录你在允许的 App 里发出去的话，不记录密码框、网址和长串数字，只保存在这台手机上。")
        button("恢复所有删除过的表情（数据包里的）") {
            val n = store.hidden().size
            store.restoreAllHidden()
            Thread { PackStore.reload(this) }.start()
            Toast.makeText(this, if (n == 0) "没有删除过的表情" else "已恢复 $n 张", Toast.LENGTH_SHORT).show()
        }
        button("清除学习记录（你的选择习惯）") {
            store.clearLearning()
            Toast.makeText(this, "已清除", Toast.LENGTH_SHORT).show()
        }

        title("7. 在这里试一试")
        val input = EditText(this).apply { hint = "比如：我破防了 / 伊那哭了 / 好饿" }
        col.addView(input)
        results = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(HorizontalScrollView(this).apply { addView(results) })
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = test(s?.toString() ?: "")
        })
        note("点表情看它的关键词；长按打开大图预览（动图会播放），可以修改关键词，自己添加的还可以删除。")

        note("\n所有匹配都在手机本地完成，不联网；密码框里的内容不会被读取。")
        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        Thread {
            val n = PackStore.load(this)?.emotes?.size
            runOnUiThread { status.text = if (n == null) "还没有导入数据包" else "已导入 $n 个表情" }
        }.start()
        val me = ComponentName(this, EmoteService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.equals(me, ignoreCase = true) } == true
        a11yStatus.text = if (enabled) "无障碍服务：已开启 ✓" else "无障碍服务：未开启"
    }

    private fun test(text: String) {
        Thread {
            val engine = PackStore.load(this)
            val list = engine?.query(text, store::usage, 12, store.personalBoost(engine.keysOf(text))) ?: emptyList()
            runOnUiThread {
                results.removeAllViews()
                val size = dp(72)
                for (e in list) {
                    val tile = Tiles.make(this, e, size, store.isFavorite(e.name),
                        onClick = {
                            Sender.copy(this, e)
                            Toast.makeText(this, "${e.name}（${e.folder}）：${e.tags.joinToString(" ")}", Toast.LENGTH_LONG).show()
                        },
                        onLongClick = {
                            startActivity(Intent(this, EditActivity::class.java).putExtra("name", e.name))
                        })
                    results.addView(tile, LinearLayout.LayoutParams(size, size).apply { setMargins(dp(3), dp(6), dp(3), dp(6)) })
                }
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickImages && resultCode == RESULT_OK && data != null) {
            val uris = ArrayList<Uri>()
            data.data?.let { uris.add(it) }
            data.clipData?.let { c -> for (k in 0 until c.itemCount) c.getItemAt(k).uri?.let { if (it !in uris) uris.add(it) } }
            if (uris.isNotEmpty()) {
                startActivity(Intent(this, AddActivity::class.java).apply {
                    action = Intent.ACTION_SEND_MULTIPLE
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
            return
        }
        val uri = data?.data
        if (requestCode != pickZip || resultCode != RESULT_OK || uri == null) return
        status.text = "正在导入……"
        Thread {
            try {
                val n = PackStore.importZip(this, uri) { msg -> runOnUiThread { status.text = msg } }
                runOnUiThread { status.text = "已导入 $n 个表情" }
            } catch (t: Throwable) {
                runOnUiThread { status.text = "导入失败：${t.message}" }
            }
        }.start()
    }
}
