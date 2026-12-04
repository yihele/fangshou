package com.zidongqiao.shell.core

import android.util.Log

/**
 * 壳级日志出口。悬浮球、脚本包更新这些跟具体项目无关的动作都往这里写，
 * App 启动时把 sink 接到 ShellRepository，就会出现在日志页。
 */
object ShellLog {

    private const val TAG = "fangshou"

    @Volatile
    var sink: ((String) -> Unit)? = null

    fun add(msg: String) {
        val s = sink
        if (s != null) s(msg) else Log.i(TAG, msg)
    }
}