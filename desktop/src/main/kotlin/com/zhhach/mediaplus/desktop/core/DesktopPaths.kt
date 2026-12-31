package com.zhhach.mediaplus.desktop.core

import com.zhhach.mediaplus.core.storage.FileKeyValueStore
import com.zhhach.mediaplus.core.storage.KeyValueStore
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

object DesktopPlatform {
    val osName: String = System.getProperty("os.name").orEmpty().lowercase()
    val isWindows: Boolean = osName.contains("win")
    val isMac: Boolean = osName.contains("mac")
    val isLinux: Boolean = !isWindows && !isMac

    val displayName: String
        get() = when {
            isWindows -> "Windows"
            isMac -> "macOS"
            else -> "Linux"
        }
}

object DesktopPaths {
    val appDataRoot: File by lazy {
        val home = System.getProperty("user.home") ?: "."
        val dir = when {
            DesktopPlatform.isWindows -> {
                val appData = System.getenv("APPDATA")
                if (!appData.isNullOrBlank()) File(appData, "MediaPlus")
                else File(home, ".mediaplus")
            }
            DesktopPlatform.isMac -> File(home, "Library/Application Support/MediaPlus")
            else -> File(home, ".local/share/MediaPlus")
        }
        dir.mkdirs()
        dir
    }

    val prefsDir: File by lazy {
        File(appDataRoot, "prefs").apply { mkdirs() }
    }

    val cacheDir: File by lazy {
        File(appDataRoot, "cache").apply { mkdirs() }
    }

    val defaultMusicDownloadDir: File by lazy {
        val home = System.getProperty("user.home") ?: "."
        File(File(home, "Music"), "MediaPlus").apply { mkdirs() }
    }

    val defaultVideoCacheDir: File by lazy {
        val home = System.getProperty("user.home") ?: "."
        File(File(home, "Videos"), "MediaPlus").apply { mkdirs() }
    }

    val defaultTorrentDownloadDir: File by lazy {
        val home = System.getProperty("user.home") ?: "."
        File(File(home, "Downloads"), "MediaPlus_BT").apply { mkdirs() }
    }

    private val storeCache = mutableMapOf<String, FileKeyValueStore>()

    @Synchronized
    fun prefs(name: String): KeyValueStore {
        return storeCache.getOrPut(name) {
            FileKeyValueStore(File(prefsDir, "$name.properties"))
        }
    }

    fun computeDirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearCacheDir(keepCatalogDb: Boolean = true): Long {
        var freed = 0L
        cacheDir.listFiles()?.forEach { child ->
            if (keepCatalogDb && child.name.startsWith("media_catalog")) return@forEach
            val size = computeDirSizeBytes(child)
            if (child.deleteRecursively()) freed += size
        }
        return freed
    }
}

data class ExternalPlayerCandidate(
    val id: String,
    val label: String,
    val executable: String
)

object DesktopSystemActions {

    fun copyToClipboard(text: String) {
        runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
        }
    }

    fun openUrl(url: String): Boolean {
        return runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
                true
            } else {
                when {
                    DesktopPlatform.isWindows -> ProcessBuilder("cmd", "/c", "start", "", url).start()
                    DesktopPlatform.isMac -> ProcessBuilder("open", url).start()
                    else -> ProcessBuilder("xdg-open", url).start()
                }
                true
            }
        }.getOrDefault(false)
    }

    fun openFileOrFolder(file: File): Boolean {
        if (!file.exists()) file.mkdirs()
        return runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file)
                true
            } else {
                when {
                    DesktopPlatform.isWindows -> ProcessBuilder("explorer", file.absolutePath).start()
                    DesktopPlatform.isMac -> ProcessBuilder("open", file.absolutePath).start()
                    else -> ProcessBuilder("xdg-open", file.absolutePath).start()
                }
                true
            }
        }.getOrDefault(false)
    }

    fun pickDirectory(title: String, initialDir: File? = null): File? {
        var result: File? = null
        val runnable = Runnable {
            val chooser = JFileChooser(initialDir ?: File(System.getProperty("user.home") ?: ".")).apply {
                dialogTitle = title
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                isAcceptAllFileFilterUsed = false
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                result = chooser.selectedFile
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run()
        } else {
            runCatching { SwingUtilities.invokeAndWait(runnable) }
        }
        return result
    }

    fun pickAudioFiles(title: String = "选择本地音频文件"): List<File> {
        var files: List<File> = emptyList()
        val runnable = Runnable {
            val chooser = JFileChooser(File(System.getProperty("user.home") ?: ".")).apply {
                dialogTitle = title
                fileSelectionMode = JFileChooser.FILES_ONLY
                isMultiSelectionEnabled = true
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                files = chooser.selectedFiles?.toList().orEmpty()
            }
        }
        if (SwingUtilities.isEventDispatchThread()) {
            runnable.run()
        } else {
            runCatching { SwingUtilities.invokeAndWait(runnable) }
        }
        return files
    }

    fun detectExternalPlayers(customPath: String = ""): List<ExternalPlayerCandidate> {
        val list = mutableListOf<ExternalPlayerCandidate>()
        if (customPath.isNotBlank() && File(customPath).exists()) {
            list += ExternalPlayerCandidate("custom", "自定义播放器", customPath)
        }
        if (DesktopPlatform.isWindows) {
            val pf = System.getenv("ProgramFiles") ?: "C:\\Program Files"
            val pf86 = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
            val localApp = System.getenv("LOCALAPPDATA") ?: ""
            val candidates = listOf(
                Triple("potplayer", "PotPlayer", listOf(
                    "$pf\\DAUM\\PotPlayer\\PotPlayerMini64.exe",
                    "$pf86\\DAUM\\PotPlayer\\PotPlayerMini.exe"
                )),
                Triple("mpv", "MPV", listOf(
                    "$pf\\mpv\\mpv.exe",
                    "$localApp\\Programs\\mpv\\mpv.exe",
                    "C:\\mpv\\mpv.exe"
                )),
                Triple("vlc", "VLC", listOf(
                    "$pf\\VideoLAN\\VLC\\vlc.exe",
                    "$pf86\\VideoLAN\\VLC\\vlc.exe"
                ))
            )
            for ((id, label, paths) in candidates) {
                val found = paths.firstOrNull { File(it).isFile }
                if (found != null) list += ExternalPlayerCandidate(id, label, found)
            }
        } else if (DesktopPlatform.isMac) {
            val candidates = listOf(
                Triple("iina", "IINA", listOf("/Applications/IINA.app/Contents/MacOS/iina-cli", "/Applications/IINA.app")),
                Triple("mpv", "MPV", listOf("/opt/homebrew/bin/mpv", "/usr/local/bin/mpv", "/Applications/mpv.app/Contents/MacOS/mpv")),
                Triple("vlc", "VLC", listOf("/Applications/VLC.app/Contents/MacOS/VLC"))
            )
            for ((id, label, paths) in candidates) {
                val found = paths.firstOrNull { File(it).exists() }
                if (found != null) list += ExternalPlayerCandidate(id, label, found)
            }
        } else {
            listOf("mpv" to "MPV", "vlc" to "VLC").forEach { (cmd, label) ->
                val f = listOf("/usr/bin/$cmd", "/usr/local/bin/$cmd").firstOrNull { File(it).isFile }
                if (f != null) list += ExternalPlayerCandidate(cmd, label, f)
            }
        }
        return list
    }

    fun launchExternalPlayer(
        url: String,
        title: String = "",
        headers: Map<String, String> = emptyMap(),
        preferredPath: String = ""
    ): Result<String> = runCatching {
        val detected = detectExternalPlayers(preferredPath)
        val candidate = detected.firstOrNull()
        val referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value
        val userAgent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value

        if (candidate != null) {
            val exe = candidate.executable
            val lower = exe.lowercase()
            val cmd = when {
                lower.endsWith(".app") && DesktopPlatform.isMac -> listOf("open", "-a", exe, url)
                lower.contains("mpv") -> buildList {
                    add(exe)
                    if (title.isNotBlank()) add("--force-media-title=$title")
                    if (!referer.isNullOrBlank()) add("--referrer=$referer")
                    if (!userAgent.isNullOrBlank()) add("--user-agent=$userAgent")
                    add(url)
                }
                lower.contains("vlc") -> buildList {
                    add(exe)
                    if (title.isNotBlank()) add("--meta-title=$title")
                    if (!referer.isNullOrBlank()) add(":http-referrer=$referer")
                    if (!userAgent.isNullOrBlank()) add(":http-user-agent=$userAgent")
                    add(url)
                }
                else -> listOf(exe, url)
            }
            ProcessBuilder(cmd).start()
            "已使用 ${candidate.label} 打开播放"
        } else {
            val file = File(url)
            if (file.exists()) {
                openFileOrFolder(file)
                "已调用系统默认播放器打开本地文件"
            } else {
                openUrl(url)
                "未检测到 MPV/PotPlayer/VLC/IINA，已调用系统默认方式打开"
            }
        }
    }
}
