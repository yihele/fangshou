package com.zidongqiao.shell.core

import androidx.compose.ui.graphics.Color
import com.zidongqiao.shell.ui.theme.Palette

/** 项目运行状态 */
enum class RunState(val label: String) {
    RUNNING("运行中"),
    PAUSED("已暂停"),
    IDLE("待命"),
    ERROR("异常");

    val color: Color
        get() = when (this) {
            RUNNING -> Palette.Primary
            PAUSED -> Palette.Warn
            IDLE -> Palette.TextFaint
            ERROR -> Palette.Danger
        }
}

/** 一个自动化项目 = 一套脚本 + 一份配置 */
data class ScriptProject(
    val id: String,
    val name: String,
    val badge: String,
    val pkg: String,
    val scriptVersion: String,
    val state: RunState,
    val todayRuns: Int,
    val dailyQuota: Int,
    val successRate: Int,
    val lastSync: String,
    val accent: Color,
    val desc: String,
    val pendingUpdate: Boolean = false,
    /** 远端脚本包信息，来自清单 */
    val scriptVerInt: Int = 0,
    val scriptUrl: String = "",
    val scriptMd5: String = "",
    val scriptSig: String = "",
    /** 参数表单定义，来自清单；为空则详情页显示“暂无可配置参数” */
    val params: List<ParamDef> = emptyList()
)

/**
 * 点「启动」时用户在弹框里选的方式。
 * 一个项目可能对应正版和极速版两个包，壳只能按用户选的去拉。
 */
sealed class LaunchChoice {
    /** 拉起这个包，等它到前台再跑 */
    data class App(val pkg: String) : LaunchChoice()

    /** 用户已经自己把目标 App 摆到前台了，壳退到后台直接跑 */
    object Manual : LaunchChoice()
}

/** 壳级健康状态 */
data class ShellState(
    val accessibilityOn: Boolean = false,
    val engineReady: Boolean = false,
    val channelOnline: Boolean = false,
    val channelName: String = "坚果云 WebDAV",
    val totalRuns: Int = 0,
    val okRuns: Int = 0,
    val failRuns: Int = 0,
    val scriptCount: Int = 0,
    val appVersion: String = "0.1.0"
)

/** 日志级别 */
enum class LogLevel(val tag: String) {
    INFO("信息"),
    OK("成功"),
    WARN("警告"),
    ERR("错误");

    val color: Color
        get() = when (this) {
            INFO -> Palette.Accent
            OK -> Palette.Primary
            WARN -> Palette.Warn
            ERR -> Palette.Danger
        }
}

data class LogLine(
    val time: String,
    val level: LogLevel,
    val source: String,
    val message: String
)