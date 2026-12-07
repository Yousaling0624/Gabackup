#!/usr/bin/env bash
# 根据「上一个 tag..HEAD」的 commit 自动生成 Release notes。
# 用法：release-notes.sh <tag> <output>
set -euo pipefail

tag="${1:?用法: release-notes.sh <tag> <output>}"
out="${2:?用法: release-notes.sh <tag> <output>}"
repo="${GITHUB_REPOSITORY:-}"
version="${tag#v}"
signed="${SIGNED:-release}"

# 优先找上一个 v0.1.* tag；第一次从旧版本线切换过来时，退回任意最近的 tag，
# 这样首个 0.1.x Release 仍能列出「1.7.2 之后」的完整变更。
prev="$(git describe --tags --abbrev=0 --match 'v0.1.*' 2>/dev/null \
  || git describe --tags --abbrev=0 2>/dev/null || true)"
if [ "$prev" = "$tag" ]; then
  prev="$(git describe --tags --abbrev=0 "${tag}^" 2>/dev/null || true)"
fi

if [ -n "$prev" ]; then
  range="${prev}..HEAD"
  compare="https://github.com/${repo}/compare/${prev}...${tag}"
else
  range="HEAD~1..HEAD"
  compare="https://github.com/${repo}/commits/${tag}"
fi

# 初始 commit / 浅克隆等情况下没有 HEAD~1
if ! git rev-parse "${range%%..*}" >/dev/null 2>&1; then
  range="HEAD"
fi

count="$(git rev-list --count --no-merges "$range")"
strip_prefix() {
  # Conventional Commits: "fix(scope)!: ..." / 兼容中文前缀 "Android：..."
  sed -E 's/^[A-Za-z]+(\([^)]*\))?!?:[[:space:]]*//; s/^(Android|CI|文档|Docs)[[:space:]]*[：:][[:space:]]?//'
}

{
  echo "## Gabackup v${version}"
  echo

  if [ "$count" -le 1 ]; then
    subject="$(git log "$range" -1 --pretty=format:'%s' | strip_prefix)"
    body="$(git log "$range" -1 --pretty=format:'%b' \
      | sed -E '/^[Cc]o-[Aa]uthored-[Bb]y:/d' \
      | sed -E 's/[[:space:]]+$//' \
      | sed '/^$/d')"
    echo "### ${subject:-本次构建}"
    echo
    if [ -n "$body" ]; then
      echo "$body"
      echo
    fi
  else
    declare -A TITLE=(
      [feat]="新功能" [fix]="修复" [perf]="性能" [refactor]="重构"
      [style]="样式" [docs]="文档" [test]="测试" [build]="构建"
      [ci]="CI" [chore]="杂项" [revert]="回滚"
    )
    declare -A BUCKET=()
    while IFS= read -r subject || [ -n "$subject" ]; do
      [ -n "$subject" ] || continue
      type="other"
      if [[ "$subject" =~ ^([A-Za-z]+)(\([^\)]*\))?!?:[[:space:]]*(.+)$ ]]; then
        cand="$(printf '%s' "${BASH_REMATCH[1]}" | tr '[:upper:]' '[:lower:]')"
        case "$cand" in
          feat|fix|perf|refactor|style|docs|test|build|ci|chore|revert)
            type="$cand"
            subject="${BASH_REMATCH[3]}"
            ;;
        esac
      else
        # 中文前缀（Android：/ CI：/ 文档：）没有类型，只去掉前缀
        subject="$(printf '%s' "$subject" | strip_prefix)"
      fi
      BUCKET[$type]+="- ${subject}"$'\n'
    done < <(git log "$range" --no-merges --pretty=format:'%s')

    for t in feat fix perf refactor style docs test build ci chore revert; do
      if [ -n "${BUCKET[$t]:-}" ]; then
        echo "### ${TITLE[$t]}"
        echo
        printf '%s' "${BUCKET[$t]}"
        echo
      fi
    done
    if [ -n "${BUCKET[other]:-}" ]; then
      echo "### 其他"
      echo
      printf '%s' "${BUCKET[other]}"
      echo
    fi
  fi

  echo "### 安装"
  echo
  echo "- \`Gabackup-${version}.apk\`（arm64-v8a）"
  echo "- 校验：\`Gabackup-${version}.apk.sha256\`"
  if [ "$signed" = "release" ]; then
    echo "- 使用仓库配置的签名密钥，签名与旧版本一致，可直接覆盖安装。"
  else
    echo "- 仓库未配置签名 secrets，本次 APK 使用 debug 签名：可以安装，但不能覆盖正式签名的旧版本，需要先卸载。"
  fi
  echo
  if [ -n "$repo" ]; then
    echo "[查看完整对比](${compare})"
  fi
} >"$out"
