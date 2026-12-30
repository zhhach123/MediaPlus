# MediaPlus

[![Release](https://img.shields.io/github/v/release/zhhach123/MediaPlus?label=Release)](https://github.com/zhhach123/MediaPlus/releases/latest)
[![Android](https://img.shields.io/badge/Android-9.0%2B%20(API%2028%2B)-3DDC84?logo=android&logoColor=white)](https://github.com/zhhach123/MediaPlus/releases)
[![Android TV](https://img.shields.io/badge/Android%20TV-MediaPlus%20TV-00A8E8?logo=android&logoColor=white)](https://github.com/zhhach123/MediaPlus/releases/latest)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)

一款基于 **Jetpack Compose + Material 3** 开发的 Android **影视、动漫与无损音乐**聚合应用，现已同时提供 **手机/平板完整版（MediaPlus）** 与 **Android TV / 电视盒子大屏纯净版（MediaPlus TV）**，支持多源聚合搜索、M3U8 智能去广告、离线缓存到自定义目录 / 外置 SD 卡、DLNA 无线投屏及无损音乐歌单导入与批量下载。

## 界面预览

| 影视资源（多源聚合） | 动漫番剧（多站切换） | 无损音乐（在线 / 本地 / 歌单） |
| :---: | :---: | :---: |
| <img src="docs/screenshots/movie.jpg" width="240" alt="影视资源" /> | <img src="docs/screenshots/anime.jpg" width="240" alt="动漫番剧" /> | <img src="docs/screenshots/music.jpg" width="240" alt="无损音乐" /> |

## 下载安装

前往 [GitHub Releases](https://github.com/zhhach123/MediaPlus/releases/latest) 按设备选择对应安装包下载安装（支持 Android 9.0+ / API 28+）：

| 版本 | 安装包命名 | 包名（可共存） | 适用设备 | 说明 |
| :--- | :--- | :--- | :--- | :--- |
| **手机 / 平板版（MediaPlus）** | `MediaPlus-vX.Y.apk` | `com.zhhach.mediaplus` | 手机、平板 | 完整版：在线影视、动漫番剧、无损音乐、LIBVIO 云盘、磁力 BT、离线缓存与 DLNA 投屏 |
| **电视 / 盒子版（MediaPlus TV）** | `MediaPlus-TV-vX.Y.apk` | `com.zhhach.mediaplus.tv` | 智能电视、Android TV 盒子、投影仪 | 大屏纯净观影版：聚焦在线影视与动漫番剧，内置遥控器方向键焦点、左侧导航栏与大屏全屏快捷键 |

> 💡 手机版与 TV 版使用独立包名，可同机共存；TV 版发布包统一在 [GitHub Releases](https://github.com/zhhach123/MediaPlus/releases/latest) 获取。

## 功能特性

### 📺 MediaPlus TV（电视 / 盒子大屏专版）
- **大屏纯净布局**：专注 **在线影视** 与 **动漫番剧** 双核心模块，精简手机端离线缓存、BT 下载、云盘与音乐栏，界面更清爽。
- **专属电视入口与侧边导航**：内置 Android TV 桌面 Banner 图标与左侧固定 `NavigationRail` 导航栏，在线影视支持单行切换浏览 / 收藏 / 观看记录与搜索。
- **遥控器方向键全适配**：全界面卡片、分类标签与选集按钮均支持清晰的遥控器焦点高亮框。
- **电视播放器快捷操控**：默认自动全屏播放，支持遥控器 **左/右键快退/快进 ±10 秒**、**确认/播放键暂停与恢复**、**上/下/菜单键呼出控制栏并自动聚焦播放按钮**。

### 🎬 影视资源
- **在线影视多源聚合**：默认内置爱看机器人（多线直连聚合）+ 7 个直连 M3U8 影视源（含红牛、豪华、金鹰、魔都等），并支持在设置中添加自定义 MacCMS JSON 源。
- **全源并发聚合搜索、收藏与历史**：支持单源 6 秒超时保护、无结果时自动主标题降级重搜、关键词相关度排序与按来源筛选；支持在线影视 **收藏夹** 与 **观看历史续播**。
- **M3U8 智能去广告（默认开启）**：自动识别并过滤 M3U8 播放列表中的插播广告切片（在线播放与离线缓存均生效，可在播放器及设置页随时开关）。
- **M3U8 / MP4 离线缓存**：6 线程并发分片下载、自动去广告、支持 `#EXT-X-KEY` AES-128 解密并合并为本地可离线播放视频；支持单集播放页一键缓存及剧集页选集批量缓存（手机版）。
- **LIBVIO 云盘 & 磁力 BT**：支持 LIBVIO 云盘链接/提取码自动解析、多源磁力搜索，内置 `libtorrent4j` 引擎、动态公共 Tracker 池、后台保活与本地流媒体服务，支持磁力边下边播与离线下载（手机版）。
- **DLNA 无线投屏**：自动发现局域网内的电视 / 盒子设备并一键投屏，兼容在线视频流与本地磁力流。

### 🎞️ 动漫番剧
- 内置 **嘶哩嘶哩（Silisili，默认）**、**稀饭动漫**、**叽哔动漫**、**MuteFun 动漫** 多源架构，支持在设置页自定义各站域名。
- 支持推荐、追番表、关键词搜索、收藏、观看历史记录、Media3 在线播放与离线缓存。

### 🎵 无损音乐（手机版）
- 多线路无损音乐搜索（SQ / HQ 音质标识）、在线试听、LRC 歌词展示与一键下载。
- **歌单批量导入与一键下载**：支持直接粘贴歌曲文本或网易云 / QQ / 酷我 / 酷狗歌单分享链接自动匹配导入，导入后可选择 `320K` 或 `优先无损 FLAC` 一键批量下载（自动跳过已下载曲目）。
- 支持 **自定义播放列表**、**本地音频导入与内嵌封面解析**、**顺序 / 单曲循环 / 随机播放模式**切换，接入 Media3 前台播放服务后台保活与全局迷你播放控制栏。

### 💾 存储路径与外置 SD 卡支持
- 音乐与歌词下载、在线影视/动漫离线缓存、BT 下载与导出均支持 **自定义文件夹** 与 **外置 SD 卡**（SAF 目录授权 / SD 卡应用专属目录）。

## 技术栈

- **UI**：Kotlin + Jetpack Compose + Material 3 + Edge-to-Edge + Android TV Focus
- **音视频**：AndroidX Media3 (`ExoPlayer` / `HLS` / `MediaSession`)
- **网络与解析**：OkHttp + Jsoup + Kotlinx Serialization + Coil 3
- **BT / 投屏**：`libtorrent4j` + SSDP / UPnP DLNA

## 本地编译

```bash
git clone https://github.com/zhhach123/MediaPlus.git
cd MediaPlus

# 编译手机 / 平板版 Release APK
./gradlew :app:assemblePhoneRelease

# 编译 Android TV / 电视盒子版 Release APK
./gradlew :app:assembleTvRelease
```

编译产物分别位于：
- 手机版：`app/build/outputs/apk/phone/release/app-phone-release.apk`
- TV 版：`app/build/outputs/apk/tv/release/app-tv-release.apk`

> 可选：如需自定义签名或应用内更新配置，复制 `secrets.properties.example` 为 `secrets.properties` 并填写对应键值（该文件已被 `.gitignore` 忽略）。
