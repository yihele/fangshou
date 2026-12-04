package com.zidongqiao.shell.core

import android.content.Context
import java.io.File

/**
 * 录制出来的步骤，一步一步攒着，最后一次性生成 main.js。
 *
 * 为什么不边录边往 main.js 写：
 * main.js 是有结构的（要包在 function run() 里，循环要在外面），
 * 直接往后追加会把文件写坏，写错一步也没法删。
 * 所以录制产物单独存一条步骤流水，随时能删能改，点「生成」才落成脚本。
 *
 * 存储格式一行一条，三个字段用制表符隔开，字段内不含制表符：
 *   类型 \t 代码 \t 说明
 */
object Recorder {

    const val KIND_CLICK = "click"
    const val KIND_WAIT = "wait"
    const val KIND_SWIPE = "swipe"
    const val KIND_BACK = "back"

    data class Step(val kind: String, val code: String, val note: String)

    private fun dir(ctx: Context): File = File(ctx.filesDir, "record").apply { mkdirs() }

    fun file(ctx: Context, projectId: String): File = File(dir(ctx), "$projectId.txt")

    fun list(ctx: Context, projectId: String): List<Step> {
        val f = file(ctx, projectId)
        if (!f.exists()) return emptyList()
        return try {
            f.readLines(Charsets.UTF_8).mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val p = line.split('\t')
                if (p.size < 2) return@mapNotNull null
                Step(p[0], p[1], p.getOrElse(2) { "" })
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun append(ctx: Context, projectId: String, kind: String, code: String, note: String) {
        val safeCode = code.replace("\t", " ").replace("\n", " ")
        val safeNote = note.replace("\t", " ").replace("\n", " ")
        try {
            file(ctx, projectId).appendText("$kind\t$safeCode\t$safeNote\n", Charsets.UTF_8)
        } catch (e: Exception) {
            ShellLog.add("录制步骤写入失败：${e.message}")
        }
    }

    fun removeAt(ctx: Context, projectId: String, index: Int) {
        val all = list(ctx, projectId).toMutableList()
        if (index !in all.indices) return
        all.removeAt(index)
        rewrite(ctx, projectId, all)
    }

    fun clear(ctx: Context, projectId: String) {
        rewrite(ctx, projectId, emptyList())
    }

    private fun rewrite(ctx: Context, projectId: String, steps: List<Step>) {
        try {
            val sb = StringBuilder()
            steps.forEach { sb.append(it.kind).append('\t').append(it.code).append('\t').append(it.note).append('\n') }
            file(ctx, projectId).writeText(sb.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            ShellLog.add("录制步骤重写失败：${e.message}")
        }
    }

    /**
     * 把步骤流水拼成一份完整的 main.js，写到脚本目录。
     *
     * 循环一定要放在 run() 里面。
     * 引擎的规矩是：顶层代码执行完，如果存在全局 run() 会再调一次。
     * 循环要是写在顶层，run() 又跑一遍，实际轮数就翻倍了。
     *
     * @param rounds 循环轮数，<=1 则不套循环，只跑一遍
     */
    fun build(ctx: Context, projectId: String, rounds: Int): String {
        val steps = list(ctx, projectId)
        val body = StringBuilder()
        body.append("/**\n")
        body.append(" * 放手 · 录制生成的脚本\n")
        body.append(" * 项目：").append(projectId).append("\n")
        body.append(" * 步骤：").append(steps.size).append(" 条")
        body.append(if (rounds > 1) "，循环 $rounds 轮\n" else "，跑一遍\n")
        body.append(" *\n")
        body.append(" * 这份文件由壳里的取点工具生成，随时可以再录一遍覆盖。\n")
        body.append(" */\n\n")
        body.append("function run() {\n")

        if (rounds > 1) {
            body.append("    for (var i = 0; i < ").append(rounds).append("; i++) {\n")
            // 无障碍断了就别再空转，剩下的轮数直接放弃
            body.append("        if (!ui.ready()) break;\n")
        }

        val indent = if (rounds > 1) "        " else "    "
        steps.forEachIndexed { i, s ->
            body.append(indent).append("// 第 ").append(i + 1).append(" 步")
            if (s.note.isNotBlank()) body.append("：").append(s.note)
            body.append('\n')
            body.append(indent).append(s.code).append('\n')
        }

        if (rounds > 1) body.append("    }\n")
        body.append("}\n")
        // 注意：这里故意不写 run() 调用。
        // 引擎在顶层执行完之后会自己叫一次 run()，再写一个就重复跑了。

        val text = body.toString()
        val out = File(ScriptStore.scriptDir(ctx, projectId), "main.js")
        out.parentFile?.mkdirs()
        out.writeText(text, Charsets.UTF_8)
        ShellLog.add("已生成脚本 $projectId：${steps.size} 步" + if (rounds > 1) "，$rounds 轮" else "")
        return out.absolutePath
    }
}