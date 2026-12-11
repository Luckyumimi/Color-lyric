# Repository Guidelines

## Project Structure

The user-facing name is Color lyric; this checkout is TerraMoor. The public application ID is `io.github.luckyumimi.terramoor`. It is a Kotlin Android/LSPosed module for the ColorOS media capsule. The settings UI has four tabs: Home, Tuning, Lyrics, and About.

## UI Upstream

Use only `suqi8/coui` (branch `coui17`, Maven group `io.github.suqi8.coui.kmp`) for COUI components. Do not add ItosEO COUI-Kit (`io.github.itoseo`, `com.itos.coui`) or another look-alike UI kit. Follow `.claude/skills/coui-app/SKILL.md` and its `references/` before changing UI. Keep the official component defaults and wire progressive top-bar blur through the page backdrop. Update the installed skill alongside COUI upgrades.

TerraMoor is a single-module Android app for ColorOS 17. Under `app/src/main/java/shop/terramoor/github/io/`, `settings/` owns COUI, provider discovery, preview, and backup. `lyrics/` parses playback metadata and schedules line changes. `systemui/` resolves and draws into the native media capsule. `app/src/main/java/io/github/libxposed/service/` verifies the API 102 service caller. Xposed metadata lives in `app/src/main/resources/META-INF/xposed/`, and Android strings and drawables live in `app/src/main/res/`.

## Built-in Lyrics Development

The in-progress lyrics integration uses `settings/BuiltinLyricsPage.kt` and `settings/ManualLyricsSearch.kt` for configuration and manual search, and `lyrics/provider/` for external-source selection, SuperLyric reception, and Lyricon publication mapping. The HLE provider host in `third_party/hle-provider-host/` compiles into `:app`. Check `java_init.list`, `scope.list`, and `app/hle-provider-rules.pro` together when touching provider entry points or Release shrinking.

The development branch also contains network-backed lyric search and provider-pack downloads. Consult the built-in lyrics section of [the acceptance record](docs/acceptance.md#内置歌词获取开发分支2026-11-26) for the recorded request limits, fallback behavior, and device verification status. Review the current source and acceptance record alongside `HANDOFF.md`, which captures an earlier release baseline.

## Build and Test

Use Android SDK 37 and the wrapper’s JDK 25 toolchain. Run `./gradlew.bat` on Windows and `./gradlew` elsewhere.

- `:app:assembleLocalDebug :app:testLocalDebugUnitTest :app:lintLocalDebug` builds and checks the local APK.
- `:app:compileLocalDebugAndroidTestKotlin` compiles device tests. Use `:app:connectedLocalDebugAndroidTest` on a dedicated test device where the local debug package is allowed.
- `:app:assemblePublicRelease` builds the optimized, unsigned `io.github.luckyumimi.terramoor` APK. Sign outside Gradle using the release procedure in `docs/lsposed/submission.md`.

Use JUnit 4 with descriptive `*Test` classes. Test fresh defaults and old backup imports separately. Track actual hardware verification in `docs/acceptance.md`. Reuse successful checks when inputs are unchanged.

## 测试策略

- 测试策略：最低必要验证，不做过度测试。
- 测试与改动的风险、复杂度匹配。
- 文案、样式、配置、变量重命名和简单增删改查等改动不新增测试。
- 只为核心逻辑、关键业务路径和复杂边界条件编写测试。
- 纯展示逻辑、纯 getter/setter 以及强耦合实现细节的脆弱测试不编写。
- 改动范围较小时，只运行与改动直接相关的最小测试集。
- 重复场景使用参数化合并为一个用例，避免拆成多个相似测试。
- 每个测试都要断言具体返回值或状态变化；只断言常量、只测试 mock 本身或只验证不抛异常的测试应删除。
- 测试文件总量控制在核心代码的三分之一以内；超过时先精简测试。
- 实现稳定后再补充核心路径测试，开发早期保留必要的定点检查。
- 临时调试脚本和一次性测试产物在验证完成后删除。

## Implementation

Use four-space Kotlin indentation, `PascalCase` types, `camelCase` members, and `lower_snake_case` resources. Reuse COUI components, color surfaces, and haptic feedback. Keep `CapsuleSettings` as the source of defaults for the app and hook. Route writes through `TerraMoorApp` so SystemUI receives changes in order. Keep the SystemUI scope fixed. Check native signatures and view ownership before drawing. Resolve OEM view IDs by name and avoid model or firmware allowlists. Keep the LSPosed entry named in `java_init.list` under R8. Restore native presentation when disabled or detached. Keep lyric parsing, provider detection, and setting writes local. The manual update button is the only in-app network request path. Keep it in `settings/GitHubUpdates.kt`, with bounded timeouts and no automatic retries or model calls.

## Maintenance

Read `HANDOFF.md` if present. Fix reproducible bugs with targeted changes. Preserve OEM transitions, live settings, backups, and native restoration. Compare firmware, plugin contracts, and media ownership for device-specific reports. Use signed `io.github.luckyumimi.terramoor` on the maintainer's unlocked phone. Ask for an unlock if it locks. Do not capture screenshots from the maintainer's phone, including over ADB. Use an emulator or dedicated test device, and save verification screenshots under the local `captures/<version>/` directory, for example `captures/1.7.0/`. Choose local checks or CI per change and reuse matching evidence.

## Changes and Releases

Include before/after screenshots for visible changes when available from an allowed source. Keep APKs out of source commits, and keep signing keys, credentials, local settings, logs, and reference APKs out of Git. **禁止修改Readme**

## 提交信息

- 始终使用简体中文撰写提交信息。首行严格使用 `<emoji> <type>: <描述>`，描述简洁、准确、自然，避免“更新代码”“调整内容”等空话。
- 根据暂存改动的主要目的只选一种类型。允许的组合为 `✨ feat`、`🐛 fix`、`📝 docs`、`♻ refactor`、`⚡ perf`、`🧑‍💻 dx`、`🔨 workflow`、`🏷 types`、`🚧 wip`、`✅ test`、`🔨 build`、`👷 ci`、`❓ chore`、`⬆ deps`、`🔖 release`。
- 需要说明多项改动时，标题后空一行，正文按序号逐条换行。类型标记使用上述原文，其余提交文案使用简体中文。用户要求输出提交信息时，只输出最终提交信息，不附加解释或另列清单。
