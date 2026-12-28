package com.yume.emotehint

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri

object Sender {
    fun uriFor(e: Emote): Uri = Uri.parse("content://com.yume.emotehint.pack/" + e.file)

    fun mime(path: String) = when (path.substringAfterLast('.').lowercase()) {
        "gif" -> "image/gif"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "csv" -> "text/csv"
        else -> "image/*"
    }

    /** 复制到剪贴板，然后在输入框里长按粘贴 */
    fun copy(ctx: Context, e: Emote) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val clip = ClipData("表情", arrayOf(mime(e.file)), ClipData.Item(uriFor(e)))
        cm?.setPrimaryClip(clip)
    }

    /** 直接分享给指定的 App（比如你正在用的微信），失败就退回系统分享 */
    fun shareTo(ctx: Context, e: Emote, pkg: String?) {
        if (pkg != null) {
            val uri = uriFor(e)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime(e.file)
                setPackage(pkg)
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("表情", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                ctx.startActivity(send)
                return
            } catch (t: Throwable) {
                // 这个 App 不接收图片分享，用系统分享
            }
        }
        share(ctx, e)
    }

    /** 分享任意文件（导出的表格等） */
    fun shareFile(ctx: Context, relPath: String, mimeType: String) {
        val uri = Uri.parse("content://com.yume.emotehint.pack/$relPath")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("文件", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "导出").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    /** 用系统分享发出去（微信、QQ 等都能接收） */
    fun share(ctx: Context, e: Emote) {
        val uri = uriFor(e)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime(e.file)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("表情", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "发送表情").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(chooser)
    }
}
