# LSPosed 首发准备

已核对 [官方提交说明](https://github.com/Xposed-Modules-Repo/submission) 和 [审核机器人源码](https://github.com/Xposed-Modules-Repo/submission/blob/master/src/index.ts)。

- 正式包 `io.github.luckyumimi.terramoor` 使用登录账号 `Luckyumimi` 对应的前缀。新 Issue 的标题为 `[submission] io.github.luckyumimi.terramoor`。机器人审批后会创建同名仓库并发送维护邀请。
- 发布仓库的描述为 `Color lyric · 流体云歌词`，仓库名仍是 `io.github.luckyumimi.terramoor`。上传同目录的 `SUMMARY` 与 `README.md`，不必上传源码。仓库主页指向 `Luckyumimi/Color-lyric`。
- 创建 Release 时同时上传已签名 APK。标题 `1.0`，标签 `1-1.0`，更新说明使用 `release-1.0.md`。仅替换已发布的附件不会触发标签更新。官方建议在全部要求满足三个工作日后仍未收录时反馈。

## 构建和签名

每次向 GitHub 推送分支后，`构建 Color lyric 安装包` 会自动编译推送后的分支版本。普通分支只上传 `Color-lyric-debug-v<versionName>`。推送到 `main` 或在 `main` 手动运行并通过 `release-signing` 环境审批后，还会编译并上传 `Color-lyric-release-v<versionName>`，保留 14 天。Artifact 和 APK 文件名都从 `app/build.gradle.kts` 的 `versionName` 生成；Actions 中的 Job 名称、步骤名称和摘要均为中文。

GitHub Actions 不保存明文密钥文件。仓库的 `release-signing` Environment 中配置以下 Secrets：

- `COLOR_LYRIC_KEYSTORE_BASE64`：`DebPlus-release.jks` 的 Base64 内容。
- `COLOR_LYRIC_STORE_PASSWORD`：keystore 密码。
- `COLOR_LYRIC_KEY_PASSWORD`：`debplus` 别名的密钥密码。
- `COLOR_LYRIC_SIGNER_CERT_SHA256`：DebPlus 公共证书的 SHA-256 指纹，可保留冒号。

签名任务只在 `main` 上运行时读取这些 Secrets。Runner 只在临时目录短暂写入 keystore，签名后立即删除；Action 会校验包名、签名证书和 16 KiB 对齐。不要把 Secrets 放入普通仓库变量、源码、Artifacts、Issue、日志或 Pull Request；同时为 `release-signing` 设置必需审批人，并保护 `main` 分支。

```powershell
.\gradlew.bat :app:assemblePublicRelease
```

产物为 `app/build/outputs/apk/public/release/app-public-release-unsigned.apk`。正式包统一用签名脚本。密钥固定为 `D:\Onedrive\文档\androidkey\DebPlus-release.jks`（别名 `debplus`），凭据固定从同目录的 `DebPlus-release-credentials.txt` 读取。签名后直接比对该目录中的公开证书 `Color-lyric-DebPlus-release-signer.pem`。缺文件、签名失败或证书不符时停止，不交付 APK，也不改用其他密钥。

```powershell
.\scripts\Sign-ColorLyricRelease.ps1 -BuildTools 'E:\AndroidStudio\sdk\build-tools\37.0.0' -OutputApk '.\build\apk\Color-lyric-release.apk'
.\scripts\Sign-ColorLyricRelease.ps1 -BuildTools 'E:\AndroidStudio\sdk\build-tools\37.0.0' -VerifyApk '.\build\apk\Color-lyric-release.apk'
```

GitHub 正式发布的 1.9.0 使用不同的证书，不能直接覆盖安装用 DebPlus 密钥签名的版本。需要迁移时，先通过应用内 JSON 导出设置，再卸载旧版、安装新版并导入。先在 PKX110 上验证播放、实时设置和停用恢复。本地调试包沿用 `shop.terramoor.github.io`，同一时段只启用一个模块包。正式 APK 保留用户指定的日语示例，公开附件上传前确认封面和歌词示例的分发权限。
