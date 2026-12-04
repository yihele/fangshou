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
echo "[1/7] 版本 ${VERSION_NAME} / versionCode ${NEW_CODE}（原 ${CUR_CODE}）"

# ---- 2. 编译 ----
export JAVA_HOME=/home/user/toolchain/jdk17
export ANDROID_SDK_ROOT=/home/user/toolchain/sdk
echo "[2/7] 编译中…"
/home/user/toolchain/gradle-8.2/bin/gradle assembleDebug --no-daemon -q

SRC="${ROOT}/app/build/outputs/apk/debug/app-debug.apk"
if [ ! -f "$SRC" ]; then
    echo "错误：编译产物不存在 $SRC"
    exit 1
fi
MD5="$(md5sum "$SRC" | cut -d' ' -f1)"
SIZE="$(stat -c%s "$SRC")"
echo "[3/7] 包 ${SIZE} 字节  md5 ${MD5}"

# ---- 3. 准备 dist 工作区 ----
git worktree remove "$WORKTREE" --force 2>/dev/null || true
git worktree prune
# 远端 dist 可能被 API 或别的机器直接改过，先把本地 dist 对齐，
# 否则下面推送会被拒（non-fast-forward）
git fetch -q "$PUSH_URL" "$DIST_BRANCH" 2>/dev/null || true
git branch -f "$DIST_BRANCH" FETCH_HEAD 2>/dev/null || true
git worktree add "$WORKTREE" "$DIST_BRANCH" 2>/dev/null

# 清掉源码等不该出现在 dist 的东西，只留分发文件
find "$WORKTREE" -mindepth 1 -maxdepth 1 \
    ! -name '.git' ! -name 'manifest.json' ! -name 'apk' \
    ! -name 'scripts' ! -name 'memories' -exec rm -rf {} + 2>/dev/null || true

mkdir -p "$WORKTREE/apk" "$WORKTREE/scripts" "$WORKTREE/memories"
rm -f "$WORKTREE"/apk/*.apk
cp "$SRC" "$WORKTREE/apk/$APK_NAME"
echo "[4/7] 包已放入 dist/apk/$APK_NAME"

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
echo "[5/7] 清单已更新"

# ---- 5. 推 dist ----
(
    cd "$WORKTREE"
    git add -A
    git commit -q -m "dist: ${VERSION_NAME}" || echo "      dist 无变更"
    git push -q "$PUSH_URL" "$DIST_BRANCH"
)
git worktree remove "$WORKTREE" --force 2>/dev/null || true
git worktree prune
echo "[6/7] dist 已推送"

# ---- 6. 推 main ----
git add -A
git commit -q -m "发版 ${VERSION_NAME}：${NOTES}" || echo "main 无变更"
git push -q "$PUSH_URL" main

# ---- 7. 更新 Gitee Release 的固定附件 ----
# tag 固定叫 latest，附件固定叫 fangshou.apk，
# 每次删旧的传新的，外部分享地址就永远指向最新包：
#   https://gitee.com/${REPO}/releases/download/latest/fangshou.apk
REPO_API="https://gitee.com/api/v5/repos/${REPO}"
FIXED_TAG="latest"
FIXED_FILE="fangshou.apk"
echo "[7/7] 更新 Release 固定附件"

REL_ID="$(curl -s -H "Authorization: Bearer ${TOKEN}" \
    "${REPO_API}/releases/tags/${FIXED_TAG}" \
    | python3 -c "import json,sys
try:
    print(json.load(sys.stdin).get('id','') or '')
except Exception:
    print('')" 2>/dev/null || true)"

if [ -z "$REL_ID" ]; then
    echo "      Release ${FIXED_TAG} 不存在，先创建"
    REL_ID="$(curl -s -X POST -H "Authorization: Bearer ${TOKEN}" \
        -H "Content-Type: application/json" \
        -d "{\"tag_name\":\"${FIXED_TAG}\",\"name\":\"最新版\",\"body\":\"固定入口，永远指向最新安装包\",\"target_commitish\":\"${DIST_BRANCH}\",\"prerelease\":false}" \
        "${REPO_API}/releases" \
        | python3 -c "import json,sys; print(json.load(sys.stdin).get('id',''))" 2>/dev/null || true)"
fi

if [ -z "$REL_ID" ]; then
    echo "      警告：Release 创建失败，固定直链没更新（不影响 dist 分支）"
else
    # 删掉同名旧附件
    OLD_IDS="$(curl -s -H "Authorization: Bearer ${TOKEN}" \
        "${REPO_API}/releases/${REL_ID}/attach_files" \
        | python3 -c "import json,sys
try:
    data=json.load(sys.stdin)
except Exception:
    data=[]
for a in data:
    if a.get('name')=='${FIXED_FILE}':
        print(a['id'])" 2>/dev/null || true)"

    for aid in $OLD_IDS; do
        curl -s -o /dev/null -X DELETE -H "Authorization: Bearer ${TOKEN}" \
            "${REPO_API}/releases/${REL_ID}/attach_files/${aid}" || true
        echo "      已删旧附件 ${aid}"
    done

    # 传新的，文件名固定
    cp "$SRC" "/tmp/${FIXED_FILE}"
    ATT_URL="$(curl -s -X POST -H "Authorization: Bearer ${TOKEN}" \
        -F "file=@/tmp/${FIXED_FILE}" \
        "${REPO_API}/releases/${REL_ID}/attach_files" \
        | python3 -c "import json,sys; print(json.load(sys.stdin).get('browser_download_url',''))" 2>/dev/null || true)"

    if [ -n "$ATT_URL" ]; then
        echo "      固定直链已更新：$ATT_URL"
    else
        echo "      警告：附件上传失败，固定直链仍是上一版"
    fi
fi

echo
echo "完成。"
echo "  版本    ${VERSION_NAME} (versionCode ${NEW_CODE})"
echo "  大小    ${SIZE} 字节"
echo "  md5     ${MD5}"
echo "  清单    ${APK_URL}"
echo "  固定直链 https://gitee.com/${REPO}/releases/download/${FIXED_TAG}/${FIXED_FILE}"
echo
echo "注意：已装的旧版本打开后会在启动时比对到 versionCode ${NEW_CODE}，弹出更新提示。"