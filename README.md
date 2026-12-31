# MediaPlus

[![Release](https://img.shields.io/github/v/release/zhhach123/MediaPlus?label=Release)](https://github.com/zhhach123/MediaPlus/releases/latest)
[![Android](https://img.shields.io/badge/Android-9.0%2B%20(API%2028%2B)-3DDC84?logo=android&logoColor=white)](https://github.com/zhhach123/MediaPlus/releases)
[![Android TV](https://img.shields.io/badge/Android%20TV-MediaPlus%20TV-00A8E8?logo=android&logoColor=white)](https://github.com/zhhach123/MediaPlus/releases)
[![Windows](https://img.shields.io/badge/Windows-x64%20EXE-0078D6?logo=windows&logoColor=white)](https://github.com/zhhach123/MediaPlus/releases/tag/pc-v1.8.2)
[![macOS](https://img.shields.io/badge/macOS-Apple%20Silicon%20%2F%20Intel%20DMG-000000?logo=apple&logoColor=white)](https://github.com/zhhach123/MediaPlus/releases/tag/pc-v1.8.2)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Compose Multiplatform](https://img.shields.io/badge/Compose%20Multiplatform-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://www.jetbrains.com/compose-multiplatform/)

一款基于 **Jetpack Compose / Compose Multiplatform + Material 3** 开发的跨平台 **影视、动漫、磁力与无损音乐** 聚合应用，现已全面覆盖 **Android 手机 / 平板完整版（MediaPlus）**、**Android TV / 电视盒子大屏纯净版（MediaPlus TV）** 与 **Windows / macOS 桌面版（MediaPlus PC）**。

支持多源并发聚合搜索、播放器内无感切源续播与实时测速、M3U8 智能去广告、豆瓣片单同步、115 网盘扫码离线秒存、磁力 BT 边下边播、离线缓存、DLNA 无线投屏及无损音乐歌单导入与一键批量下载。

## 界面预览

| 影视资源（多源聚合） | 动漫番剧（多站切换） | 无损音乐（在线 / 本地 / 歌单） |
| :---: | :---: | :---: |
| <img src="docs/screenshots/movie.jpg" width="240" alt="影视资源" /> | <img src="docs/screenshots/anime.jpg" width="240" alt="动漫番剧" /> | <img src="docs/screenshots/music.jpg" width="240" alt="无损音乐" /> |

## 下载安装

前往 [GitHub Releases](https://github.com/zhhach123/MediaPlus/releases) 按设备选择对应安装包下载安装：

| 版本 | 安装包命名 | 适用平台 | 说明 |
| :--- | :--- | :--- | :--- |
| **Android 手机 / 平板版** | `MediaPlus-vX.Y.apk` | Android 9.0+ (API 28+) | 完整版（包名 `com.zhhach.mediaplus`）：在线影视、动漫番剧、无损音乐、LIBVIO 云盘、磁力 BT、115/迅雷联动、离线缓存与 DLNA 投屏 |
| **Android TV / 盒子版** | `MediaPlus-TV-vX.Y.apk` | 智能电视、Android TV 盒子、投影仪 | 大屏纯净版（包名 `com.zhhach.mediaplus.tv`，可与手机版共存）：聚焦在线影视与动漫番剧，内置遥控器方向键焦点、侧边导航栏与大屏全屏快捷键 |
| **Windows PC 版** | [`MediaPlus-Windows-x64.exe`](https://github.com/zhhach123/MediaPlus/releases/download/pc-v1.8.2/MediaPlus-Windows-x64.exe) | Windows 10 / 11 (x64) | 桌面完整版：与手机版功能同步，支持窗口内嵌 64 位 libVLC 解码播放与 PotPlayer / MPV / VLC 外部播放器联动 |
| **macOS Apple Silicon 版** | [`MediaPlus-macOS-AppleSilicon-arm64.dmg`](https://github.com/zhhach123/MediaPlus/releases/download/pc-v1.8.2/MediaPlus-macOS-AppleSilicon-arm64.dmg) | macOS (M1 / M2 / M3 / M4) | 原生 Apple Silicon 桌面完整版，支持内嵌 VLC 或外部 IINA / MPV 播放 |
| **macOS Intel 版** | [`MediaPlus-macOS-Intel-x64.dmg`](https://github.com/zhhach123/MediaPlus/releases/download/pc-v1.8.2/MediaPlus-macOS-Intel-x64.dmg) | macOS (Intel x86_64) | 原生 Intel 芯片桌面完整版 |

> 💡 **PC 桌面端使用提示**：
> - **Windows 内嵌播放**：需安装 **64 位版 VLC**（[win64 官方目录](https://download.videolan.org/pub/videolan/vlc/last/win64/)，或运行 `winget install VideoLAN.VLC --architecture x64`），安装后点击设置页或播放页「重新检测」即可启用窗口内嵌播放；未安装也可直接调用 PotPlayer / MPV / VLC 外部播放。
> - **macOS 首次打开**：因未做 Apple 签名公证，拖入「应用程序」后若提示“已损坏 / 无法验证开发者”，在终端执行 `xattr -cr /Applications/MediaPlus.app` 即可正常打开；安装对应架构的 `VLC.app` 后自动启用内嵌播放。

## 功能特性

### 💻 MediaPlus PC（Windows / macOS 桌面端）
- **与手机端共享核心引擎**：基于 `:shared` + `:desktop` 跨平台模块构建，完整同步在线影视、LIBVIO、磁力 BT、豆瓣片单、115 秒存、全部动漫站点与无损音乐歌单功能。
- **双模式视频播放**：内置基于 `vlcj` 的窗口内嵌解码器（支持全屏、画面比例切换、倍速、音量与键盘快捷键：`Space` 播放/暂停、`←/→` 快退/快进 10s、`↑/↓` 音量、`F` 全屏、`Esc` 退出），同时支持一键调用外部 MPV / PotPlayer / IINA / VLC 播放。
- **本地 M3U8 去广告 & 防盗链代理**：内置轻量本地 HTTP 代理，无论内嵌播放还是外部播放器均自动剔除 HLS 广告切片并注入所需 `Referer` / `User-Agent`。
- **桌面音频与本地曲库**：底部常驻迷你播放器，支持 FLAC / MP3 / M4A 在线试听与同步 LRC 歌词，支持扫描本地音乐文件夹、歌单批量导入与一键下载。

### 📺 MediaPlus TV（电视 / 盒子大屏专版）
- **大屏纯净布局**：专注 **在线影视** 与 **动漫番剧** 双核心模块，精简手机端离线缓存、BT 下载、云盘与音乐栏，界面更清爽。
- **专属电视入口与侧边导航**：内置 Android TV 桌面 Banner 图标与左侧固定 `NavigationRail` 导航栏，在线影视支持单行切换浏览 / 收藏 / 观看记录与搜索。
- **遥控器方向键全适配**：全界面卡片、分类标签与选集按钮均支持清晰的遥控器焦点高亮框。
- **电视播放器快捷操控**：默认自动全屏播放，支持遥控器 **左/右键快退/快进 ±10 秒**、**确认/播放键暂停与恢复**、**上/下/菜单键呼出控制栏并自动聚焦播放按钮**。

### 🎬 影视资源
- **在线影视多源聚合**：默认内置爱看机器人（多线直连聚合）+ 7 个直连 M3U8 影视源（含红牛、豪华、金鹰、魔都等），并支持在设置中添加自定义 MacCMS JSON 源。
- **播放器内切源续播 & 实时测速**：支持在全屏播放页直接切换不同播放线路并**自动跳转续播上次进度**，支持单源测速及多线路并发测速（展示首包延迟与实时带宽）。
- **全源并发聚合搜索、收藏与历史**：支持单源 6 秒超时保护、无结果时自动主标题降级重搜、关键词相关度排序与按来源筛选；支持在线影视 **收藏夹** 与 **观看历史续播**。
- **M3U8 智能去广告（默认开启）**：自动识别并过滤 M3U8 播放列表中的插播广告切片（在线播放与离线缓存均生效，可在播放器及设置页随时开关）。
- **豆瓣片单同步**：支持绑定豆瓣账号 / ID，同步个人「想看 / 在看 / 看过」片单，一键跳转全源影视或磁力搜索。
- **LIBVIO 云盘、Cue 多源磁力 & 云盘秒存**：支持 LIBVIO 云盘链接/提取码自动解析、多源 4K / 高清磁力搜索，支持 **115 网盘扫码登录与一键离线秒存**、手机端迅雷联动，以及内置 `libtorrent4j` 引擎实现磁力边下边播与离线下载。
- **M3U8 / MP4 离线缓存 & DLNA 投屏**：支持多线程分片下载、AES-128 解密合并与局域网电视/盒子一键无线投屏。

### 🎞️ 动漫番剧
- 内置 **嘶哩嘶哩（Silisili，默认）**、**稀饭动漫**、**叽哔动漫**、**MuteFun 动漫**、**AGE 动漫**、**Girigiri**、**次元城**、**NT 动漫** 多源架构，支持在设置页自定义各站域名。
- 支持推荐、追番表、关键词搜索、收藏、观看历史记录、全屏切源续播、线路测速与离线缓存。

### 🎵 无损音乐（手机版 & PC 版）
- 多线路无损音乐搜索（SQ / HQ 音质标识）、在线试听、LRC 歌词展示与一键下载。
- **歌单批量导入与一键下载**：支持直接粘贴歌曲文本或网易云 / QQ / 酷我 / 酷狗歌单分享链接自动匹配导入，导入后可选择 `320K` 或 `优先无损 FLAC` 一键批量下载（自动跳过已下载曲目）。
- 支持 **自定义播放列表**、**本地音频导入与内嵌封面解析**、**顺序 / 单曲循环 / 随机播放模式**切换，全局迷你播放控制栏常驻。

### 💾 存储路径与外置 SD 卡支持
- 音乐与歌词下载、在线影视/动漫离线缓存、BT 下载与导出均支持 **自定义文件夹**；Android 端支持外置 SD 卡（SAF 目录授权 / SD 卡应用专属目录）。

## 技术栈

- **跨平台共享层 (`:shared`)**：纯 JVM Kotlin 业务模块（网络爬虫、多源搜索、M3U8 去广告核心、豆瓣 / 115 / 歌单解析、线路测速、本地 BT HTTP 流服务）
- **UI**：Kotlin + Jetpack Compose / Compose Multiplatform + Material 3 + Edge-to-Edge + Android TV Focus
- **音视频**：Android 端使用 AndroidX Media3 (`ExoPlayer` / `HLS` / `MediaSession`)；PC 端使用 `vlcj` (`libVLC`) + `mp3spi` / `jflac` + 本地 M3U8 代理
- **网络与解析**：OkHttp + Jsoup + Kotlinx Serialization + Coil 3
- **BT / 投屏**：`libtorrent4j` + SSDP / UPnP DLNA

## 本地编译

```bash
git clone https://github.com/zhhach123/MediaPlus.git
cd MediaPlus

# Android 手机 / 平板版 Release APK
./gradlew :app:assemblePhoneRelease

# Android TV / 电视盒子版 Release APK
./gradlew :app:assembleTvRelease

# PC 桌面端直接运行调试
./gradlew :desktop:run -PdesktopOnly=true

# 打包 Windows 安装包（需在 Windows 上执行，JDK 21含 jpackage）
./gradlew :desktop:packageExe -PdesktopOnly=true

# 打包 macOS DMG 安装包（需在 macOS 上执行，或推送 pc-v* 标签由 GitHub Actions 自动构建）
./gradlew :desktop:packageDmg -PdesktopOnly=true
```

编译产物分别位于：
- 手机版：`app/build/outputs/apk/phone/release/app-phone-release.apk`
- TV 版：`app/build/outputs/apk/tv/release/app-tv-release.apk`
- Windows 版：`desktop/build/compose/binaries/main/exe/`
- macOS 版：`desktop/build/compose/binaries/main/dmg/`

> 可选：如需自定义签名或应用内更新配置，复制 `secrets.properties.example` 为 `secrets.properties` 并填写对应键值（该文件已被 `.gitignore` 忽略）。
