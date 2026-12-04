package com.zidongqiao.shell.core

import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File

/**
 * 架构契约。功能后续内置时，实现这几个接口即可，UI 与数据层不用改。
 */

/**
 * 远端清单。壳启动就去拉这个文件，项目列表完全由它决定——
 * 想加一个抖音项目，改清单、传脚本包即可，不用重新打包。
 */
data class Manifest(
    val shell: ShellRelease?,
    val projects: List<ProjectDef>
) {
    companion object {
        fun parse(json: String): Manifest? {
        return try {
            val root = JSONObject(json)
            val shell = root.optJSONObject("shell")?.let {
                ShellRelease(
                    versionCode = it.optInt("versionCode", 0),
                    versionName = it.optString("versionName", ""),
                    url = it.optString("url", ""),
                    md5 = it.optString("md5", ""),
                    size = it.optLong("size", 0L),
                    notes = it.optString("notes", ""),
                    force = it.optBoolean("force", false)
                )
            }
            val arr = root.optJSONArray("projects") ?: return null
            val list = ArrayList<ProjectDef>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                if (id.isEmpty()) continue
                val s = o.optJSONObject("script")
                list.add(
                    ProjectDef(
                        id = id,
                        name = o.optString("name", id),
                        badge = o.optString("badge", id.take(2)),
                        pkg = o.optString("pkg", ""),
                        desc = o.optString("desc", ""),
                        accent = o.optString("accent", "#3DDC97"),
                        quota = o.optInt("quota", 100),
                        enabled = o.optBoolean("enabled", true),
                        params = buildList {
                            val pa = o.optJSONArray("params") ?: return@buildList
                            for (j in 0 until pa.length()) {
                                val po = pa.optJSONObject(j) ?: continue
                                val k = po.optString("key", "").trim()
                                if (k.isEmpty()) continue
                                add(
                                    ParamDef(
                                        key = k,
                                        label = po.optString("label", k),
                                        type = po.optString("type", "text"),
                                        def = po.optString("value", ""),
                                        hint = po.optString("hint", "")
                                    )
                                )
                            }
                        },
                        script = s?.let {
                            ScriptPkg(
                                ver = it.optInt("ver", 0),
                                url = it.optString("url", ""),
                                md5 = it.optString("md5", ""),
                                sig = it.optString("sig", "")
                            )
                        }
                    )
                )
            }
            if (list.isEmpty()) null else Manifest(shell, list)
        } catch (e: Exception) {
            null
        }
        }
    }
}

/** 壳自己的新版本 */
data class ShellRelease(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val md5: String,
    val size: Long,
    val notes: String,
    val force: Boolean
)

/** 一个项目 = 一套脚本 + 配置 */
data class ProjectDef(
    val id: String,
    val name: String,
    val badge: String,
    val pkg: String,
    val desc: String,
    val accent: String,
    val quota: Int,
    val enabled: Boolean,
    val script: ScriptPkg?,
    val params: List<ParamDef> = emptyList()
)

/** 项目参数的一句话定义：类型、默认值、说明都由清单控制，改清单就改表单 */
data class ParamDef(
    val key: String,
    val label: String,
    val type: String,
    val def: String,
    val hint: String = ""
)

data class ScriptPkg(
    val ver: Int,
    val url: String,
    val md5: String,
    val sig: String
)

interface ScriptEngine {
    /** 装载一个项目的脚本目录（内含 main.js 与 config.json） */
    fun load(projectId: String, scriptDir: File)
    fun start(projectId: String)
    fun stop(projectId: String)

    /** 当前正在运行的项目 id 集合，UI 直接订阅 */
    val running: StateFlow<Set<String>>
}

interface SignatureVerifier {
    /** 用内置公钥验 ECDSA-P256/SHA256 签名 */
    fun verify(payload: File, signature: ByteArray): Boolean
}