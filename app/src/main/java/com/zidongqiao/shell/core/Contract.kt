package com.zidongqiao.shell.core

import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * 架构契约。功能后续内置时，实现这几个接口即可，UI 与数据层不用改。
 *
 * 分工：
 *  - [ScriptEngine]   解释执行热更脚本（Rhino 承载），只管生命周期与沙箱
 *  - [UpdateChannel]  取版本清单、下载脚本包（WebDAV / HTTP）
 *  - [SignatureVerifier] 验签，不通过一律拒绝执行
 */

/** 版本清单，对应远端 version.json */
data class Manifest(
    val version: String,
    val publishedAt: String,
    val rollback: String?,
    val packages: List<ManifestPackage>
)

data class ManifestPackage(
    val projectId: String,
    val version: String,
    val url: String,
    val sha256: String,
    val size: Long
)

interface ScriptEngine {
    /** 装载一个项目的脚本目录（内含 main.js 与 config.json） */
    fun load(projectId: String, scriptDir: File)
    fun start(projectId: String)
    fun stop(projectId: String)

    /** 当前正在运行的项目 id 集合，UI 直接订阅 */
    val running: StateFlow<Set<String>>
}

interface UpdateChannel {
    val name: String
    suspend fun fetchManifest(): Manifest?
    suspend fun download(pkg: ManifestPackage, destDir: File): File?
}

interface SignatureVerifier {
    /** 用内置公钥验 ECDSA-P256/SHA256 签名 */
    fun verify(payload: File, signature: ByteArray): Boolean
}