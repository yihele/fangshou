# 放手（fangshou）AI 交接文档

> 给下一个接手的人或 AI 看的。看完这份就不用再翻历史对话。
> 最后更新：2026-12-05，对应壳 0.5.5 / 脚本 kuaishou v26。

---

## 1. 一句话现状

Kotlin 原生壳「放手」（包名 `com.zidongqiao.shell`）已定型：壳只负责"能操作手机"，具体流程全在云端 JS 脚本里跑（Rhino）。脚本走 Gitee 热更、不发版；只有壳的 Kotlin / 界面改动才发版。

当前真正在跑的业务只有「快手 · 看广告」一条；「抖音 · 任务中心」只有条目，脚本是空的。

---

## 2. 铁律（违反过的都踩了坑）

1. **改代码前先读现有代码**，沿用命名和风格，只碰该碰的地方。
2. **脚本改动只推 dist，绝不发版**；壳的 Kotlin / 界面 / manifest 结构改动才发版。
3. **不擅自加功能、不加兜底、不优化**。用户明确说过"我不说的不要加戏"。要加先问。
4. **要代码直接贴在对话里**，不给文件链接；文档类才给文件。
5. **不确定就说不确定**，别给"可能、也许"式的含糊结论；能查文档/源码/issue 的先查。
6. **真机问题必须有日志再定性**。用户多次没发日志，缺日志时不要硬编根因。
7. **技术方案先调研同类实现**再定，不自己反复试改。

---

## 3. 线上权威值（2026-12-05）

| 项 | 值 |
|---|---|
| 壳版本 | 0.5.5 / versionCode 22 / 16627502 字节 / md5 `faf4ea88ae2bdd05b03a26d7ed9f4e8d` |
| 壳固定直链 | `https://gitee.com/yihele/fangshou/releases/download/latest/fangshou.apk` |
| Shell Release | id `1408712`，tag `latest`，附件名固定 `fangshou.apk`（每次发版替换） |
| 脚本 | kuaishou v26 / md5 `9e6f0e4483f61f7e7e83a597d5bdf55a` / 10276 字节 |
| 脚本地址 | `https://gitee.com/yihele/fangshou/raw/dist/scripts/kuaishou-26.zip` |
| 仓库 | `https://gitee.com/yihele/fangshou`，`main` 源码 / `dist` 分发 / `dump` 控件树 |
| 令牌 | 只放 `local.properties` 的 `gitee.token=`，已 gitignore，**不进仓库、不进脚本** |
| 清单 API | `GET https://gitee.com/api/v5/repos/yihele/fangshou/contents/manifest.json?ref=dist&access_token=<token>` |

**可信度提醒**：raw 链接有 CDN 缓存，核对版本一律用 API 拿 `sha` + base64 解内容，别信 raw 的即时性。

---

## 4. 工程结构

工程根：`/home/user/Doubao/chats/38458479133479682/zidong_qiao`

```
app/src/main/java/com/zidongqiao/shell/
├─ App.kt                         单例入口
├─ MainActivity.kt                四页签容器、更新弹窗、通知权限、onResume 拉起保活
├─ core/
│  ├─ Model.kt                    Project / Status / LogLine 模型
│  ├─ Contract.kt                 清单解析（shell 段 + projects 段）
│  ├─ ShellRepository.kt          唯一状态源，UI 只订阅它；同步清单、启停项目
│  ├─ JsEngine.kt                 Rhino 宿主：注入 ui.*、线程、异常兜底、自动重启
│  ├─ Net.kt                      下载（进度、断连判定）
│  ├─ SelfUpdater.kt              下载完直接跳系统安装页
│  ├─ ParamStore.kt               参数本地覆盖值（SharedPreferences `qiao_params`）
│  └─ AccessibilityEntry.kt       跳系统无障碍设置 + 开关打开后自动回主界面
├─ accessibility/
│  ├─ AutoAccessibilityService.kt 执行层原子能力：collect / clickNode / tap / swipe / back / smartBack
│  ├─ FloatGrab.kt                抓控件悬浮球（准星 + 录制写脚本）
│  ├─ FloatStatus.kt              脚本状态条（左下角常驻，不走 Toast）
│  └─ KeepAliveService.kt         前台服务保活 + 无障碍巡检
├─ bridge/
│  └─ ScriptBridge.kt             暴露给 JS 的全部 ui.* 能力
└─ ui/screens/                    控制台 / 脚本 / 日志 / 设置 / 项目详情 / 取点
app/src/main/assets/scripts/kuaishou/main.js   快手脚本源（改完打包上 dist）
fabao.sh                          一键发版（7 步）
README.md / 架构说明.md            对外说明与分层设计
AI交接文档.md                      本文件
```

**判断一段代码该放哪**：这段逻辑会不会因为快手/抖音改版而改？会 → 脚本（热更）；不会（线程、服务、下载、界面）→ 壳（发版）。

---

## 5. 运行时机制（改壳前必须懂）

### 5.1 Rhino 注入
- 库：`org.mozilla:rhino:1.7.14`（Rhino 原生 API 可用，但 **不能用 `Context.javaToJS`**）
- 原因：`javaToJS` 依赖 `java.beans`，Android 没有 → `NoClassDefFoundError`
- 做法：所有 `ui.*` 函数手写 `BaseFunction` 子类挂在 `ui` 对象上，`putProperty(scope, "ui", ui)`

### 5.2 线程与异常
- 脚本跑在独立线程，整个 `Thread` 体包 `catch(Throwable)`
- 脚本里抛未捕获异常 → 线程直接死 → 表现为"脚本突然停"（这解释了很多次用户问的"为什么一出错就停"）
- 0.5.2 起：异常退出后 **5 秒自动重启，最多 2 次**；三种情况不重启：用户手动停（`stopRequested`）、无障碍服务不在（写致命日志）、已重启 2 次仍崩。跑超 3 分钟再崩则计数清零
- 0.5.3 起：`tap` / `swipe` 在服务侧先验坐标（NaN、无穷、越界直接返回 false），不让坏坐标丢给 `dispatchGesture` 抛异常

### 5.3 状态条（FloatStatus）
- 走 `TYPE_ACCESSIBILITY_OVERLAY`，与抓控件球同通道，不受后台限制（Android 11 起后台 Toast 全被拦，所以不能用 Toast）
- 左下角、绿点＝跑、灰点＝正常结束、红点＝异常
- **停脚本必须按住不放 1 秒**（v0.5.5 起）。原来是单点就停，脚本点「坚持离开」时坐标压到状态条上，把自己停了还报成"脚本异常"。系统长按判定是 500ms 改不了，所以自己算按下到抬起的时间差
- 0.5.3 起：结束后**常驻不自动收起**，点一下才收；运行中点它是停脚本

### 5.4 保活（KeepAliveService）
- 前台服务 + 常驻通知，`specialUse` 类型，API 34 走 3 参 `startForeground`
- 每 10 秒巡检无障碍是否还在，掉线立刻写日志 + 停脚本 + 状态 ERROR；关超 2 分钟自退
- 启动点：`onServiceConnected` 与 `MainActivity.onResume`
- **能力边界**：无障碍开关被系统关掉，应用自己打不开，只能人手动去系统设置点开关。前台服务只降低被杀概率，做不到 100%

### 5.5 跳设置自动回主界面（0.5.4）
- 从壳点「无障碍服务状态」/ 参数页 → 统一走 `AccessibilityEntry.openSettings()`
- 跳之前写一笔 `pending_back_at` 时间戳（SharedPreferences `shell_entry`）
- 无障碍 `onServiceConnected` 里 `backIfPending()`：5 分钟内则延迟 0.8 秒把 MainActivity 以 `NEW_TASK|CLEAR_TOP|SINGLE_TOP` 拉回前台
- 只认"从壳跳出去"的情况；用户自己去系统设置开的不会抢前台
- 不确定项：后台启动界面受 Android 10+ 限制，无障碍服务在官方豁免名单内，但小米/OPPO 等 ROM 可能拦，被拦就退回手按返回

---

## 6. 脚本可用 API（`ui.*`）

| 函数 | 说明 |
|---|---|
| `ui.ready()` | 无障碍服务是否就绪，脚本开头必判 |
| `ui.screen(limit)` | 当前页面清单（id/text/bounds 的精简 JSON），脚本主要靠它认界面 |
| `ui.nodes()` | 全部节点（调试用，大） |
| `ui.click(text)` / `ui.exists(text)` | 按文本点/判 |
| `ui.clickId(id)` | 按资源 id 点（用户明确否决过用 id 定位，仅调试用） |
| `ui.clickNear(anchor, target)` | 在某文本附近找目标点，规避同名按钮 |
| `ui.tap(x, y)` / `ui.tapRect(l,t,r,b)` | 坐标点击（0.5.3 起有越界校验） |
| `ui.swipeUp()` / `ui.swipeDown()` / `ui.swipe(...)` | 滑动 |
| `ui.back()` | 系统返回 |
| `ui.smartBack()` | 智能返回：挽留弹窗点「坚持离开」→ 落地页点左上角箭头 → 找上方返回/关闭 → 最后系统返回 |
| `ui.waitLoad(min,max)` | 页面防抖随机等待 |
| `ui.home()` | 回桌面 |
| `ui.sleep(ms)` | 休息 |
| `ui.rand(min,max)` | 随机整数 |
| `ui.param(key, def)` | 读参数（本地覆盖值优先，其次清单默认值） |
| `ui.log(msg)` / `ui.toast(msg)` | 日志 / 状态条 |
| `ui.foregroundPackage()` | 当前前台包名 |
| `ui.stop()` | 请求停止 |

脚本侧一律用兼容包装包一层（`waitLoad` / `smartBack` 不存在时回退），避免脚本包挑壳版本。

---

## 7. 快手脚本（v20）

### 7.1 前提
脚本假定启动时**已经停在快手任务页**。从首页进任务中心的导航没实现——这是已知缺口。

### 7.2 参数
| key | 含义 | 现值 |
|---|---|---|
| `rounds` | 每日轮数上限 | 120 |
| `interval` | 轮间隔（脚本不读，**已失效**） | 6 |
| `closeAd` | 自动关广告 | true |
| `watchOnly` | 只看广告任务 | false |
| `clickTexts` | 点击文本，`\|` 分隔 | 用户本地填了「免费阅读」 |

参数默认值在云端清单，**用户改的值存本地 `qiao_params`，不写回云端**，所以别拿云端清单判断用户实际配了什么。

### 7.3 流程要点
- 认界面靠 `snap()`：每轮抄一份全屏清单，避免每秒重复遍历整棵树卡死
- 三种奖励弹窗：普通（领取奖励 / 放弃奖励）、付费（点击看5秒并付费 / 领取额外奖励）、付费极速版（领取额外金币 + 只有右上 `close_view`）
- 「领取额外奖励」不含子串「领取奖励」，用 `contains` 判断会漏
- `isBtnText()`：必须关键词开头、≤10 字、无标点、不含「点击」「上滑」、控件高 ≤220。**这是被坑出来的**：广告卡说明文「这部剧有毒。五分钟入迷。点击继续观…」曾被当成「继续观看」按钮点，坐标正压「免费阅读」，直接误入小说页
- 落地页识别：`阅读原文` / `目录·共` / `第N章` / `看视频免广告` / `上滑继续观看视频`，最多往外退 8 次
- 上滑浏览落地页 3~8 次，每次滑完等 5~10 秒
- 直播间广告（v25 起，用户明确要求）：只在刚点开广告的头 20 秒内判定，命中 `说点什么 / 去下载再得 / 热门下载 / 拆大奖 / 热卖推荐榜 / 直播回放 / 去抢购 / 街机游戏第 / 游戏频道` 中任意两个 → 判定为直播间，这条链一直按直播间处理（`liveMode`），不走倒计时/停留/点卡片
- 直播间退出弹窗（v26）：按返回会弹「再看11秒 得XX金币 / 继续观看 / 放弃奖励 / 换一个」。**必须点「放弃奖励」，绝不能点「继续观看」**——点继续观看会被带回直播间，永远退不出来。点完再退，最多 4 次
- **教训**：识别只用用户给过的真实控件树里的文字，不猜页面
- 所有返回动作统一 `backStep()` = 退之前若已在任务页就不退 + 退一步 + 等 3~5 秒 + 退之后若是任务页就停手。**终点只有任务页一个，靠它自己的真实节点判断**
- 教训：不要靠猜关键词造「直播间识别」「首页识别」。首页没有任何节点样本，识别出来也没有后续动作（从首页进任务中心没实现），纯废逻辑，v22 加过、v23 已全部删除
- `clickTexts` 的点击（v24 按用户明确要求定的顺序）：
  - 顺序：金币到账 → **先随机停 0~30 秒** → 停留结束再点「点击文本」→ 关广告
  - 只点一次，不重试
  - 命中：同一关键词命中多个节点时取**面积最大**的（卡片上「免费阅读」既有灰标签又有大按钮，按遍历顺序会点到标签），在 bounds 内**随机取点**
  - 校验：点完等 0.9~1.4 秒重抄清单，卡片还在原位且没出现落地页特征 → 判定这次没点动，继续重试
  - 每次扫描必打日志：`第N次扫：扫了X个文字节点，没有…` / `第N次扫：命中「…」[x1,y1][x2,y2]，点进去` / `点了没反应，卡片还在原位`
  - **不能再有的写法**：`closeTries === 0` 当锁（关过一次就永不点）、命中一次就把标记封口（晚渲染就永远点不到）、点一下不校验就当成功
- 卡死判定：连续 30 秒什么都认不出 + 8 分钟兜底；连续 3 轮失败才停

---

## 8. 踩过的坑（现象 → 根因 → 修法）

| 现象 | 根因 | 修法 / 版本 |
|---|---|---|
| 壳一启动就 `NoClassDefFoundError: java.beans` | `Context.javaToJS` | 全改手写 `BaseFunction`，0.4.x |
| 脚本第一句就判"不在快手"退出 | 脚本启动前 App 还没切到前台 | 先 `launchApp(pkg)` + 延时 |
| 0.4.5 一条 Toast 都看不到 | Android 11+ 拦后台 Toast | 改悬浮窗 `FloatStatus` |
| 更新进度条从 0 直接冲 100，或一直灰色 | 只认 HTTP `Content-Length` 当分母，服务器不给就是 0 | 用清单 `size` 当分母，0.4.8 |
| 下载 100% 卡在"下载中"装不上 | `Net.download` 收满数据仍等服务器关连接，永久阻塞 | `done >= total` 立即 break，`readTimeout` 20s，`SocketTimeoutException` 当 EOF，0.4.8 |
| 修好的更新机制装在用户下不下来的包里（死结） | 死循环：要用新版才能修下载 | 浏览器手动打开固定直链装一次，之后走应用内更新 |
| 回主界面时无障碍已被系统关掉 | 没有前台服务，进程随时被清 | 0.5.1 `KeepAliveService` + 无障碍巡检 |
| 点「免费阅读」后状态条"没认出界面"干等 | 脚本只认任务页/广告页/弹窗，落地页一个特征都不匹配 | v18 加落地页档 + 最多退 8 次 |
| 误点「继续观看」，进了小说页 | 广告卡说明文字被当成按钮 | v19 `isBtnText()` 严格判定 |
| 「免费阅读」经常不点直接关广告 | 三道锁：`closeTries===0`（关过一次就永不点）、命中一次即封口（卡片晚渲染就永远点不到）、点一下不校验；且 `继续观看` 换新广告时计数不清零 | v21 去掉 closeTries 锁、扫 3 次不封口、点完验跳转、新广告计数全清零 |
| 残留 3 秒时脚本先点了、状态条随后消失 | 脚本已跳走并正常结束，旧逻辑 6 秒自动收 | 0.5.3 状态条结束常驻；v20 明确点击时机 |
| 脚本一出错整个停 | 串行流程 + 未捕获异常杀线程 + 无兜底；坏坐标丢给 `dispatchGesture` 抛异常 | 0.5.2 自动重启；0.5.3 坐标校验 |
| 开完无障碍要按 3 次返回才回壳 | 系统设置是独立任务栈，层级随厂商变 | 0.5.4 `AccessibilityEntry` 拉回主界面 |
| raw 大文件匿名下载 403 | Gitee raw 对匿名大文件限流 | APK 走 Release 固定直链，别试 raw |

---

## 9. 发版 / 上传流程

### 9.1 壳发版
```bash
cd /home/user/Doubao/chats/38458479133479682/zidong_qiao
export JAVA_HOME=/home/user/toolchain/jdk17
export ANDROID_HOME=/home/user/toolchain/sdk
./fabao.sh 0.5.5 "这次改了什么"
```
7 步：versionCode 自增 → 编译 → 算 md5/字节 → 放 dist/apk 并删旧包 → 更新清单 shell 段 → 推 main 和 dist → 替换 Release 固定附件。
发完旧版打开会弹更新提示，这是正常现象。

### 9.2 脚本上传（不发版）
```bash
# 1. 打包（包内只有一个 main.js）
cd app/src/main/assets/scripts/kuaishou && zip -q -X /tmp/kuaishou-21.zip main.js
# 2. POST 上传到 dist/scripts/，body 单行 JSON：{"content": base64, "message": ..., "branch": "dist"}
# 3. GET manifest.json 拿 sha → 改 projects[kuaishou].script 的 ver/url/md5 → PUT（必须带 sha）
```
注意：`POST` 新建返回 201；改已有文件必须 `PUT` 且带 `sha`，否则 400。

### 9.3 工具链
| 项 | 路径 |
|---|---|
| JDK 17 | `/home/user/toolchain/jdk17` |
| Android SDK | `/home/user/toolchain/sdk` |
| Gradle 8.2 | `/home/user/toolchain/gradle-8.2/bin/gradle` |
| 编译命令 | `gradle assembleDebug --no-daemon -q` |

版本矩阵：AGP 8.2.2 / Kotlin 1.9.22 / Compose Compiler 1.5.8 / BOM 2024.02.00 / minSdk 24 / target 34。

---

## 10. 当前待办

**脚本侧**
- 抖音项目脚本完全没写（`script.url` 空、ver 1）
- 快手从首页进入任务中心的导航没实现
- dist 的 `scripts/` 现状：`kuaishou-30.zip`（线上）+ `kuaishou-29.zip`（回退点）。**以后每次传新脚本包顺手删更老的，只留两个**

**壳侧**
- **【待修·2026-12-05 记】`screenOf()` 的"在屏幕上"判定和快手窗口坐标不在同一空间**：实测 dump `screen=1080x2253`，窗口 `[0,0][1080,2376]`，差 123px。壳用 `displayMetrics.heightPixels`(2253) 判 `y1 < sh`，快手底部栏整条（2241~2355，含「说点什么...」[192,2269][390,2326]、点赞、礼物）全被判成 `on:false` 跳过。当前只在脚本里给「说点什么」开了例外（不看 `on`，v30）。彻底修法：壳侧改用窗口实际 bounds（root.window 的可见区域）判断，**要发 0.5.6**。用户 2026-12-05 明确说"这个先记着"，暂不动。
- `todayRuns` 恒为 0（控制台的"今日轮数"没接真数据）
- `SignatureVerifier` 没有实现，脚本验签字段 `sig` 一直空
- 「再看1个 最高领3000金币」弹窗当前按"点掉继续看（最多 5 次）"跑，用户没明确说要不要改成直接关
- 短剧解锁弹窗（`+1`/`本次已成功解锁`/`继续解锁`/`回到剧集`）已实现：点「回到剧集」再继续往外退，最多 5 轮；「继续解锁」绝不点
- 关广告后弹的 `#award_video_exit_dialog`（`下载并体验20秒 额外领5000金币`/`去完成任务`/`放弃奖励`）已实现：点「放弃奖励」，「去完成任务」绝不点

**运维**
- 用户一直没说手机品牌（小米/OPPO/vivo/荣耀），厂商后台白名单没配
- 无障碍被系统关掉只能人工重开，这点没法用代码解决

---

## 11. 真机自测清单

改完任何东西，按这个顺序验一遍：

1. 装新壳，打开，看清单能不能拉下来、版本号对不对
2. 手动打开无障碍开关 → 是否自动回主界面（0.5.4 起）
3. 快手停在任务页 → 壳里点开始
4. 看状态条：绿点在跑、文案在变
5. 走完一轮：金币到账 → 是否立刻打印"已点开免费阅读" → 上滑浏览 → 退回来 → 关广告 → 下一轮
6. 故意制造异常（杀掉无障碍、手动退出快手），看是否按规矩停/重启，状态条是否留在屏幕上说明原因
7. 每轮结束看日志页，有异常就把右上「复制」的日志整段发出来

---

## 12. 快手术语与坐标（1080 宽，实测）

| 元素 | 标识 |
|---|---|
| 倒计时 | `#video_countdown` text="17s后可领取1095金币" |
| 领取完成 | `已成功领取1095金币` |
| 关闭按钮推算 | 「已成功领取」文本右缘 + 行高×0.55（实测命中 `(563,186)`、`(566,186)`） |
| 广告根 | `#award_video_root_view` |
| 小说落地页 | `第2章`、`目录·共20章`、`阅读原文`、顶部「免｜看视频免广告」、底部"上滑继续观看视频" |
| 挽留弹窗 | 标题「别走！精品好书任你挑」，按钮「坚持离开」（要点）/「换一批」（绝不点） |
| 广告卡（引流） | 「4200万数字游民中年逆袭赚翻4」「热门推荐 不要错过」「这部剧有毒。五分钟入迷。点击继续观…」+ 紫/橙按钮「免费阅读」 |
| 换皮弹窗 | 「再看1个 最高领3000金币」+「领取奖励」+ 右上 × |

屏幕高度见过 2276 / 2283 / 2376 三种，**坐标不要硬编码，按文本或比例算**。

---

## 13. 用户的明确偏好（别再犯）

- 已接受：Gitee 唯一分发源、公开仓、Release 固定直链、脚本热更不发版、`|` 分隔点击文本、状态条左下角、前台服务常驻通知、自动重启最多 2 次
- 已否决：坚果云 WebDAV、dex 热更 / 插件化、Kotlin Scripting、用大模型判断页面、每轮开头滑回列表顶、状态条放右上、含糊结论
- 沟通：先说结论、再说依据、最后说遗留；方案有取舍直说；改代码前先问一句"做吗"，说"做"才动手
