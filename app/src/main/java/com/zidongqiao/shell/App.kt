package com.zidongqiao.shell

import android.app.Application
import com.zidongqiao.shell.core.ShellRepository

class App : Application() {

    lateinit var repo: ShellRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repo = ShellRepository(this)
    }
}