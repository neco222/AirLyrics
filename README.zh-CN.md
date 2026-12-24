<p align="center">
  <img src="docs/assets/dynamiclyrics.png" width="112" height="112" alt="">
</p>
<h1 align="center">DynamicLyrics</h1>
<p align="center">用习惯的音乐应用听歌，在 Android 上跟着音乐查看同步歌词。</p>
<p align="center">
  <a href="https://github.com/neco222/DynamicLyrics/releases">下载</a> ·
  <a href="PRIVACY.zh-CN.md">隐私政策</a> ·
  <a href="https://github.com/neco222/DynamicLyrics/issues">问题与建议</a> ·
  <a href="README.md">日本語</a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/1.png" alt="媒体" width="23%">
  <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/2.png" alt="悬浮窗" width="23%">
  <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/3.png" alt="设置" width="23%">
  <img src="fastlane/metadata/android/zh-CN/images/phoneScreenshots/4.png" alt="关于" width="23%">
</p>

截图中的歌曲、歌词和封面均为演示样例。

## 安装

在 **Android 8.0 及以上的 ARM64 设备**上下载 [DynamicLyrics-v1.0.2-arm64-v8a.apk](https://github.com/neco222/DynamicLyrics/releases/download/v1.0.2/DynamicLyrics-v1.0.2-arm64-v8a.apk)，按照 Android 提示安装。在 **设置 → 系统 → 语言** 中可切换界面语言。要使用日语，请选择 **日本語**。

正式版会在启动或回到前台时从 GitHub 获取更新信息，按设备本地日期每天自动检查一次。发现新版本时，点击 **更新** 才会下载 APK。下载完成后，点击 **安装** 并在 Android 中确认。也可以在 **设置 → 关于** 中点击版本号手动检查。

## 显示歌词

1. 在 **设置 → 系统** 中授予 **通知访问权限**。
2. 在音乐应用中播放歌曲。DynamicLyrics 会自动识别正在播放的应用，在 **媒体** 中显示封面、播放位置、当前一行同步歌词及其上一行和下一行。
3. 如需在其他应用上方显示歌词，请在 **设置 → 系统** 中授予 **悬浮窗权限**。悬浮窗默认开启，位于屏幕左上角，文字左对齐。在 **悬浮窗** 中可以调整位置、字号和颜色。

**媒体 → 启用系统** 默认开启。关闭后，歌曲识别、歌词同步、蓝牙歌词和 Discord 分享都会停止，各项设置保留。**单独隐藏悬浮窗不影响蓝牙歌词和 Discord 分享。**

### 选择歌词来源

在 **设置 → 歌词** 中选择歌词来源和搜索顺序。也可以导入 LRC 或 TTML 文件，调整歌词的显示时间。

从 Apple Music 获取歌词需要有效的订阅。在 **设置 → 歌词 → Apple Music 账号** 中登录，然后将 Apple Music 选为歌词来源。歌词是否可用取决于歌曲和账号所在地区。使用其他来源或本地歌词时，无需在 DynamicLyrics 中登录 Apple Music。

如果显示的是其他版本的歌词，打开 **设置 → 歌词 → 当前歌曲歌词 → 搜索歌词**，打开目标歌词并点击 **应用到当前歌曲**。

## 在蓝牙设备的歌名栏显示歌词

蓝牙歌词仅支持在手机的**官方 Apple Music 应用**中播放的歌曲。音乐仍由 Apple Music 播放，可以逐行显示来自任意来源的同步歌词。

**蓝牙歌词默认开启，允许所有设备。** 可在 **悬浮窗** 或 **设置 → 系统** 中更改。Android 12 及以上版本需要授予 **附近的设备** 权限。

| 设置 | 允许显示歌词的设备 |
| --- | --- |
| 黑名单（默认） | 排除勾选的设备。初始名单为空。 |
| 白名单 | 只允许勾选的设备。名单为空时不发送歌词。 |

只要连接的蓝牙音频设备中有一台不在允许范围内，所有设备就会停止接收歌词。

歌名栏显示当前一行歌词，歌手栏显示“歌名・歌手”。首行开始前或没有同步歌词时，歌名栏为空。暂停时保留当前一行。播放、暂停、上一曲和下一曲操作会转发给 Apple Music。

Android 锁屏、智能手表等也可能显示歌词。歌名更新和封面显示取决于手机和接收设备。已通过 Android 15 模拟器、测试播放器和虚拟蓝牙接收设备验证歌词、封面和播放控制。**尚未用官方 Apple Music 应用和特斯拉实车进行验证。**

## 在 Discord 显示正在播放的歌曲

**分享默认关闭。** DynamicLyrics 通过 [LRCHub](https://lrchub.coreone.work) 在 Discord 活动中显示歌曲信息。

1. 通过 **设置 → Discord** 打开 [LRCHub 个人主页](https://lrchub.coreone.work/mypage)，选择 **Discordに連携する** 完成额外授权，并在 Discord 中开启活动分享。
2. 输入 LRCHub 的 **复活咒文（復活の呪文）** 并点击 **保存**。应用会在设备上加密保存凭据并检查连接。仅保存咒文不会开启分享。
3. 阅读分享说明后，开启 **分享到 Discord**。如需更换或删除咒文，请先关闭分享。

在个人主页中可以分别编辑 **显示名称、标题、副标题 1 和副标题 2**。每一项都能自由组合 `{title}`（歌名）、`{artist}`（歌手）、`{album}`（专辑）和 `{lyrics}`（当前一行歌词）。

开启分享时，如果歌曲已暂停，应用会等到开始播放后再发送歌曲信息。播放中途暂停后，应用最多继续更新 3 分钟，恢复播放时自动恢复分享。自 LRCHub 最后一次成功接收更新起，Discord 活动最多还会显示约 3 分钟。

分享期间，应用会向 LRCHub 发送来源应用名称（DynamicLyrics）、歌曲信息、播放状态和位置、当前一行歌词及封面。不会发送 Spicy Lyrics 等禁止导出的歌词。**任何人都可以通过公开链接查看封面，最长有效期为 24 小时。** 请勿公开复活咒文和账号信息。详见[隐私政策](PRIVACY.zh-CN.md)。

## 迁移已保存的歌词

DynamicLyrics 的应用 ID 为 `jp.neco222.dynamiclyrics`。其他应用的设置和歌词不会自动迁移。如果你已将歌词导出为 ZIP 文件，请先解压，再逐首导入。已经保存的歌词也可以[批量替换](docs/USER_GUIDE.zh-CN.md#批量管理已保存歌词)。

## 文档与许可证

[使用说明与常见问题](docs/USER_GUIDE.zh-CN.md) · [歌词文件格式](docs/LYRICS_FORMAT.zh-CN.md) · [构建与贡献指南](docs/CONTRIBUTING.zh-CN.md)

DynamicLyrics 由 [neco222](https://github.com/neco222) 开发和维护，采用 [MIT 许可证](LICENSE) 发布。[APK 内的许可证](app/src/main/assets/licenses/DynamicLyrics.txt)保留了原始代码和 DynamicLyrics 修改部分的版权声明。

感谢 [waylyrics](https://github.com/waylyrics/waylyrics)、[Lyrics-Helper](https://github.com/ChouChiu/Lyrics-Helper) 和 [Bluerics](app/src/main/assets/licenses/Bluerics.txt) 的开发者以及参与翻译的贡献者。所用库、词典和字体的许可证见[第三方许可](app/src/main/assets/third_party/)和[版权声明](app/src/main/assets/third_party/lyrics-helper/NOTICE)。
