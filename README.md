# Color lyric

在 ColorOS 16 / 17 原生流体云中显示歌词的 LSPosed 模块。支持逐字高亮、双排歌词、封面着色和实时调整样式。

## 预览

| 双排歌词 + 翻译 | 单行歌词 |
| --- | --- |
| ![双排歌词 + 翻译](https://raw.githubusercontent.com/Luckyumimi/Color-lyric/main/docs/previews/capsule-preview.webp) | ![单行歌词](https://raw.githubusercontent.com/Luckyumimi/Color-lyric/main/docs/previews/capsule-preview-single-line.webp) |

| 双排原文（当前句 + 下一句） | 关闭着色（双排翻译） |
| --- | --- |
| ![双排原文（当前句 + 下一句）](https://raw.githubusercontent.com/Luckyumimi/Color-lyric/main/docs/previews/capsule-preview-two-line-lyrics.webp) | ![关闭着色（双排翻译）](https://raw.githubusercontent.com/Luckyumimi/Color-lyric/main/docs/previews/capsule-preview-tint-off.webp) |

## 安装

1. 从 [Releases](https://github.com/Luckyumimi/Color-lyric/releases) 下载并安装 APK。
2. 在 LSPosed 启用 Color lyric，勾选「系统界面」和「系统框架」，然后重启手机。
3. 在「首页」开启流体云歌词，在「歌词」选择获取方式，在「调整」设置显示样式。 HDR 高亮可在文字设置中开启，并在屏幕有 HDR 亮度余量时提亮当前歌词。

「歌词」支持内置联网取词、LyricInfo、词幕和 SuperLyric，也可手动搜索、管理缓存及配置 AI 翻译。各方式的启用条件见[歌词获取方式比较](docs/歌词获取方式比较.md)。

ColorOS 16 的息屏（AOD）歌词沿用「调整 → 歌词排版 → 歌词对齐」设置，主歌词、翻译和下一行均支持居中或左对齐。

「调整 → 流体云布局 → 摄像头避让间距（每侧）」可设置 0–8dp 的额外留白，默认 0dp 沿用原有效果，连续与整字避让共用该值；真全面屏开启时不启用避让。

词幕模块现已可以通过 Color lyric 获取歌词

顺带一提，本模块使用网络取词，词幕取词时，自身也可作为 Lyricinfo 歌词提供者，可为其他读取 Lyricinfo 字段的模块提供歌词

## 模块结构

主源码位于 `app/src/main/java/shop/terramoor/github/io/`。

| 目录 | 职责 |
| --- | --- |
| `settings/` | COUI 设置界面、歌词来源、缓存与备份 |
| `lyrics/` | 读取媒体会话，解析歌词并调度时间轴 |
| `systemui/` | 挂载流体云 Hook，绘制歌词和背景，停用时恢复原生界面 |
| `app/src/main/java/io/github/libxposed/service/` | 校验 LSPosed API 102 设置服务调用方 |
| `app/src/main/resources/META-INF/xposed/` | 声明模块入口和系统框架、系统界面作用域 |
| `third_party/` | 内置通用歌词获取器和词幕插件宿主 |
| `app/src/test/`、`app/src/androidTest/` | JVM 单测与设备测试 |

## 开发与反馈

使用 Android SDK 37 和 JDK 25。运行 `./gradlew :app:assembleLocalDebug :app:testLocalDebugUnitTest` 构建并测试，Windows 使用 `gradlew.bat`。详见[发布指南](docs/lsposed/submission.md)和[验收记录](docs/acceptance.md)。

遇到问题可在「关于」导出诊断日志，并附上设备型号、系统和播放器版本、复现步骤及 LSPosed 日志提交到 [Issues](https://github.com/Luckyumimi/Color-lyric/issues)。QQ 群 `1102727864`。

## Star

<a href="https://www.star-history.com/#Luckyumimi/Color-lyric&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=Luckyumimi/Color-lyric&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=Luckyumimi/Color-lyric&type=Date" />
    <img alt="Star 增长趋势" src="https://api.star-history.com/svg?repos=Luckyumimi/Color-lyric&type=Date" />
  </picture>
</a>

## 👀 访问趋势

![访问计数](https://count.getloli.com/get/@Luckyumimi_Color-lyric?theme=3d-num)

## 鸣谢

- 上游项目：[COUI for Compose](https://github.com/suqi8/coui)、[ColorOS Live Lyrics Providers](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Providers)、[LyricProvider](https://github.com/tomakino/LyricProvider)、[HyperLyrics Enhanced](https://github.com/juren233/HyperLyrics-Enhanced)、[HLE Providers](https://github.com/juren233/HLE-Providers)、[Lyricon](https://github.com/tomakino/lyricon)、[SuperLyric](https://github.com/HChenX/SuperLyric)、[SuperLyricApi](https://github.com/HChenX/SuperLyricApi)、[Apple Music-like Lyrics (AMLL)](https://github.com/amll-dev/applemusic-like-lyrics)。
- 在线歌词：[Apple Music](https://music.apple.com/)、[QQ Music](https://y.qq.com/)、[NetEase Cloud Music](https://music.163.com/)、[Kugou Music](https://www.kugou.com/)、[Better Lyrics](https://betterlyrics.org/)、[Unison](https://unison.betterlyrics.org/)、[Paxsenix](https://lyrics.paxsenix.org/)、[LRCLIB](https://lrclib.net/)、[LyricsPlus](https://lyricsplus.binimum.org/)、[lrc.red](https://lrc.red/)、[Karalyr](https://www.karalyr.com/)、[AMLL TTML DB](https://github.com/amll-dev/amll-ttml-db)、[LunaBeat / TTML Hub](https://2755337087.github.io/ttml-hub/)。
- 开源依赖：[libxposed API](https://github.com/libxposed/api)、[libxposed Service](https://github.com/libxposed/service)、[DexKit](https://github.com/LuckyPray/DexKit)、[KavaRef](https://github.com/HighCapable/KavaRef)、[AndroidX / Jetpack Compose](https://github.com/androidx/androidx)、[kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)、[OkHttp](https://github.com/lysine-dev/okhttp)、[Brotli](https://github.com/google/brotli)。


## 许可证

[Apache License 2.0](LICENSE)。第三方许可见[通用歌词获取器声明](third_party/coloros-lyrics-providers/NOTICE)和 [HLE 插件宿主说明](third_party/hle-provider-host/README.md)。
