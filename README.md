# Spindle

Spindle 把手机上正在播放的音乐显示成一张转动的黑胶唱片，并显示同步歌词。它不播放音乐，而是读取其他音乐 app（YouTube Music、Spotify 等）的媒体会话（media session），所以可以搭配任何播放器使用。

Windows 版在另一个仓库：[SpindleDesktop](https://github.com/xingxiay/SpindleDesktop)。

## 功能

- **唱机画面：** 唱片按 33⅓、45 或 78 转旋转，可以选黑色、彩色或透明唱片，有唱臂和惯性。点唱片播放或暂停。
- **拖动唱片：** 三种模式可选。关闭；搓碟，转动唱片调整进度；切歌，向左滑换下一首的唱片，向右滑回上一首。
- **播放队列和歌单：** 资料库面板显示播放器当前的队列，点一下跳到那首歌（要播放器提供队列）。可以在 Spindle 里保存 YouTube Music 歌单，从 YouTube Music 的"分享"选 Spindle 就能加入，点一下在 YouTube Music 里播放。
- **六种主题：** 专辑色、暗夜、胡桃木、象牙白、极光、霓虹。
- **同步歌词：** 来源有 LRCLIB、网易云音乐、QQ 音乐、酷狗音乐和 lyrics.ovh，可以拖动调整查找顺序，也可以单独关闭某个来源。同步歌词优先于纯文本歌词；lyrics.ovh 只有纯文本歌词（主要是英文歌），作为最后备用，只在其他来源都没有同步歌词时才查。有全屏歌词模式（舞台模式，1、3 或 5 行）。
- **逐字歌词：** 酷狗、QQ 音乐和网易云（部分歌曲）提供每个字的时间时，歌词会跟着演唱一个字一个字填亮，歌词页、舞台模式和悬浮歌词都支持。没有逐字时间的歌词按整行高亮。
- **歌词翻译：** 翻译成中文，可选简体或繁体。优先用歌词来源自带的中文翻译（网易云、QQ 音乐、酷狗；繁体由它转换），没有时用 Google 机器翻译。中文歌曲不翻译。
- **悬浮歌词：** 显示在其他 app 上面，clear glass 风格，可以调整行数、宽度、文字大小、颜色和背景。可以锁定成点击穿透，也可以从快速设置（Quick Settings）的磁贴开关。
- **通知栏卡片：** 一张固定的正在播放卡片，带播放控制。
- **桌面小组件（widget）：** 封套、唱机、唱片、横条，共四种。
- **画面效果：** 质量优先、平衡、流畅优先，以及自动。自动模式在 Android 12 或更旧的设备上用流畅优先。
- **OLED 防烧屏：** 画面定时微移，没操作时按钮淡出、屏幕调暗。预设关闭。
- **设置：** 从顶部拉下的面板，按类别分页（外观、唱机、歌词与翻译、悬浮歌词等），顶部可以搜索，中英文关键词都能找到对应的选项。会记住上次看的页面、搜索和滚动位置。
- **界面语言：** 英文、简体中文。

## 系统要求

- Android 10（API 29）或更新。
- 需要**通知使用权**（Notification Access）才能读取正在播放的音乐。
- 悬浮歌词需要"显示在其他应用上层"的权限。

## 编译

需要 Android Studio（自带 JDK）和 Android SDK 37。

```
gradlew assembleRelease     # 输出 app/build/outputs/apk/release/app-release.apk
gradlew testDebugUnitTest   # 单元测试
```

正式版用 release key 签名。keystore 和密码不在 repo 里，放在 `~/.gradle/gradle.properties`：

```
SPINDLE_RELEASE_STORE_FILE=C:/path/to/spindle-release.jks
SPINDLE_RELEASE_STORE_PASSWORD=...
SPINDLE_RELEASE_KEY_ALIAS=spindle
SPINDLE_RELEASE_KEY_PASSWORD=...
```

没有这些设置时（例如刚 clone 下来），正式版会改用 debug key 签名，一样能编译和安装，但不能覆盖安装用 release key 签名的版本。

## 代码结构

代码在 `app/src/main/java/com/spindle/vinyl/`：

| 文件夹 | 内容 |
|---|---|
| `core/` | 共用的数据模型、设置（DataStore），以及 `PlayerHub`：全 app 唯一的"正在播放"状态 |
| `media/` | 通知监听服务（NotificationListenerService）、媒体会话追踪、封面读取 |
| `lyrics/` | 歌词查找、匹配、解析、缓存和翻译 |
| `ui/` | Jetpack Compose 界面：唱机、歌词、设置 |
| `playlists/` | 保存的 YouTube Music 歌单，以及"分享到 Spindle" |
| `floating/` | 悬浮歌词窗口和快速设置磁贴 |
| `notify/` | 通知栏卡片 |
| `widget/` | 桌面小组件（Glance） |

数据单向流动：`media/` 把正在播放的状态发布到 `PlayerHub`，界面、通知、小组件和悬浮歌词都从它读取。歌词层用同样的方式通过 `LyricsHub` 发布。

## 隐私

- 查歌词时，只会把歌名、歌手和时长发给已开启的歌词来源（LRCLIB、网易云音乐、QQ 音乐、酷狗音乐、lyrics.ovh）。lyrics.ovh 只在其他来源都没有同步歌词时才会收到请求，而且只收到歌名和歌手。
- 机器翻译时，只发送歌词文字给 Google 翻译。
- 保存歌单时，会把歌单 ID 发给 YouTube（oEmbed）来取得歌单名称和封面。队列和歌单的封面图片从它们的网址下载。
- 不发送账号、设备 ID、播放器名称或收听记录。歌词和翻译结果会缓存在手机上。

网易云、QQ 音乐、酷狗和 Google 翻译用的是非官方接口，随时可能失效。

## 致谢

QQ 音乐 QRC 逐字歌词的解密移植自 [Lyricify-Lyrics-Helper](https://github.com/WXRIW/Lyricify-Lyrics-Helper)（Apache-2.0）。
