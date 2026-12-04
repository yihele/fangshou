#!/usr/bin/env bash
#
# 一键发版
#
#   ./fabao.sh 0.3.0 "接入脚本运行时"
#
# 做完这些事：
#   1. versionCode 自动 +1，versionName 改成你给的
#   2. 编译 debug 包
#   3. 算 md5 和字节数
#   4. 把包放进 dist 分支的 apk/ 目录，删掉旧包
#   5. 更新 manifest.json 的 shell 段（地址、校验、版本、说明）
#   6. 推 main 和 dist 两个分支
#
# dist 分支只放分发文件：manifest.json、apk/、scripts/、memories/
# 源码一律留在 main，不放 dist（不然每次发版仓库都要翻一倍）
#
set -euo pipefail

cd "$(dirname "$0")"
ROOT="$(pwd)"

if [ $# -lt 1 ]; then
    echo "用法: ./fabao.sh <版本名> [更新说明]"
    echo "例:   ./fabao.sh 0.3.0 \"接入脚本运行时\""
    exit 1
fi

VERSION_NAME="$1"
NOTES="${2:-}"
REPO="yihele/fangshou"
DIST_BRANCH="dist"
APK_NAME="fangshou-${VERSION_NAME}.apk"
WORKTREE="/tmp/fangshou_dist"

# ---- 令牌：只从本机 local.properties 取，绝不进仓库 ----
TOKEN="$(grep -E '^gitee\.token=' local.properties 2>/dev/null | cut -d= -f2- || true)"
if [ -z "$TOKEN" ]; then
    echo "错误：local.properties 里没有 gitee.token"
    exit 1
fi
PUSH_URL="https://yihele:${TOKEN}@gitee.com/${REPO}.git"

# ---- 1. 版本号 ----
CUR_CODE="$(grep -oE 'versionCode = [0-9]+' app/build.gradle.kts | head -1 | grep -oE '[0-9]+')"
NEW_CODE=$((CUR_CODE + 1))
sed -i "s/versionCode = ${CUR_CODE}/versionCode = ${NEW_CODE}/" app/build.gradle.kts
sed -i "s/versionName = \"[^\"]*\"/versionName = \"${VERSION_NAME}\"/" app/build.gradle.kts
echo "[1/6] 版本 ${VERSION_NAME} / versionCode ${NEW_CODE}（原 ${CUR_CODE}）"

# ---- 2. 编译 ----
export JAVA_HOME=/home/user/toolchain/jdk17
export ANDROID_SDK_ROOT=/home/user/toolchain/sdk
echo "[2/6] 编译中…"
/home/user/toolchain/gradle-8.2/bin/gradle assembleDebug --no-daemon -q

SRC="${ROOT}/app/build/outputs/apk/debug/app-debug.apk"
if [ ! -f "$SRC" ]; then
    echo "错误：编译产物不存在 $SRC"
    exit 1
fi
MD5="$(md5sum "$SRC" | cut -d' ' -f1)"
SIZE="$(stat -c%s "$SRC")"
echo "[3/6] 包 ${SIZE} 字节  md5 ${MD5}"

# ---- 3. 准备 dist 工作区 ----
git worktree remove "$WORKTREE" --force 2>/dev/null || true
git worktree prune
git worktree add "$WORKTREE" "$DIST_BRANCH" 2>/dev/null

# 清掉源码等不该出现在 dist 的东西，只留分发文件
find "$WORKTREE" -mindepth 1 -maxdepth 1 \
    ! -name '.git' ! -name 'manifest.json' ! -name 'apk' \
    ! -name 'scripts' ! -name 'memories' -exec rm -rf {} + 2>/dev/null || true

mkdir -p "$WORKTREE/apk" "$WORKTREE/scripts" "$WORKTREE/memories"
rm -f "$WORKTREE"/apk/*.apk
cp "$SRC" "$WORKTREE/apk/$APK_NAME"
echo "[4/6] 包已放入 dist/apk/$APK_NAME"

# ---- 4. 更新清单 ----
export APK_URL="https://gitee.com/${REPO}/raw/${DIST_BRANCH}/apk/${APK_NAME}"
export MD5 SIZE NEW_CODE VERSION_NAME NOTES
(
    cd "$WORKTREE"
    [ -f manifest.json ] || echo '{"shell":{},"projects":[]}' > manifest.json
    python3 - <<'PY'
import json, os
path = "manifest.json"
with open(path, encoding="utf-8") as f:
    m = json.load(f)
m["shell"] = {
    "versionCode": int(os.environ["NEW_CODE"]),
    "versionName": os.environ["VERSION_NAME"],
    "url": os.environ["APK_URL"],
    "md5": os.environ["MD5"],
    "size": int(os.environ["SIZE"]),
    "notes": os.environ["NOTES"],
    "force": False,
}
with open(path, "w", encoding="utf-8") as f:
    json.dump(m, f, ensure_ascii=False, indent=2)
    f.write("\n")
print("      清单 shell 段已更新，项目数:", len(m.get("projects", [])))
PY
)
echo "[5/6] 清单已更新"

# ---- 5. 推 dist ----
(
    cd "$WORKTREE"
    git add -A
    git commit -q -m "dist: ${VERSION_NAME}" || echo "      dist 无变更"
    git push -q "$PUSH_URL" "$DIST_BRANCH"
)
git worktree remove "$WORKTREE" --force 2>/dev/null || true
git worktree prune
echo "[6/6] dist 已推送"

# ---- 6. 推 main ----
git add -A
git commit -q -m "发版 ${VERSION_NAME}：${NOTES}" || echo "main 无变更"
git push -q "$PUSH_URL" main

echo
echo "完成。"
echo "  版本    ${VERSION_NAME} (versionCode ${NEW_CODE})"
echo "  大小    ${SIZE} 字节"
echo "  md5     ${MD5}"
echo "  下载    ${APK_URL}"
echo
echo "注意：已装的旧版本打开后会在启动时比对到 versionCode ${NEW_CODE}，弹出更新提示。"