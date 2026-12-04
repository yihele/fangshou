package com.zidongqiao.shell.core

import android.content.Context
import java.io.File

/**
 * 脚本文件的落地管理。
 *
 * 目录约定：filesDir/scripts/<项目id>/main.js
 * 一个项目一个目录，互不干扰，删项目不影响别的。
 */
object ScriptStore {

    private const val SEED_VERSION = "seed_ver"
    private const val SP_VER = "script_ver"

    fun scriptRoot(ctx: Context): File = File(ctx.filesDir, "scripts")

    fun scriptDir(ctx: Context, projectId: String): File = File(scriptRoot(ctx), projectId)

    fun hasScript(ctx: Context, projectId: String): Boolean =
        File(scriptDir(ctx, projectId), "main.js").exists()

    /** 本地已装的脚本包版本号，没装过是 0 */
    fun currentVer(ctx: Context, projectId: String): Int =
        ctx.getSharedPreferences(SP_VER, Context.MODE_PRIVATE).getInt(projectId, 0)

    fun setVer(ctx: Context, projectId: String, ver: Int) {
        ctx.getSharedPreferences(SP_VER, Context.MODE_PRIVATE)
            .edit().putInt(projectId, ver).apply()
    }

    /**
     * 把安装包里内置的示例脚本铺到本地。
     *
     * 规则：本地已经存在同名文件的**不覆盖**——用户或云端下发的版本优先，
     * 只有全新安装、或者新增了示例项目时才补文件进来。
     */
    fun seedFromAssets(ctx: Context) {
        val root = scriptRoot(ctx)
        if (!root.exists() && !root.mkdirs()) return
        val assets = ctx.assets
        val projects = try {
            assets.list("scripts") ?: return
        } catch (e: Exception) {
            return
        }
        for (pid in projects) {
            val dir = File(root, pid)
            dir.mkdirs()
            val files = try {
                assets.list("scripts/$pid") ?: continue
            } catch (e: Exception) {
                continue
            }
            for (f in files) {
                val target = File(dir, f)
                if (target.exists()) continue
                try {
                    assets.open("scripts/$pid/$f").use { input ->
                        target.outputStream().use { out -> input.copyTo(out) }
                    }
                } catch (e: Exception) {
                    // 单个文件失败不影响其他项目
                }
            }
        }
    }

    /** 脚本目录里的文件清单，设置页展示用 */
    fun listFiles(ctx: Context, projectId: String): List<String> {
        val dir = scriptDir(ctx, projectId)
        return dir.listFiles()?.filter { it.isFile }?.map { "${it.name} (${it.length()} B)" } ?: emptyList()
    }

    /** 脚本最后修改时间，界面上显示"脚本版本"用 */
    fun lastModified(ctx: Context, projectId: String): Long =
        File(scriptDir(ctx, projectId), "main.js").lastModified()
}