# AnhePlayer 本地 WMA 组件

本程序包含 [FFmpeg](https://ffmpeg.org/) 项目开发者的 `libavformat`、`libavcodec`、`libavutil` 和 `libswresample`，以及 AnhePlayer 的本地音频适配层。此构建按 GNU LGPL 3.0 或更新版本分发（见 `LICENSE.LGPL-3.0` 和 `LICENSE.GPL-3.0`）；没有启用 FFmpeg 的 GPL / nonfree 组件，不包含 FFmpeg 命令行程序。不需要用户安装任何编解码器。

- 对应源码：[FFmpeg 8.1.4 原始源码包](https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz)，SHA-256 `8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac`。未修改 FFmpeg 上游源码；实际配置以同时提供的 `build.sh` 为准。
- 分发二进制时，同处提供 `anhe-wma-source-ffmpeg-8.1.4.tar.xz`。该归档包含上述源码、适配层、构建脚本和许可。AnhePlayer 自身的对应源码为同一发布所用的 Git 提交。
- 可修改、重编译、重新链接此组件：解包后执行 `ANHE_WMA_FFMPEG_ARCHIVE="$PWD/ffmpeg-8.1.4.tar.xz" bash build.sh <目标>`。将产物 `.build/<目标>/lib/` 下的 `anhe_wma.lib` 或 `libanhe_wma.a` 放入对应版本 AnhePlayer 源码的 `native/wma/.build/<目标>/lib/`，按该仓库的构建说明重新构建应用。Android 需分别构建两个 ABI，iOS 重新侧载需使用自己的开发者签名。

目标：`windows-x64`（MSVC x64 开发环境与 MSYS2 make）、`linux-x64`（x64 C 编译器和 make）、`macos-arm64`（Xcode 命令行工具）、`android-arm64-v8a` / `android-armeabi-v7a`（Android NDK 29.0.13113456）、`ios-arm64` / `ios-simulator-arm64`（Xcode）。运行 `bash build.sh source <输出路径>` 可生成源码归档。
