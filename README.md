# 放手

安卓自动化壳。壳固定不变，业务逻辑全部走脚本热更新——改选择器、改流程不需要重新装包。

## 结构

| 目录 | 内容 |
|---|---|
| `app/src/main/java/com/zidongqiao/shell/core/` | 数据模型、状态源、引擎/通道/验签三个接口 |
| `app/src/main/java/com/zidongqiao/shell/accessibility/` | 无障碍服务，执行层的原子能力 |
| `app/src/main/java/com/zidongqiao/shell/bridge/` | 暴露给脚本的 API |
| `app/src/main/java/com/zidongqiao/shell/ui/` | 控制台 / 脚本 / 日志 / 设置 |

详细说明见 [架构说明.md](架构说明.md)。

## 构建

需要 JDK 17 与 Android SDK 34。

```bash
./gradlew assembleDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。

## 分发

- 源码：本仓库主分支
- 脚本：`dist` 分支，只放 `manifest.json` 与各项目脚本目录，客户端按 commit 拉整包
- 凭据：私人令牌只存本地，不进仓库

## 状态

界面与架构已完成，无障碍执行层可用。脚本引擎、下载通道、验签为待实现接口，见 `core/Contract.kt`。