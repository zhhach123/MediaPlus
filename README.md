# MediaPlus

一款基于 **Jetpack Compose + Material 3** 开发的 Android 动漫、影视与无损音乐聚合应用。

## 功能特性

- **动漫番剧**：参考 Animius 多源架构，支持多动漫站点聚合浏览、追番时间表、关键词搜索、番剧详情及 Media3 (ExoPlayer) 在线播放。
- **影视资源**：
  - **LIBVIO 云盘**：支持分类浏览、搜索、详情与云盘链接/提取码自动解析，点击跳转系统浏览器或对应网盘 App。
  - **磁力搜索与 BT 播控**：多源磁力搜索，内置 `libtorrent4j` 引擎与本地流媒体代理，支持磁力边下边播与离线下载。
- **无损音乐**：接入无损音乐搜索接口，支持多平台搜索、在线试听、悬浮迷你播放器、LRC 歌词展示/下载及系统下载队列。
- **独立设置与内置更新**：支持自定义音乐/BT 下载路径、各模块资源站点域名切换、缓存清理以及基于蒲公英（Pgyer API v2）的无服务器 APK 检查更新与自动安装。

## 技术栈

- Kotlin + Jetpack Compose (Material 3, Edge-to-Edge)
- Media3 ExoPlayer (HLS / MP4 / 音频播放)
- OkHttp + Jsoup + Kotlinx Serialization + Coil 3
- libtorrent4j (BitTorrent 边下边播 / 离线下载)

## 可选配置：内置 APK 自动更新（蒲公英）

复制根目录的 `secrets.properties.example` 为 `secrets.properties`（已被 `.gitignore` 忽略，不会提交到 Git），填入你的蒲公英 Key 后构建即可：

```properties
pgyer.apiKey=你的蒲公英_App内使用_API_Key
pgyer.appKey=你的蒲公英_App_Key
```

