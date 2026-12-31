import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(17)
}

sourceSets {
    main {
        resources.srcDir("../app/src/main/assets")
    }
}

val osName = System.getProperty("os.name").lowercase()

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.vlcj)
    implementation(libs.sqlite.jdbc)
    implementation(libs.mp3spi)
    implementation(libs.jflac)

    implementation(libs.libtorrent4j)
    when {
        osName.contains("win") -> implementation(libs.libtorrent4j.windows)
        osName.contains("mac") -> implementation(libs.libtorrent4j.macos)
        else -> implementation(libs.libtorrent4j.linux)
    }
}

fun findJpackageHome(): String? {
    val exeName = if (osName.contains("win")) "jpackage.exe" else "jpackage"
    fun hasJpackage(dir: File?): Boolean = dir != null && File(dir, "bin/$exeName").isFile

    val currentHome = File(System.getProperty("java.home"))
    if (hasJpackage(currentHome)) return currentHome.absolutePath

    val envJavaHome = System.getenv("JAVA_HOME")?.let(::File)
    if (hasJpackage(envJavaHome)) return envJavaHome!!.absolutePath

    val gradleJdks = File(System.getProperty("user.home"), ".gradle/jdks")
    gradleJdks.listFiles()
        ?.sortedByDescending { it.name }
        ?.firstOrNull { hasJpackage(it) }
        ?.let { return it.absolutePath }

    return null
}

compose.desktop {
    application {
        mainClass = "com.zhhach.mediaplus.desktop.MainKt"
        findJpackageHome()?.let { javaHome = it }
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1536m")

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Exe)
            packageName = "MediaPlus"
            packageVersion = "1.8.2"
            description = "MediaPlus PC - Movies, Anime, Music & Magnet Desktop Player"
            vendor = "MediaPlus"

            modules(
                "java.sql",
                "java.naming",
                "java.desktop",
                "java.logging",
                "java.management",
                "java.net.http",
                "jdk.unsupported"
            )

            windows {
                menuGroup = "MediaPlus"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "8d91c4a2-7b4e-4d1c-9f25-3e6b2a10d8c1"
            }

            macOS {
                bundleID = "com.zhhach.mediaplus.desktop"
            }
        }
    }
}
