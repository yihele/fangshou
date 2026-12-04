package com.zidongqiao.shell.core

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/**
 * 脚本包的下载、校验、解压、原子替换。
 *
 * 三条必须守住的线：
 *  1. zip 里可能藏路径穿越（../../），解压前逐条校验
 *  2. zip 炸弹会撑爆存储，单文件、总量、条目数都设上限
 *  3. 替换必须是原子的：新包先解到临时目录，验完再换，换失败要能回滚
 *
 * 没有验签之前，md5 只是防传输损坏，挡不住恶意构造。
 */
object ScriptUpdater {

    private const val MAX_ENTRIES = 4000
    private const val MAX_FILE = 8L * 1024 * 1024
    private const val MAX_TOTAL = 40L * 1024 * 1024

    sealed class Result {
        data object UpToDate : Result()
        data object NoScript : Result()
        data class Done(val ver: Int) : Result()
        data class Failed(val msg: String) : Result()
    }

    /**
     * 比对并更新一个项目的脚本包。必须在 IO 线程调用。
     * @param currentVer 本地已装的版本号
     */
    fun update(ctx: Context, projectId: String, pkg: ScriptPkg?, currentVer: Int): Result {
        if (pkg == null || pkg.url.isBlank()) return Result.NoScript
        if (pkg.ver > 0 && pkg.ver <= currentVer) return Result.UpToDate

        val zip = File(File(ctx.cacheDir, "script").apply { mkdirs() }, "$projectId.zip")
        if (zip.exists()) zip.delete()

        ShellLog.add("[$projectId] 开始下载脚本包 v${pkg.ver}")
        if (!Net.download(pkg.url, zip)) {
            return Result.Failed("下载失败")
        }

        if (pkg.md5.isNotEmpty()) {
            val real = Net.md5(zip)
            if (!real.equals(pkg.md5, ignoreCase = true)) {
                zip.delete()
                return Result.Failed("md5 不匹配（收到 $real）")
            }
        }

        val res = install(ctx, projectId, zip, pkg.ver)
        zip.delete()
        return res
    }

    private fun install(ctx: Context, projectId: String, zip: File, ver: Int): Result {
        val root = ScriptStore.scriptRoot(ctx)
        root.mkdirs()
        val dir = File(root, projectId)
        val tmp = File(root, "${projectId}_tmp_")
        val bak = File(root, "${projectId}_bak_")

        if (tmp.exists()) tmp.deleteRecursively()
        if (!tmp.mkdirs()) return Result.Failed("建不了临时目录")

        unzip(zip, tmp)?.let {
            tmp.deleteRecursively()
            return Result.Failed(it)
        }

        if (!File(tmp, "main.js").exists()) {
            tmp.deleteRecursively()
            return Result.Failed("包里没有 main.js")
        }

        // 原子替换：旧目录先挪开，新目录就位，成功后才删旧的
        if (bak.exists()) bak.deleteRecursively()
        val hadOld = dir.exists()
        if (hadOld && !dir.renameTo(bak)) {
            tmp.deleteRecursively()
            return Result.Failed("旧目录挪不开")
        }
        if (!tmp.renameTo(dir)) {
            if (hadOld && bak.exists()) bak.renameTo(dir)   // 回滚
            tmp.deleteRecursively()
            return Result.Failed("新目录就位失败，已回滚")
        }
        bak.deleteRecursively()

        ScriptStore.setVer(ctx, projectId, ver)
        ShellLog.add("[$projectId] 脚本已更新到 v$ver")
        return Result.Done(ver)
    }

    /** 解压，返回错误说明；成功返回 null */
    private fun unzip(zip: File, outDir: File): String? {
        val base = outDir.canonicalPath + File.separator
        var total = 0L
        var count = 0
        return try {
            ZipInputStream(zip.inputStream().buffered()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    count++
                    if (count > MAX_ENTRIES) return "条目超过 $MAX_ENTRIES 个"

                    val name = entry.name
                    if (name.contains("..")) return "包内含非法路径：$name"

                    val target = File(outDir, name)
                    if (!target.canonicalPath.startsWith(base)) return "路径越界：$name"

                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        var size = 0L
                        target.outputStream().use { os ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                size += n
                                total += n
                                if (size > MAX_FILE) return "单文件超过 8MB：$name"
                                if (total > MAX_TOTAL) return "解压总量超过 40MB"
                                os.write(buf, 0, n)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            null
        } catch (e: Exception) {
            "解压失败：${e.message}"
        }
    }
}