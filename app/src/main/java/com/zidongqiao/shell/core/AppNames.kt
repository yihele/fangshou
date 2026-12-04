package com.zidongqiao.shell.core

/**
 * 已知 App 的包名 → 启动弹框里显示的中文名。
 * 清单里出现没登记的包名时原样显示包名，不会崩。
 */
object AppNames {
    private val names = mapOf(
        "com.smile.gifmaker" to "快手",
        "com.kuaishou.nebula" to "快手极速版",
        "com.ss.android.ugc.aweme" to "抖音",
        "com.ss.android.ugc.aweme.lite" to "抖音极速版"
    )

    fun of(pkg: String): String = names[pkg] ?: pkg
}
