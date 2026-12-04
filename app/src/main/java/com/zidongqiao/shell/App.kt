package com.zidongqiao.shell

import android.app.Application
import com.zidongqiao.shell.core.ShellLog
import com.zidongqiao.shell.core.ShellRepository

class App : Application() {

    lateinit var repo: ShellRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = ShellRepository(this)
        // 壳级模块的日志接到日志页，悬浮球抓取、脚本包更新都能在这里看到
        ShellLog.sink = { msg -> repo.appendShellLog(msg) }
    }
}