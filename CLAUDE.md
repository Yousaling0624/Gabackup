# 项目约定

- 提交改动后直接 `git push` 到 `origin/master`，无需等待用户手动指令。
- GitHub Actions 只在推送版本 tag（`v1.2.3` / `1.2.3`）或手动触发 `workflow_dispatch` 时构建 APK 并发布 Release；普通分支 push 不会触发构建。
