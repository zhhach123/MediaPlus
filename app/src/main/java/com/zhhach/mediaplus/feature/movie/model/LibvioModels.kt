package com.zhhach.mediaplus.feature.movie.model

enum class LibvioCategory(val label: String, val typeId: Int) {
    HOME("首页推荐", 0),
    MOVIE("电影", 1),
    DRAMA("剧集", 2),
    ANIME("动漫", 4),
    JP_KR("日韩剧", 15),
    US_EU("欧美剧", 16)
}

enum class CloudDriveType(val displayName: String, val hostKeywords: List<String>) {
    QUARK("夸克网盘", listOf("pan.quark.cn", "quark.cn")),
    UC("UC网盘", listOf("drive.uc.cn", "uc.cn")),
    BAIDU("百度网盘", listOf("pan.baidu.com", "yun.baidu.com")),
    XUNLEI("迅雷云盘", listOf("pan.xunlei.com")),
    ALIYUN("阿里云盘", listOf("www.alipan.com", "alipan.com", "www.aliyundrive.com", "aliyundrive.com")),
    TIANYI("天翼云盘", listOf("cloud.189.cn")),
    PAN123("123云盘", listOf("123pan.com", "123684.com", "123865.com", "123912.com")),
    PAN115("115网盘", listOf("115.com", "115cdn.com")),
    OTHER("云盘/外链", emptyList());

    companion object {
        fun detect(urlOrHint: String): CloudDriveType {
            val lower = urlOrHint.lowercase()
            return entries.firstOrNull { type ->
                type.hostKeywords.any { it in lower }
            } ?: when {
                "夸克" in lower || "quark" in lower -> QUARK
                "uc" in lower -> UC
                "百度" in lower || "baidu" in lower -> BAIDU
                "迅雷" in lower || "xunlei" in lower -> XUNLEI
                "阿里" in lower || "ali" in lower -> ALIYUN
                "天翼" in lower || "189" in lower -> TIANYI
                "123" in lower -> PAN123
                "115" in lower -> PAN115
                else -> OTHER
            }
        }

        fun isCloudUrl(url: String): Boolean {
            val lower = url.lowercase()
            return entries.any { type ->
                type.hostKeywords.any { it in lower }
            }
        }
    }
}

data class LibvioItem(
    val id: String,
    val title: String,
    val detailUrl: String,
    val coverUrl: String,
    val badge: String = "",
    val subtitle: String = ""
)

data class LibvioResourceEntry(
    val name: String,
    val playPageUrl: String,
    val directCloudUrl: String = "",
    val extractCode: String = "",
    val driveType: CloudDriveType = CloudDriveType.OTHER
)

data class LibvioLine(
    val name: String,
    val isCloudLine: Boolean,
    val driveHint: CloudDriveType,
    val entries: List<LibvioResourceEntry>
)

data class LibvioDetail(
    val id: String,
    val title: String,
    val detailUrl: String,
    val coverUrl: String,
    val metaLines: List<String> = emptyList(),
    val description: String = "",
    val directCloudLinks: List<LibvioResourceEntry> = emptyList(),
    val lines: List<LibvioLine> = emptyList()
)

data class LibvioResolvedCloudLink(
    val title: String,
    val url: String,
    val driveType: CloudDriveType,
    val extractCode: String = "",
    val isDirectCloud: Boolean = true
)
