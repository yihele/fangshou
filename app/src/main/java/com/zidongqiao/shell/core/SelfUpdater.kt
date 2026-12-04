package com.zidongqiao.shell.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * 壳自更新。只在必须发版时走这条路（比如新增了原子能力、改了系统声明）。
 *
 * 流程：下载 APK 到 cache/apk → 调系统安装器 → 用户点确认。
 * 签名必须和已装版本一致，否则系统会直接拒绝，装不上去。
 */
object SelfUpdater {

    enum class InstallResult { STARTED, NEED_PERMISSION, FAILED }

    fun apkFile(ctx: Context): File = File(File(ctx.cacheDir, "apk").apply { mkdirs() }, "fangshou.apk")

    /** 已装版本的 versionCode */
    fun installedCode(ctx: Context): Int = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toInt()
    } catch (e: Exception) {
        0
    }

    /** 调起系统安装器 */
    fun install(ctx: Context, apk: File): InstallResult {
        if (!apk.exists() || apk.length() == 0L) return InstallResult.FAILED
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !ctx.packageManager.canRequestPackageInstalls()
            ) {
                // 没给"安装未知应用"权限，先引导去开
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                InstallResult.NEED_PERMISSION
            } else {
                val uri = FileProvider.getUriForFile(
                    ctx,
                    "${ctx.packageName}.fileprovider",
                    apk
                )
                val i = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(i)
                InstallResult.STARTED
            }
        } catch (e: Exception) {
            InstallResult.FAILED
        }
    }

    fun humanSize(bytes: Long): String = when {
        bytes <= 0 -> "未知大小"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / 1024f / 1024f)
    }
}