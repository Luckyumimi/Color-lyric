# 验收记录

本页记录近期功能行为。更早内容见[历史验收记录](acceptance-history-2026-12-04.md)。

## 记录格式

- 标题：`## 功能名称（YYYY-MM-DD）`
- 内容：只写功能行为、处理边界和用户可见结果。
- 代码：每项末尾写对应源码路径和行号。

## 关于页 Telegram 频道（2027-01-01）

- 「关于 → 支持」新增「Telegram 频道」，点击打开 Color lyric 的 Telegram 频道。
- QQ 群和 Telegram 频道左侧显示各自的图标，浅色模式为黑色，深色模式为白色。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/SettingsActivity.kt:983`、`:1103`。

## ColorOS 15 与星流提示遮罩（2027-01-01）

- 兼容性提示使用半透明黑色遮罩，底下的设置页可见，提示期间仍会拦截操作。ColorOS 15 提示保持不可关闭；星流提示仍可长按「我知道了」解除。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/SettingsActivity.kt:223`、`app/src/main/java/shop/terramoor/github/io/settings/SettingsDialog.kt:40`。

## 未检索的播放器直接使用原生胶囊（2026-12-31）

- 「无同步歌词时」为「恢复默认」且歌词来源为内置在线检索时，不在「播放器」列表中的应用没有可用歌词就直接保持系统原生胶囊，不再先显示 4 秒歌名胶囊；元数据自带歌词或歌词稍后到达时照常显示歌词胶囊。
- 列表内的播放器仍最多等待 4 秒。播放中把应用加入或移出列表立即生效；刚加入的播放器重新获得等待时间。
- SuperLyric、LyricInfo、Lyricon 来源，以及尚未收到列表（含旧版本系统侧）时，仍按原规则等待。
- 已在 ColorOS 17 真机验证：列表外的 YouTube 直接保持原生胶囊（含胶囊显示时切换视频）；列表内的 Spotify 有歌词时照常显示歌词胶囊，无歌词时显示歌名 4 秒后恢复原生；从 YouTube 切回 Spotify 时歌词胶囊恢复。播放中修改播放器列表和其他歌词来源未做真机验证。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/NoLyricsWait.kt:10`、`CapsuleRuntime.kt:1121`、`:1425`，`app/src/main/java/shop/terramoor/github/io/lyrics/CapsuleLyricModeSync.kt:27`，`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:742`。

## 暂停恢复原生延迟防抖（2026-12-27）

- 「暂停音乐后行为」为「恢复默认」时，暂停后等待 500ms 才把流体云交回系统原生样式；等待期间恢复播放或换歌会取消交回，避免一曲结束到下一曲开始的短暂暂停间隙触发宽度变化和原生排版闪现。
- 只有暂停持续超过 500ms 才恢复原生；会话释放、标签清除或关闭功能时同步取消待执行的恢复。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRuntime.kt:114`、`:1378`、`:1588`、`:1628`、`:2064`。真机验证通过。

## 独立绘制律动与采样保活（2026-12-27）

- 模块接管流体云后始终隐藏 OEM 律动视图，改由模块自绘 6 根圆角律动柱。几何与样式对齐 SystemUIPlugin 的 72×72 音频动画：柱宽 6、中心间距约 10.4、完全圆角、白色 80% 不透明度，按律动槽位实际尺寸等比缩放。
- 媒体实时律动开启且采样可用时由 FFT 频段驱动柱高；未开启、采样不可用或采样中断时循环与 OEM 30fps 音频动画一致的 61 帧（2.033 秒）平滑插值，暂停时停在最小柱高。歌词更新只重绘模块自绘内容，不再触发系统律动重绘。
- 实时律动使用 Visualizer 数据回调（12.5Hz，上限取系统最大采样率），采样效果器持续挂在当前播放会话上；流体云显示与隐藏、锁屏与解锁只控制帧投递，不摘挂效果器，避免挂摘效果器造成高码率音频播放停滞。3 秒未收到有效数据或看门狗重试耗尽才释放并切换内置律动，播放器、播放状态或开关变化时重新采样。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLabels.kt:606`、`:620`、`:637`、`:650`、`:781`，`CapsuleRuntime.kt:288`，`CapsuleRealtimeMediaWave.kt:136`、`:168`、`:232`、`:354`。真机验证通过。
## 星流冲突检测（2026-12-30）

- 首次打开应用时，在支持读取应用列表授权的系统上申请权限。检测到已安装星流时，显示红色拦截提示；长按「我知道了」并获得震动反馈后，会记住确认结果，允许星流共存时继续使用。
- 自助排查未发现星流时，提示「暂无异常，如有需要请加群求助」；权限不足时提示授权后重试。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/SettingsActivity.kt:135`、`app/src/main/java/shop/terramoor/github/io/settings/SettingsDialog.kt:28`。

## 间奏倒计时、实时律动与 ColorOS 15 提示（2026-12-23）

- 间奏时，状态栏占位跟随流体云收缩和展开，为 Wi-Fi 等图标腾出空间。退出间奏后恢复原生占位。
- 流体云显示时在后台读取实时频段，隐藏时暂停读取和绘制。同一音频会话复用采样效果，读取持续失败时切换内置律动。
- 识别到 ColorOS 15 时，应用显示红色不兼容提示，禁止关闭提示进入设置。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRuntime.kt:684`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRealtimeMediaWave.kt:113`、`app/src/main/java/shop/terramoor/github/io/settings/SettingsDialog.kt:18`。

## 高级设置（2026-12-22）

- 「关于」底部的「高级设置」默认关闭。「调整」隐藏真全面屏、摄像头避让间距、整字避让前摄、前摄边缘模糊、逐字上浮、部分播放行为、日标汉字、交换原文与译文，以及封面模糊和暗化的选项。
- 新安装时默认逐句向上滚动，无同步歌词时显示歌名和歌手，暂停时保持显示并停止滚动，开启前奏倒计时和日标汉字，原文与译文不交换。
- 高级设置开关只控制选项是否显示。关闭后，流体云和预览继续使用已保存的设置。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/SettingsActivity.kt:934`、`app/src/main/java/shop/terramoor/github/io/settings/TuningPage.kt:432`、`app/src/main/java/shop/terramoor/github/io/settings/CapsuleSettings.kt:113`。

## 缓存占用空间（2026-12-15）

- 歌词缓存和翻译缓存各自在已缓存首数后显示缓存内容的总大小，单位为 MB，保留两位小数。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/BuiltinLyricsPage.kt:479`、`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/cache/UniversalLyricCache.kt:199`。

## 切歌宽度与媒体实时律动（2026-12-15）

- 流体云稳定显示歌词时，切歌更新封面和标题不会再触发原生宽度动画。保留旧版回调兼容和系统原有的展开、收起动画。
- 开启「显示律动频段」和「媒体实时律动」后，播放时显示实时频段。采样无法启动时保留歌词，频段沿用系统律动。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/NativeContract.kt:364`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRuntime.kt:1023`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRuntime.kt:288`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRealtimeMediaWave.kt:29`。

## 摄像头避让间距滑块（2026-12-08）

- 在「流体云布局」增加每侧 0–8dp 的额外留白滑块，默认 0dp，连续与整字避让共用配置；真全面屏时禁用，沿用原有模糊宽度和摄像头坐标缩放换算。
- 通过现有设置写入流程即时更新，预览同步留白；设置备份包含此值，旧备份缺少字段时恢复 0dp，不改变旧有默认观感。
- SDK 37 / JDK 25：CapsuleBackupTest（30）、CapsuleTextViewportTest（9）通过；PublicRelease/R8 与 Release 必要 lint 通过。
- PJZ110 保留数据安装本地测试签名包并重启 SystemUI，通过真实页面确认默认 0dp、调为 3dp、真全面屏下禁用以及关闭后恢复；截图仅留本地 `captures/2.0.7/slider-*.png`。手机最终保留 3dp、真全面屏关闭。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/CapsuleSettings.kt:14`、`app/src/main/java/shop/terramoor/github/io/settings/TuningPage.kt:442`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLabels.kt:530`。

## 阻止内页重布局的临时窄帧闪烁（2026-12-08）

- 实机录屏确认：原生刷新将内容页暂时测量为 350px，模块请求恢复 595px 后仍绘制旧布局，造成一帧波形回到中间、歌词视口跳变。修改前 15 秒 / 60fps 的 900 帧录屏中，右端波形检测抓到 18 个异常帧，并逐帧目视确认了窄布局画面。
- 稳定显示期间，仅当模块持有宽度的可见内容页正在等待重新布局时，取消该次预绘制，让上一完整帧保持到新布局就绪。原生交接、返回动画和隐藏内容不受此等待影响。
- PublicRelease 构建、R8、Release 必要 lint 通过。PJZ110 保留数据安装本地测试签名包并重启 SystemUI，使用 Adreno 830 硬件渲染；实机关闭/重新开启模块、切歌正常。
- 修复后连续播放的 15 秒 / 30fps 录屏中未再看到周期性窄帧，文字仍滚动；最终包另录 10 秒 / 120fps（1200 帧），右端波形检测无异常帧，并检查采样画面确认歌词持续更新。此结果限定本次样本，不代表所有 OEM 动画均已覆盖。
- 状态栏录屏及帧图仅保存在本地 `captures/2.0.7/flicker-*`，不提交媒体文件。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/NativeCapsuleContentWidth.kt:36`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLabels.kt:330`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRuntime.kt:170`。

## AOD 歌词跟随对齐设置（2026-12-08）

- 修复 #18：ColorOS 16 AOD 的主歌词、翻译及下一行沿用现有歌词对齐设置，支持居中和左对齐；默认值保持左对齐，运行中更新配置会重新应用对齐。
- TodayEatUbuntu-7K62 使用 SDK 37 / JDK 25 构建 PublicRelease，R8 与 Release 必要 lint 通过。此为文字展示属性修正，未新增单测。
- PJZ110 保留数据覆盖安装本地测试签名 public 2.0.7/code31 并重启 SystemUI；SurfaceFlinger 确认 Adreno 830。通过真实设置页将歌词对齐从左对齐改为居中，AOD 截图确认单行正文及“当前行＋下一行”居中，切歌后保持。测试结束保留居中配置。
- 修改前靠左、修改后居中的截图仅留本地 `captures/2.0.7/`。本轮未单独覆盖带翻译歌曲的视觉样本，翻译视图与其他两行使用相同对齐更新；未验证其他机型。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/AodLyricOverlay.kt:388`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRuntime.kt:386`。

## 词幕双 Central 接收与 ColorOS 16 内容宽度（2026-12-08）

- 同时监听内置 Central 和独立词幕 SDK subscriber；内置 Central 不接管本模块的独立订阅。空闲 Central 不清空另一端持有的歌词，排除模块自身的转发来源。
- ColorOS 16 仅扩宽已验证同时包含封面与波形的内容祖先；退出时仅恢复仍由模块持有的宽度修改。
- TodayEatUbuntu-7K62 使用 SDK 37、JDK 25：`CentralLyricsListenerTest`（2）、`ExternalLyricsSelectionTest`（2）、`CapsuleTextViewportTest`（9）通过；`:app:assemblePublicRelease`（含 R8、Release 必要 lint）通过。
- PJZ110 / Android 16 实机使用本地测试签名保留数据覆盖安装 public 2.0.7/code31，并重启 SystemUI。SurfaceFlinger 确认 Adreno 830 硬件渲染；此签名不用于正式发布。
- 实机切歌及 QQ 音乐退出后重新连接，快照均出现 `lyricSource=lyricon`、`lyricStatus=success`。状态栏截图确认歌词跨摄像头左右显示、波形位于右端。内页右段由 `230..350` 扩为 `353..595`，外框 `595×105`；临时诊断测得文字视口 `87..514.5`，诊断代码已移除。
- 播放器退出后流体云消失、原生时钟恢复。截图、快照、原包与测试包仅保存在本地 `captures/2.0.7/`，不入 Git。
- 边界：未逐一强制两端全部注册顺序；未单独验证设置开关恢复；截图不能证明全部过渡帧无闪烁。无词、纯音乐及来源本身未提供时间轴的情况仍可显示歌曲信息。
- 代码：`app/src/main/java/shop/terramoor/github/io/lyrics/provider/CentralLyricsListener.kt`、`ExternalLyricsRelay.kt`、`app/src/main/java/shop/terramoor/github/io/systemui/NativeCapsuleContentWidth.kt`、`CapsuleLabels.kt`、`third_party/hle-provider-host/src/main/kotlin/io/github/proify/lyricon/central/registration/RegistrationHandler.kt`。

## ColorOS 16 流体云歌词右侧显示（2026-12-08）

- 流体云平稳显示时，如果歌词被波形的原始布局位置截在摄像头附近，而波形实际显示在右侧，就按波形的实际位置确定歌词右边界。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLabels.kt:469`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLabels.kt:528`

## 内置歌词搜索定稿后翻译（2026-12-06）

- 搜索期间继续显示先找到的逐行或逐字歌词。
- 搜索结束后才翻译最终歌词，避免中间候选重复翻译。
- 搜索失败时使用当前保留的歌词；切歌或配置变化后，旧搜索不会覆盖新歌曲。
- 手动绑定和缓存命中沿用原有优先级。
- 代码：`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:2323-2455`、`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalTrackPayloads.kt:10-13`

## AMLL Beta 歌词源（2026-12-07）

- 新增 AMLL TTML DB Beta 来源，可独立启用和调整顺序。
- 搜索结果、来源排序和歌词历史会显示 `beta` 标签。
- Beta 来源使用新的搜索接口和 raw TTML 接口，歌词仍按 TTML 处理。
- 代码：`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/LyricsSourceAggregator.kt`、`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/CommunityLyricsSource.kt`、`app/src/main/java/shop/terramoor/github/io/settings/BuiltinLyricsPage.kt`、`app/src/main/java/shop/terramoor/github/io/settings/LyricsSourceOrderPage.kt`

## 自动缓存命中停止逐字升级（2026-12-05）

- 命中有效自动缓存后直接使用缓存内容，不再继续寻找逐字歌词。
- 缓存无效、过期或未命中时，仍按原有来源顺序搜索。
- 手动绑定优先于自动缓存。
- 代码：`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:2282-2300,2963-2995`

## 外部歌词写入通用缓存（2026-12-07）

- 词幕、SuperLyric 和 LyricInfo 获取到有效时间轴后会写入通用歌词缓存。
- 缓存保留完整时间轴内容，之后切换到其他音乐软件仍可直接使用。
- 没有有效时间轴、歌曲时长缺失或时间轴全为零时不会写入缓存。
- 代码：`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:746-827,1100-1132,2068-2102`、`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalCacheSourcePolicy.kt:8-63`

## 网易云反向查询（2026-12-07）

- 网易云按歌名和歌手查询没有命中时，会补充歌手和歌名的反向查询。
- 目标歌曲出现在网易云搜索结果前列后，继续按歌曲 ID 获取时间轴歌词。
- 代码：`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/NetEaseSource.kt:59-78`

## 拦截无效零时间轴翻译（2026-12-05）

- 所有歌词行都使用同一时间点时，不进入自动翻译或重新翻译。
- `[00:00.00]` 和 `[00:00.000]` 会识别为同一个时间点。
- 正常歌词可以从 0 秒开始，只要后续还有其他时间点。
- 已存在的旧翻译记录不会自动删除。
- 代码：`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/AiLyricsTranslator.kt:125-142`、`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:2761-2763`

## 内置歌词获取（2026-11-26）

- 支持播放器适配、媒体会话监听、多个歌词来源、手动搜词、缓存、Apple Music 登录和锁屏歌词桥接。
- 自动取词按歌曲变化触发；播放器直取和缓存命中时不需要重新搜索。
- 代码：`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:2213-2455`、`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/LyricsSourceAggregator.kt:168-220`

## AI 歌词翻译（2026-12-04）

- 翻译前会判断歌词主要语言，目标语言一致时跳过翻译。
- 翻译任务支持队列、去重、缓存、失败重试和历史记录。
- 切歌后的任务可以继续完成并保存。
- 原文和翻译设置相同时，时间戳变动也能复用已有译文，并按当前时间轴对齐。能匹配的旧缓存会继续使用，命中缓存时不发模型请求。
- 已是目标语言的结果会保存，切歌或重启后仍可跳过。手动「重新翻译」仍可发起请求。
- 代码：`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:2789`、`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/AiLyricsTranslator.kt:146`

## 歌词搜索渐进展示（2026-12-04）

- 手动搜索按来源并发返回，候选一到就显示并开始检查。
- 从最近歌词或歌词缓存的「更换歌词」打开同一首歌时，自动搜索会复用已有候选和识别结果。
- 已确认没有时间轴的候选会移除；网络失败但无法确认的候选会保留。
- 自动取词继续按来源顺序搜索，找到更合适的逐字结果后再替换逐行结果。
- 代码：`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/LyricsSourceAggregator.kt:168-220`、`app/src/main/java/shop/terramoor/github/io/settings/ManualLyricsSearch.kt`

## 保留歌词来源的逐字时间轴（2026-12-04）

- 不合格的逐字结果不会降级伪装成逐行歌词。
- 真实逐字时间轴和来源信息会保留；不符合时长的结果继续寻找其他来源。
- 播放器时钟精度不足时会降为逐行显示。
- 代码：`app/src/main/java/shop/terramoor/github/io/lyrics/Timeline.kt:112-132`、`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalLyricPayloadPolicy.kt:13-90`

## 逐字歌词分级时长匹配（2026-12-04）

- 优先使用与歌曲时长相差不超过一秒的逐字歌词。
- 没有更精确结果时，在满足匹配条件的情况下接受偏差较小的逐字歌词。
- 没有可靠逐字结果时保留已有逐行歌词。
- 代码：`third_party/coloros-lyrics-providers/universal-api/src/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/api/LyricsSourceAggregator.kt:168-220`

## QQ 音乐登录态取词（2026-12-04）

- 设置页提供 QQ 音乐登录入口，登录状态保存在应用私有数据中。
- 登录后优先使用登录态取词，失败时回退到匿名方式。
- 登录凭据不进入备份和诊断信息。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/BuiltinLyricsPage.kt:781-795`、`app/src/main/java/shop/terramoor/github/io/settings/QQMusicLoginActivity.kt:67-135`、`app/src/main/java/shop/terramoor/github/io/settings/QQMusicLoginStore.kt:13-48`

## 原生描边与暂停滚动（2026-12-05）

- 支持描边进度条、进度亮度、HDR、起点位置、浅色背景描边和暂停时停止歌名滚动。
- 相关设置支持保存、备份、恢复和重置。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/TuningPage.kt:502-560`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleBorderProgress.kt:66-140`

## 最近歌词切歌保留来源（2026-12-04）

- 切歌时，如果新快照没有来源或仍在获取中，会保留上一条已记录的来源和逐字标记。
- 新歌词、手动确认无词或明显不同的歌曲版本会更新这条记录。
- 代码：`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalLyricHistory.kt:39-124`、`third_party/coloros-lyrics-providers/universal-runtime/main/kotlin/io/github/andrealtb/coloroslyrics/provider/universal/UniversalModuleEntry.kt:1009-1139`

## 调整页分类（2026-12-05）

- 调整首页将歌词排版、颜色与背景、流体云布局和播放表现分组展示。
- HDR 设置位于播放表现下，返回时逐级退出。
- 各页面沿用现有滑动切换和展开动画。
- 代码：`app/src/main/java/shop/terramoor/github/io/settings/TuningPage.kt:47-131`

## 逐字上浮动画（2026-12-05）

- 普通词按字号比例上浮并缓出；长音按字符错开上浮和回落，并叠加辉光。
- 动画使用本地播放时钟，不改变歌词来源和缓存规则。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/AmllWordGlow.kt:8-54`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLyricStrip.kt:791-806`

## 对齐 AMLL 歌词动效（2026-12-05）

- 逐字扫光、明暗、停顿、字符错峰、辉光、形变、上浮和退场按 AMLL 动效调整。
- 流体云和息屏歌词共用错峰淡入、呼吸、依次点亮和淡出效果。
- 右到左、混排、注音和英语音节沿用现有歌词路径。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/AmllWordGlow.kt:8-54`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLyricStrip.kt:398-527,705-854`

## 流体云过渡与退场（2026-12-05）

- 修复流体云歌词切换到间奏倒计时、播放器退出以及原生与模块内容互换时的瞬间缩放。
- 宽度、透明度和内容切换现在沿用当前画面连续过渡。
- 模块关闭、流体云归属改变或系统接管时会恢复原生布局。
- 代码：`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleRuntime.kt`、`app/src/main/java/shop/terramoor/github/io/systemui/CapsuleLabels.kt`、`app/src/main/java/shop/terramoor/github/io/systemui/AodLyricOverlay.kt`
