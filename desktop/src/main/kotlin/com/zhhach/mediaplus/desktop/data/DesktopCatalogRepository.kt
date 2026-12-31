package com.zhhach.mediaplus.desktop.data

import com.zhhach.mediaplus.core.storage.KeyValueStore
import com.zhhach.mediaplus.core.storage.edit
import com.zhhach.mediaplus.desktop.core.DesktopPaths
import com.zhhach.mediaplus.feature.catalog.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.zip.GZIPInputStream

class DesktopCatalogRepository(
    private val prefs: KeyValueStore = DesktopPaths.prefs("catalog_local_prefs")
) {
    companion object {
        private const val RESOURCE_PATH = "/media_catalog_v1.bin"
        private const val DB_FILE_NAME = "media_catalog_v1.db"
        private const val KEY_EXTRACTED_VERSION = "extracted_version"
        private const val KEY_FAVORITE_IDS = "favorite_javdb_ids"
        private const val DB_VERSION = 1
        const val DEFAULT_PAGE_SIZE = 48
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val dbLock = Any()

    @Volatile
    private var connection: Connection? = null

    private fun ensureConnection(): Connection {
        connection?.takeIf { !it.isClosed }?.let { return it }
        synchronized(dbLock) {
            connection?.takeIf { !it.isClosed }?.let { return it }
            Class.forName("org.sqlite.JDBC")
            val dbFile = File(DesktopPaths.cacheDir, DB_FILE_NAME)
            val extractedVersion = prefs.getInt(KEY_EXTRACTED_VERSION, 0)
            if (!dbFile.exists() || dbFile.length() < 100_000L || extractedVersion != DB_VERSION) {
                val tmpFile = File(DesktopPaths.cacheDir, "$DB_FILE_NAME.tmp")
                if (tmpFile.exists()) tmpFile.delete()
                val resStream = javaClass.getResourceAsStream(RESOURCE_PATH)
                    ?: error("内置资源库文件缺失：$RESOURCE_PATH")
                resStream.use { rawIn ->
                    GZIPInputStream(rawIn, 64 * 1024).use { gzIn ->
                        tmpFile.outputStream().use { out ->
                            gzIn.copyTo(out, bufferSize = 64 * 1024)
                        }
                    }
                }
                if (dbFile.exists()) dbFile.delete()
                if (!tmpFile.renameTo(dbFile)) {
                    tmpFile.copyTo(dbFile, overwrite = true)
                    tmpFile.delete()
                }
                prefs.edit { putInt(KEY_EXTRACTED_VERSION, DB_VERSION) }
            }
            val conn = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
            connection = conn
            return conn
        }
    }

    fun getFavoriteIds(): Set<String> = prefs.getStringSet(KEY_FAVORITE_IDS)

    fun toggleFavorite(javdbId: String): Set<String> {
        val updated = getFavoriteIds().toMutableSet()
        if (!updated.add(javdbId)) updated.remove(javdbId)
        prefs.edit { putStringSet(KEY_FAVORITE_IDS, updated) }
        return updated
    }

    suspend fun getStats(): CatalogStats = withContext(Dispatchers.IO) {
        val conn = ensureConnection()
        fun countTable(table: String): Int = conn.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM $table").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
        CatalogStats(
            videoCount = countTable("videos"),
            categoryCount = countTable("categories"),
            actorCount = countTable("actors"),
            listCount = countTable("lists")
        )
    }

    suspend fun getCategories(): List<CatalogFacet> = withContext(Dispatchers.IO) {
        val conn = ensureConnection()
        val result = ArrayList<CatalogFacet>(300)
        conn.createStatement().use { st ->
            st.executeQuery(
                """
                SELECT c.name, COUNT(*) AS n
                FROM categories c
                JOIN video_categories vc ON vc.category_id = c.id
                GROUP BY c.id
                ORDER BY n DESC, c.name ASC
                """.trimIndent()
            ).use { rs ->
                while (rs.next()) {
                    result.add(CatalogFacet(name = rs.getString(1).orEmpty(), count = rs.getInt(2)))
                }
            }
        }
        result
    }

    suspend fun getActors(): List<CatalogFacet> = withContext(Dispatchers.IO) {
        val conn = ensureConnection()
        val result = ArrayList<CatalogFacet>(2600)
        conn.createStatement().use { st ->
            st.executeQuery(
                """
                SELECT a.name, a.gender, COUNT(*) AS n
                FROM actors a
                JOIN video_actors va ON va.actor_id = a.id
                GROUP BY a.id
                ORDER BY n DESC, a.name ASC
                """.trimIndent()
            ).use { rs ->
                while (rs.next()) {
                    result.add(
                        CatalogFacet(
                            name = rs.getString(1).orEmpty(),
                            gender = rs.getString(2)?.takeIf { it.isNotBlank() },
                            count = rs.getInt(3)
                        )
                    )
                }
            }
        }
        result
    }

    suspend fun queryItems(
        query: String,
        categories: List<String>,
        actors: List<String>,
        matchMode: CatalogMatchMode = CatalogMatchMode.ALL,
        sortOrder: CatalogSortOrder,
        onlyWithLinks: Boolean,
        onlyFavorites: Boolean,
        favoriteIds: Set<String>,
        page: Int,
        pageSize: Int = DEFAULT_PAGE_SIZE
    ): CatalogPageResult = withContext(Dispatchers.IO) {
        val conn = ensureConnection()
        val whereParts = mutableListOf<String>()
        val args = mutableListOf<String>()

        if (onlyFavorites) {
            if (favoriteIds.isEmpty()) return@withContext CatalogPageResult(emptyList(), 0, 1, 1)
            val ph = favoriteIds.joinToString(",") { "?" }
            whereParts.add("v.javdb_id IN ($ph)")
            args.addAll(favoriteIds)
        }

        val cleanCategories = categories.filter { it.isNotBlank() }.distinct()
        if (cleanCategories.isNotEmpty()) {
            val ph = cleanCategories.joinToString(",") { "?" }
            if (matchMode == CatalogMatchMode.ALL && cleanCategories.size > 1) {
                whereParts.add(
                    """
                    v.id IN (
                        SELECT vc.video_id FROM video_categories vc
                        JOIN categories c ON c.id = vc.category_id
                        WHERE c.name IN ($ph)
                        GROUP BY vc.video_id
                        HAVING COUNT(DISTINCT c.name) = ${cleanCategories.size}
                    )
                    """.trimIndent()
                )
            } else {
                whereParts.add(
                    """
                    v.id IN (
                        SELECT vc.video_id FROM video_categories vc
                        JOIN categories c ON c.id = vc.category_id
                        WHERE c.name IN ($ph)
                    )
                    """.trimIndent()
                )
            }
            args.addAll(cleanCategories)
        }

        val cleanActors = actors.filter { it.isNotBlank() }.distinct()
        if (cleanActors.isNotEmpty()) {
            val ph = cleanActors.joinToString(",") { "?" }
            if (matchMode == CatalogMatchMode.ALL && cleanActors.size > 1) {
                whereParts.add(
                    """
                    v.id IN (
                        SELECT va.video_id FROM video_actors va
                        JOIN actors a ON a.id = va.actor_id
                        WHERE a.name IN ($ph)
                        GROUP BY va.video_id
                        HAVING COUNT(DISTINCT a.name) = ${cleanActors.size}
                    )
                    """.trimIndent()
                )
            } else {
                whereParts.add(
                    """
                    v.id IN (
                        SELECT va.video_id FROM video_actors va
                        JOIN actors a ON a.id = va.actor_id
                        WHERE a.name IN ($ph)
                    )
                    """.trimIndent()
                )
            }
            args.addAll(cleanActors)
        }

        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            whereParts.add("(v.code LIKE ? OR v.title LIKE ?)")
            args.add("%$trimmed%")
            args.add("%$trimmed%")
        }

        if (onlyWithLinks) {
            whereParts.add("v.download_links IS NOT NULL AND v.download_links != '' AND v.download_links != '[]'")
        }

        val whereClause = if (whereParts.isEmpty()) "" else "WHERE ${whereParts.joinToString(" AND ")}"

        val total = conn.prepareStatement("SELECT COUNT(*) FROM videos v $whereClause").use { ps ->
            args.forEachIndexed { idx, v -> ps.setString(idx + 1, v) }
            ps.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

        val safePageSize = pageSize.coerceAtLeast(1)
        val totalPages = maxOf(1, (total + safePageSize - 1) / safePageSize)
        val safePage = page.coerceIn(1, totalPages)
        val offset = (safePage - 1) * safePageSize

        val items = ArrayList<CatalogItem>(safePageSize)
        conn.prepareStatement(
            """
            SELECT v.id, v.javdb_id, v.code, v.title, v.cover_url, v.release_date,
                   v.duration, v.score, v.score_count, v.detail_url, v.download_links
            FROM videos v
            $whereClause
            ORDER BY ${sortOrder.orderBySql}
            LIMIT $safePageSize OFFSET $offset
            """.trimIndent()
        ).use { ps ->
            args.forEachIndexed { idx, v -> ps.setString(idx + 1, v) }
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    val rawLinks = rs.getString(11).orEmpty()
                    val scoreObj = rs.getObject(8)
                    val scoreCountObj = rs.getObject(9)
                    items.add(
                        CatalogItem(
                            id = rs.getLong(1),
                            javdbId = rs.getString(2).orEmpty(),
                            code = rs.getString(3).orEmpty(),
                            title = rs.getString(4).orEmpty(),
                            coverUrl = rs.getString(5).orEmpty(),
                            releaseDate = rs.getString(6).orEmpty(),
                            duration = rs.getString(7).orEmpty(),
                            score = (scoreObj as? Number)?.toDouble(),
                            scoreCount = (scoreCountObj as? Number)?.toInt(),
                            detailUrl = rs.getString(10).orEmpty(),
                            hasMagnet = rawLinks.contains("magnet:", ignoreCase = true),
                            hasEd2k = rawLinks.contains("ed2k://", ignoreCase = true)
                        )
                    )
                }
            }
        }

        CatalogPageResult(items = items, totalCount = total, page = safePage, totalPages = totalPages)
    }

    suspend fun getDetail(javdbId: String): CatalogDetail? = withContext(Dispatchers.IO) {
        val conn = ensureConnection()
        var item: CatalogItem? = null
        var rawLinks = ""
        conn.prepareStatement(
            """
            SELECT id, javdb_id, code, title, cover_url, release_date,
                   duration, score, score_count, detail_url, download_links
            FROM videos
            WHERE javdb_id = ?
            LIMIT 1
            """.trimIndent()
        ).use { ps ->
            ps.setString(1, javdbId)
            ps.executeQuery().use { rs ->
                if (rs.next()) {
                    rawLinks = rs.getString(11).orEmpty()
                    val scoreObj = rs.getObject(8)
                    val scoreCountObj = rs.getObject(9)
                    item = CatalogItem(
                        id = rs.getLong(1),
                        javdbId = rs.getString(2).orEmpty(),
                        code = rs.getString(3).orEmpty(),
                        title = rs.getString(4).orEmpty(),
                        coverUrl = rs.getString(5).orEmpty(),
                        releaseDate = rs.getString(6).orEmpty(),
                        duration = rs.getString(7).orEmpty(),
                        score = (scoreObj as? Number)?.toDouble(),
                        scoreCount = (scoreCountObj as? Number)?.toInt(),
                        detailUrl = rs.getString(10).orEmpty(),
                        hasMagnet = rawLinks.contains("magnet:", ignoreCase = true),
                        hasEd2k = rawLinks.contains("ed2k://", ignoreCase = true)
                    )
                }
            }
        }
        val resolved = item ?: return@withContext null

        val categories = mutableListOf<String>()
        conn.prepareStatement(
            "SELECT c.name FROM categories c JOIN video_categories vc ON vc.category_id = c.id WHERE vc.video_id = ? ORDER BY c.name ASC"
        ).use { ps ->
            ps.setLong(1, resolved.id)
            ps.executeQuery().use { rs -> while (rs.next()) categories.add(rs.getString(1).orEmpty()) }
        }

        val actors = mutableListOf<CatalogActorRef>()
        conn.prepareStatement(
            "SELECT a.name, a.gender FROM actors a JOIN video_actors va ON va.actor_id = a.id WHERE va.video_id = ? ORDER BY a.name ASC"
        ).use { ps ->
            ps.setLong(1, resolved.id)
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    actors.add(CatalogActorRef(rs.getString(1).orEmpty(), rs.getString(2)?.takeIf { it.isNotBlank() }))
                }
            }
        }

        val lists = mutableListOf<CatalogListRef>()
        conn.prepareStatement(
            "SELECT l.id, l.name FROM lists l JOIN video_lists vl ON vl.list_id = l.id WHERE vl.video_id = ? ORDER BY l.name ASC"
        ).use { ps ->
            ps.setLong(1, resolved.id)
            ps.executeQuery().use { rs ->
                while (rs.next()) lists.add(CatalogListRef(rs.getString(1).orEmpty(), rs.getString(2).orEmpty()))
            }
        }

        CatalogDetail(
            item = resolved,
            categories = categories,
            actors = actors,
            lists = lists,
            downloadLinks = parseDownloadLinks(rawLinks)
        )
    }

    private fun parseDownloadLinks(raw: String): List<String> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching {
            json.parseToJsonElement(raw).jsonArray
                .mapNotNull { el -> runCatching { el.jsonPrimitive.content.trim() }.getOrNull() }
                .filter { it.isNotBlank() }
                .distinct()
                .sortedBy { link ->
                    when {
                        link.startsWith("magnet:", true) -> 0
                        link.startsWith("ed2k://", true) -> 1
                        else -> 2
                    }
                }
        }.getOrDefault(emptyList())
    }

    fun close() {
        runCatching { connection?.close() }
        connection = null
    }
}
