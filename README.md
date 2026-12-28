# MediaPlus

一款基于 **Jetpack Compose + Material 3** 开发的 Android 影视、动漫与无损音乐聚合应用。

## 下载安装

前往 [GitHub Releases](https://github.com/zhhach123/MediaPlus/releases) 下载最新版本的 APK 安装包。

## 功能特性

- **影视资源**：
  - **在线影视（多源聚合）**：内置爱看机器人 + 7 个直连 M3U8 影视源（含红牛、豪华、金鹰、魔都等），支持多源并发聚合搜索、标题降级匹配、来源筛选以及自定义 MacCMS JSON 源。
  - **M3U8 智能去广告**：自动识别并过滤 M3U8 播放列表中的插播广告切片（在线播放与离线缓存均生效）。
  - **M3U8 / MP4 离线缓存**：6 线程并发分片下载、自动去广告与 AES-128 解密合并，支持保存到自定义目录或外置 SD 卡，并统一管理离线播放。
  - **LIBVIO 云盘与磁力 BT**：支持 LIBVIO 云盘解析、多源磁力搜索与 `libtorrent4j` 边下边播 / 离线下载。
  - **DLNA 无线投屏**：支持局域网自动发现电视 / 盒子设备并一键投屏，兼容本地磁力流与在线视频。
- **动漫番剧**：内置 Silisili（默认）、稀饭动漫、MuteFun、羁绊动漫等多源架构，支持番剧检索、追番时间表、收藏/历史记录、在线播放与离线缓存。
- **无损音乐**：支持多平台无损音乐搜索、在线试听、自定义播放列表、本地歌曲扫描与播放、顺序/循环/随机播放模式、后台前台服务保活、悬浮迷你播放栏与 LRC 歌词下载。
- **自定义存储与 SD 卡支持**：音乐、在线影视/动漫离线缓存、BT 下载与导出均支持自定义目录及外置 SD 卡（SAF / 应用专属目录）。

## 技术栈

- Kotlin + Jetpack Compose (Material 3, Edge-to-Edge)
- Media3 ExoPlayer & MediaSession (HLS / MP4 / 后台音频保活)
- OkHttp + Jsoup + Kotlinx Serialization + Coil 3
- libtorrent4j (BitTorrent 边下边播 / 离线下载)
- SSDP / UPnP DLNA 局域网投屏
