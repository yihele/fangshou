package com.zidongqiao.shell.core

import android.util.Base64
import com.zidongqiao.shell.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 分发通道：Gitee 私有仓的 dist 分支。
 *
 * 实测踩到的坑（2026-12，私有仓）：
 *  1. raw 用 ?access_token= 拼参数 → 403；必须走 Authorization: Bearer 头
 *  2. raw 会 302 到 raw.giteeusercontent.com，Java 跟跳转时会丢掉 Authorization 头，
 *     所以必须手动跟，每一跳都重新加头
 *  3. raw 有 60~300 秒 CDN 缓存，加时间戳绕开
 *  4. API 通道（/contents/xxx）直接返回 base64 正文，无跳转无缓存，是主路径
 */
object Net {

    private const val OWNER = "yihele"
    private const val REPO = "fangshou"
    private const val BRANCH = "dist"

    private const val API = "https://gitee.com/api/v5/repos/$OWNER/$REPO/contents/"
    private const val RAW = "https://gitee.com/$OWNER/$REPO/raw/$BRANCH/"
    private const val UA = "Mozilla/5.0 (Linux; Android) fangshou"

    private fun open(url: String, timeout: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "GET"
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.instanceFollowRedirects = false
        c.setRequestProperty("User-Agent", UA)
        val t = BuildConfig.GITEE_TOKEN
        if (t.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $t")
        return c
    }

    /** 拉清单正文，失败返回 null */
    fun fetchManifest(): String? {
        get(API + "manifest.json?ref=" + BRANCH)?.let { body ->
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
        return get(RAW + "manifest.json?t=" + System.currentTimeMillis())
            ?.takeIf { it.trim().startsWith("{") }
    }

    fun get(url: String, timeout: Int = 12000): String? {
        var current = url
        repeat(6) {
            var conn: HttpURLConnection? = null
            try {
                conn = open(current, timeout)
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    current = if (loc.startsWith("http", true)) loc
                    else URL(URL(current), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) return null
                return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } catch (e: Exception) {
                return null
            } finally {
                try { conn?.disconnect() } catch (e: Exception) {}
            }
        }
        return null
    }

    /**
     * 下载到本地文件，带进度。必须在子线程调用。
     * 先写 .part，成功后改名，避免半截文件被当成完整包。
     */
    /**
     * 下载到 dest。expectedSize 是清单里声明的字节数，优先拿它当分母：
     * 有些 CDN 在重定向后不给 Content-Length（chunked），拿不到总长就算不出百分比，
     * 进度条会一直停在 0。
     */
    fun download(
        url: String,
        dest: File,
        expectedSize: Long = 0L,
        onProgress: (Float) -> Unit = {}
    ): Boolean {
        val part = File(dest.absolutePath + ".part")
        var current = url
        try {
            dest.parentFile?.mkdirs()
            repeat(6) {
                var conn: HttpURLConnection? = null
                try {
                    conn = open(current, 60000)
                    // 下载时读超时收紧到 20 秒：数据其实收完了但服务器不关连接时，
                    // 不让脚本干等一分钟。慢速网络 20 秒也足够读到下一块
                    conn.readTimeout = 20000
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location")
                        if (loc.isNullOrEmpty()) return false
                        current = if (loc.startsWith("http", true)) loc
                        else URL(URL(current), loc).toString()
                    } else if (code in 200..299) {
                        val httpLen = conn.contentLengthLong
                        val total = if (expectedSize > 0) expectedSize else httpLen
                        var done = 0L
                        conn.inputStream.use { input ->
                            FileOutputStream(part).use { os ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    // 读超时说明连接还挂着但没数据了，按收完处理。
                                    // 文件到底完不完整由后面的 md5 校验兜底
                                    val n = try {
                                        input.read(buf)
                                    } catch (e: java.net.SocketTimeoutException) {
                                        -1
                                    }
                                    if (n <= 0) break
                                    os.write(buf, 0, n)
                                    done += n
                                    if (total > 0) {
                                        onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                                        // 收满就收工，不等服务器关连接。
                                        // 清单里的 size 是发版时按实际字节写进去的，可信
                                        if (done >= total) break
                                    }
                                }
                            }
                        }
                        if (dest.exists()) dest.delete()
                        return part.renameTo(dest)
                    } else {
                        return false
                    }
                } finally {
                    try { conn?.disconnect() } catch (e: Exception) {}
                }
            }
            return false
        } catch (e: Exception) {
            return false
        } finally {
            try { if (part.exists() && !dest.exists()) part.delete() } catch (_: Exception) {}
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

    /**
     * 发 JSON 请求（目前用于往 Gitee 写文件）。
     * 返回响应正文，HTTP 非 2xx 也返回正文（调用方要检查内容），网络异常返回 null。
     */
    fun postJson(url: String, body: String, method: String = "POST", timeout: Int = 30000): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.doOutput = true
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
            val t = BuildConfig.GITEE_TOKEN
            if (t.isNotEmpty()) conn.setRequestProperty("Authorization", "Bearer $t")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            stream?.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }
}