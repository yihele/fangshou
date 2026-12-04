package com.zidongqiao.shell.core

import android.content.Context

/**
 * 项目参数本地存储。键按 项目id + 参数key 分开，清单改版也不互相覆盖。
 * 参数值只存在手机上，不上传——里面的东西可能包含账号、直播间 id 这类信息。
 */
object ParamStore {

    private const val SP = "qiao_params"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun get(ctx: Context, projectId: String, key: String, def: String): String =
        prefs(ctx).getString("${projectId}__$key", def) ?: def

    fun set(ctx: Context, projectId: String, key: String, value: String) {
        prefs(ctx).edit().putString("${projectId}__$key", value).apply()
    }

    /** 一次性读出某项目的全部参数，跑脚本时直接塞给引擎 */
    fun all(ctx: Context, projectId: String): Map<String, String> =
        prefs(ctx).all
            .filterKeys { it.startsWith("${projectId}__") }
            .mapKeys { it.key.removePrefix("${projectId}__") }
            .mapValues { it.value?.toString().orEmpty() }
}