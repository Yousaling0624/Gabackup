# Gabackup 开发规范

> 本文件是仓库唯一的开发规范，适用于人类和所有 AI Agent。
> `CLAUDE.md` 是 Claude Code 的入口；规则冲突时以本文件为准。

## 1. 项目范围

- `app/`：Android 客户端（Kotlin + Compose）。
- `app/native/`：Go 编写的 `libackupnext_native.so`（restic + 进程内 rclone），由 Gradle 的 `buildNative_*` 编译。
- `hidden-api/`：隐藏 API 的编译期 stub（`compileOnly`，不进 APK）。
- `scripts/`：本地排错脚本，不参与 APK 构建。
- `app/build/`、`app/src/main/jniLibs/`、APK、keystore 都是生成物或敏感文件，不要提交。

## 2. 标准工作流

1. 读相关代码，确认现有实现方式，只改必要文件，不夹带无关重构。
2. 可测试的纯逻辑必须补单元测试（`app/src/test/**`）。
3. 本地验证（需要 JDK 21、Android SDK/NDK、Go 1.26）：

   ```bash
   ./gradlew :app:testDebugUnitTest -PnativeAbis=arm64-v8a
   ./gradlew :app:assembleDebug
   ```

   WSL/Windows 环境按仓库现有的 SDK/NDK 配置执行。验证失败不要提交。

4. 提交前 `git status` 确认只有预期文件。
5. 完成后直接 commit 并 push `origin/master`，无需询问或等待用户指示（已长期授权）。
   push 命中构建路径后，CI 会自动构建并发布 Release。

**验证失败时不要提交。** 先修复；修不好就如实说明失败项和原因。不要用 `--no-verify`、
跳过测试、删测试或改 CI 阈值来「通过」。

## 3. 版本与发布（重要）

- **不要手动升版本号、打 tag、发 Release。**
- `.github/workflows/release.yml` 在每次 push `master` 命中 `app/**`、`hidden-api/**`、
  Gradle、`scripts/**` 或工作流/脚本路径时：
  1. 生成 `versionName = 0.1.<GITHUB_RUN_NUMBER>`、`versionCode = 1000000 + GITHUB_RUN_NUMBER`；
  2. 跑单元测试、`assembleRelease`，用 GitHub Secrets 里的 keystore 签名（没有则回退 debug 签名）；
  3. 上传 `Gabackup-<version>.apk` + `.sha256`；
  4. 用 commit 生成 release notes，创建/更新 GitHub Release `v0.1.<run_number>`。
- `versionCode` 基线 1000000 是为了盖过历史版本 1.7.3（10703），避免 Android 拒绝降级安装。
  删除/重建工作流会让 run_number 归零，届时需要调高这个基线。
- 纯文档改动不命中路径，不会发版；不要为了发版去改无关文件。
- PR 只跑 `.github/workflows/ci.yml`（单元测试 + debug APK），不发版。
- 签名密钥只放在 GitHub Secrets：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、
  `KEY_PASSWORD`。仓库里绝不能出现 keystore / 密码。
- **已用于发版的签名密钥不得更换。** 当前 Secrets 里的 keystore 与历史版本（v1.7.2 及之后）
  证书一致；更换 keystore 会让所有老用户无法覆盖安装，必须同时提供迁移方案（先卸载或数据迁移）。

## 4. Commit message 规范

Release notes 直接从 commit 生成，所以 commit 就是发布说明：

- 使用 Conventional Commits：`feat:`、`fix:`、`perf:`、`refactor:`、`docs:`、`ci:`、
  `build:`、`chore:` 等。
- 标题写用户能看懂的变化，不要写「修改代码」「update」。
- 正文用 `-` 列表写具体改动；单 commit 发版时正文会原样进入 Release notes。
- 多 commit 时脚本按类型归类。
- 不要写版本号；不要提交生成物（APK、`jniLibs/`、keystore）。
- Agent 如果支持署名，Claude Code 固定用 `Co-Authored-By: Claude Code <noreply@anthropic.com>`。

## 5. 安全与隐私

- 仓库里绝不能出现 API Key、Cookie、keystore、`.env`、签名密码。示例用占位符。
- 内置 AList 的 OpenList 包必须校验 MD5 后再使用。
- 日志里不要出现用户凭据；远程仓库密码等敏感信息按现有方式处理。

## 6. 提交前自查清单

- [ ] 只改了必要文件；没有提交 `jniLibs/`、APK、keystore
- [ ] `./gradlew :app:testDebugUnitTest -PnativeAbis=arm64-v8a` 通过
- [ ] 新纯逻辑有测试；没有删/跳过测试
- [ ] 没有手改版本号、tag、Release
- [ ] commit 标题/正文可直接作为 Release notes
- [ ] 没有把 API Key / 签名密码写进代码或日志
