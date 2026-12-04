package com.zidongqiao.shell.core

import android.content.Context
import android.util.Base64
import com.zidongqiao.shell.BuildConfig
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 控件树抓取结果的落地与上云。
 *
 * 本地留一份（files/dump/），同时推一份到 Gitee 的 dump 分支，
 * 这样在电脑上、在对话里都能直接拿到完整内容，不用用户手动复制粘贴。
 *
 * dump 分支跟 dist 分开，因为它是调试产物，不该混进分发内容。
 */
object DumpUploader {

    private const val OWNER = "yihele"
    private const val REPO = "fangshou"
    private const val BRANCH = "dump"
    private const val DIR = "dump"

    private const val MAX_UPLOAD = 900_000   // 超过这个大小就不传了，本地留着

    fun localDir(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, DIR)

    /** 文件名的包名部分：点换成下划线，避免路径歧义 */
    fun stampName(prefix: String, pkg: String): String {
        val ts = SimpleDateFormat("MMdd_HHmmss", Locale.US).format(Date())
        val safe = (if (pkg.isBlank()) "unknown" else pkg).replace('.', '_')
        return "${prefix}_${safe}_${ts}.txt"
    }

    fun saveLocal(ctx: Context, name: String, text: String): File? = try {
        val d = localDir(ctx)
        if (!d.exists() && !d.mkdirs()) null
        else File(d, name).also { it.writeText(text) }
    } catch (e: Exception) {
        ShellLog.add("写 dump 文件失败：${e.message}")
        null
    }

    /**
     * 上传到 dump 分支。文件名带时间戳，不会覆盖，所以直接用创建接口。
     * 结果通过回调给到主线程之外，调用方自己切回去。
     */
    fun uploadAsync(name: String, text: String, onDone: (Boolean, String) -> Unit) {
        Thread {
            val ok = upload(name, text)
            onDone(ok, name)
        }.start()
    }

    private fun upload(name: String, text: String): Boolean {
        if (BuildConfig.GITEE_TOKEN.isEmpty()) {
            ShellLog.add("dump 未上传：没有配置令牌")
            return false
        }
        if (text.length > MAX_UPLOAD) {
            ShellLog.add("dump 太大（${text.length} 字），只存本地不传")
            return false
        }
        val body = JSONObject()
            .put("content", Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
            .put("message", "dump: $name")
            .put("branch", BRANCH)
            .toString()
        val url = "https://gitee.com/api/v5/repos/$OWNER/$REPO/contents/$DIR/$name"
        val resp = Net.postJson(url, body)
        if (resp == null) {
            ShellLog.add("dump 上传失败：无响应")
            return false
        }
        return if (resp.contains("\"sha\"")) {
            ShellLog.add("dump 已上云：$name（${text.length} 字）")
            true
        } else {
            val msg = try {
                JSONObject(resp).optString("message", resp.take(120))
            } catch (e: Exception) {
                resp.take(120)
            }
            ShellLog.add("dump 上传被拒：$msg")
            false
        }
    }
}