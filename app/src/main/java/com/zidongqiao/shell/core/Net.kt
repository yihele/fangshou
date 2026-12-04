package com.zidongqiao.shell.core

import android.util.Base64
import com.zidongqiao.shell.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 分发通道：Gitee 私有仓的 dist 分支。
 *
 * 坑位备忘：
 *  1. 私有仓的 raw 与 API 都必须带 access_token，公开仓才免认证
 *  2. raw 会被 302 到 raw.giteeusercontent.com，且服务端缓存 60~300 秒，必须带时间戳绕开
 *  3. 所以顺序是 API 优先（拿 base64 正文，无缓存问题）、raw 兜底
 */
object Net {

    private const val OWNER = "yihele"
    private const val REPO = "fangshou"
    private const val BRANCH = "dist"

    private const val API = "https://gitee.com/api/v5/repos/$OWNER/$REPO/contents/"
    private const val RAW = "https://gitee.com/$OWNER/$REPO/raw/$BRANCH/"
    private const val UA = "Mozilla/5.0 (Linux; Android) fangshou"

    /** 给任意地址补上令牌，已有则不动 */
    fun sign(url: String): String {
        val t = BuildConfig.GITEE_TOKEN
        if (t.isEmpty() || url.contains("access_token=")) return url
        val sep = if (url.contains("?")) "&" else "?"
        return url + sep + "access_token=" + URLEncoder.encode(t, "UTF-8")
    }

    /** 拉清单正文，失败返回 null */
    fun fetchManifest(): String? {
        val apiUrl = sign(API + "manifest.json?ref=" + BRANCH)
        get(apiUrl)?.let { body ->
            try {
                val content = JSONObject(body).optString("content", "")
                if (content.isNotEmpty()) {
                    val text = String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8)
                    if (text.trim().startsWith("{")) return text
                }
            } catch (e: Exception) {
                // 落到 raw 兜底
            }
        }
        val rawUrl = sign(RAW + "manifest.json?t=" + System.currentTimeMillis())
        return get(rawUrl)?.takeIf { it.trim().startsWith("{") }
    }

    fun get(url: String, timeout: Int = 12000): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            val code = conn.responseCode
            if (code !in 200..299) return null
            conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }

    /**
     * 下载到本地文件，带进度。必须在子线程调用。
     * 先写 .part，成功后改名，避免半截文件被当成完整包。
     */
    fun download(url: String, dest: File, onProgress: (Float) -> Unit = {}): Boolean {
        var conn: HttpURLConnection? = null
        val part = File(dest.absolutePath + ".part")
        return try {
            dest.parentFile?.mkdirs()
            conn = URL(sign(url)).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 60000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", UA)
            if (conn.responseCode !in 200..299) return false
            val total = conn.contentLengthLong
            var done = 0L
            conn.inputStream.use { input ->
                FileOutputStream(part).use { os ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        os.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            if (dest.exists()) dest.delete()
            part.renameTo(dest)
        } catch (e: Exception) {
            try { if (part.exists()) part.delete() } catch (_: Exception) {}
            false
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }

    fun md5(file: File): String = try {
        val md = java.security.MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { String.format("%02x", it) }
    } catch (e: Exception) {
        ""
    }
}