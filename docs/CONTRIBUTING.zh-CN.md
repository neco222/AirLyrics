# 贡献指南

[English](CONTRIBUTING.md) · [简体中文](CONTRIBUTING.zh-CN.md)

DynamicLyrics 基于 AndSi-327 与其他贡献者开发的 [AirLyrics](https://github.com/AirLyrics/AirLyrics) 独立维护。使用本版本时遇到的问题，请反馈到 DynamicLyrics 仓库。

## 反馈问题或建议

欢迎通过 [GitHub Issues](https://github.com/neco222/DynamicLyrics/issues) 反馈问题或提出建议。
已有相关 Issue 时，可以在原讨论中补充信息。

- 反馈 Bug 或兼容性问题时，请附上 DynamicLyrics 版本、设备型号、Android 版本、复现步骤、预期结果和实际结果。
  可按需补充音乐应用、歌词来源、截图或短视频。
- 反馈蓝牙歌词问题时，请提供接收设备型号、连接的音频设备数量，以及歌名、歌手、封面的实际显示情况。请隐去个人信息、设备地址和凭据。
- 提出建议时，请描述遇到的使用场景和希望达到的结果。
- 反馈翻译或文档问题时，请指出涉及的语言、页面或文档，以及有问题的文字。

## 本地化贡献者

感谢 AirLyrics 原项目的本地化贡献者。DynamicLyrics 沿用了以下翻译。

| 语言 | 贡献者 |
| --- | --- |
| 繁体中文（台湾，`zh-TW`） | [bingxyz](https://github.com/bingxyz) |
| 西班牙语（`es`） | [NokiaXP](https://github.com/NokiaXP) |

## 从源码构建

请安装 JDK 17、Android SDK Platform 37、Android NDK `26.3.11579264`，并通过 `rustup` 安装稳定版 Rust。配置 SDK 和 NDK 路径后，在可以使用 Git 和 Cargo 的终端中运行以下命令。

```bash
git clone https://github.com/neco222/DynamicLyrics.git
cd DynamicLyrics
rustup target add aarch64-linux-android
cargo install cargo-ndk --locked
./gradlew :app:assembleDebug
```

Gradle 会编译 ARM64 版本的 Rust 库 `dynamiclyrics_lyrics`。生成的 APK 位于 `app/build/outputs/apk/debug/`。如要支持 x86_64 模拟器，还需添加 `x86_64-linux-android` Rust 目标，并向 Gradle 传入 `-Pdynamiclyrics.buildX86_64=true`。Windows 用户请使用 `gradlew.bat`。[正式发布的 APK](https://github.com/neco222/DynamicLyrics/releases) 适用于 ARM64 设备。

<a name="提交-pr-前"></a>

## 维护检查

提交 PR 前，请自行审阅全部改动，验证其行为；AI 生成的代码也一样。可参考 Simon Willison 的[《反模式》](https://simonwillison.net/guides/agentic-engineering-patterns/anti-patterns/)。

通过项目脚本执行 Android lint。

```bash
bash scripts/check_android_lint.sh
```

Gradle 检查使用 JDK 17。

```bash
./gradlew :app:testDebugUnitTest -Pdynamiclyrics.skipRustBuild=true
./scripts/check_localization.sh
./scripts/check_architecture_boundaries.sh
```

仅在已有配套的 Rust JNI 库时才能跳过 Rust 编译。首次构建时请先按上文完整构建。

```bash
./gradlew :app:assembleDebug -Pdynamiclyrics.skipRustBuild=true
```

Rust 歌词核心通过 Cargo 检查格式、静态分析和测试。

```bash
cd lyrics-core
cargo fmt --check
cargo clippy --all-targets -- -D warnings
cargo test
```

验证歌词解析、存储、导入、权限或 SAF 行为时，使用 `--fast` 设备测试套件。
在允许替换 DynamicLyrics 安装并清除应用数据的测试设备上运行。[设备测试分组](instrumentation-tests.md)
