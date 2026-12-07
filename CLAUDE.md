# 项目约定

完整开发规范见 [AGENTS.md](AGENTS.md)，动手前先读。

最低限度必须遵守：

- 提交改动后直接 `git push` 到 `origin/master`，无需等待用户手动指令。
- 不要手动升版本号、打 tag、发 Release：push `master` 命中构建路径后，CI 自动生成
  `0.1.<run_number>`（versionCode `1000000 + run_number`）并发布 Release。
- 纯文档改动不触发发版；验证失败不要提交。
- commit 使用 Conventional Commits（`feat:` / `fix:` / `ci:` / `docs:` …），正文用列表
  写具体改动；Release notes 直接由 commit 生成。
- 签名密钥只放 GitHub Secrets；仓库里不能出现 keystore / API Key / 密码。
