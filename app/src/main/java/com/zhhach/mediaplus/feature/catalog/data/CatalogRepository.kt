package com.zhhach.mediaplus.feature.catalog.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.edit
import com.zhhach.mediaplus.feature.catalog.model.CatalogActorRef
import com.zhhach.mediaplus.feature.catalog.model.CatalogDetail
import com.zhhach.mediaplus.feature.catalog.model.CatalogFacet
import com.zhhach.mediaplus.feature.catalog.model.CatalogItem
import com.zhhach.mediaplus.feature.catalog.model.CatalogListRef
import com.zhhach.mediaplus.feature.catalog.model.CatalogMatchMode
import com.zhhach.mediaplus.feature.catalog.model.CatalogPageResult
import com.zhhach.mediaplus.feature.catalog.model.CatalogSortOrder
import com.zhhach.mediaplus.feature.catalog.model.CatalogStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.zip.GZIPInputStream

class CatalogRepository(private val appContext: Context) {

    companion object {
        private const val ASSET_NAME = "media_catalog_v1.bin"
        private const val DB_FILE_NAME = "media_catalog_v1.db"
        private const val PREFS_NAME = "catalog_local_prefs"
        private const val KEY_EXTRACTED_VERSION = "extracted_version"
        private const val KEY_FAVORITE_IDS = "favorite_javdb_ids"
        private const val DB_VERSION = 1
        const val DEFAULT_PAGE_SIZE = 48
    }

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val dbLock = Any()

    @Volatile
    private var database: SQLiteDatabase? = null

    private fun ensureDatabaseOpen(): SQLiteDatabase {
        database?.takeIf { it.isOpen }?.let { return it }
        synchronized(dbLock) {
            database?.takeIf { it.isOpen }?.let { return it }
            val dbFile = File(appContext.filesDir, DB_FILE_NAME)
            val extractedVersion = prefs.getInt(KEY_EXTRACTED_VERSION, 0)
            if (!dbFile.exists() || dbFile.length() < 100_000L || extractedVersion != DB_VERSION) {
                val tmpFile = File(appContext.filesDir, "$DB_FILE_NAME.tmp")
                if (tmpFile.exists()) tmpFile.delete()
                appContext.assets.open(ASSET_NAME).use { rawIn ->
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
            val opened = SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            database = opened
            return opened
        }
    }

    fun getFavoriteIds(): Set<String> =
        prefs.getStringSet(KEY_FAVORITE_IDS, emptySet()).orEmpty().toSet()

    fun toggleFavorite(javdbId: String): Set<String> {
        val updated = getFavoriteIds().toMutableSet()
        if (!updated.add(javdbId)) {
            updated.remove(javdbId)
        }
        prefs.edit { putStringSet(KEY_FAVORITE_IDS, updated) }
        return updated
    }

    suspend fun getStats(): CatalogStats = withContext(Dispatchers.IO) {
        val db = ensureDatabaseOpen()
        fun countTable(table: String): Int =
            db.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        CatalogStats(
            videoCount = countTable("videos"),
            categoryCount = countTable("categories"),
            actorCount = countTable("actors"),
            listCount = countTable("lists")
        )
    }

    suspend fun getCategories(): List<CatalogFacet> = withContext(Dispatchers.IO) {
        val db = ensureDatabaseOpen()
        val result = ArrayList<CatalogFacet>(300)
        db.rawQuery(
            """
            SELECT c.name, COUNT(*) AS n
            FROM categories c
            JOIN video_categories vc ON vc.category_id = c.id
            GROUP BY c.id
            ORDER BY n DESC, c.name ASC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                result.add(CatalogFacet(name = c.getString(0), count = c.getInt(1)))
            }
        }
        result
    }

    suspend fun getActors(): List<CatalogFacet> = withContext(Dispatchers.IO) {
        val db = ensureDatabaseOpen()
        val result = ArrayList<CatalogFacet>(2600)
        db.rawQuery(
            """
            SELECT a.name, a.gender, COUNT(*) AS n
            FROM actors a
            JOIN video_actors va ON va.actor_id = a.id
            GROUP BY a.id
            ORDER BY n DESC, a.name ASC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    CatalogFacet(
                        name = c.getString(0),
                        gender = c.getString(1)?.takeIf { it.isNotBlank() },
                        count = c.getInt(2)
                    )
                )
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
        val db = ensureDatabaseOpen()
        val whereParts = mutableListOf<String>()
        val args = mutableListOf<String>()

        if (onlyFavorites) {
            if (favoriteIds.isEmpty()) {
                return@withContext CatalogPageResult(emptyList(), 0, 1, 1)
            }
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

        val trimmedQuery = query.trim()
        if (trimmedQuery.isNotEmpty()) {
            whereParts.add("(v.code LIKE ? OR v.title LIKE ?)")
            val pattern = "%$trimmedQuery%"
            args.add(pattern)
            args.add(pattern)
        }

        if (onlyWithLinks) {
            whereParts.add("v.download_links IS NOT NULL AND v.download_links != '' AND v.download_links != '[]'")
        }

        val whereClause = if (whereParts.isEmpty()) "" else "WHERE ${whereParts.joinToString(" AND ")}"
        val argsArray = args.toTypedArray()

        val total = db.rawQuery("SELECT COUNT(*) FROM videos v $whereClause", argsArray).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

        val safePageSize = pageSize.coerceAtLeast(1)
        val totalPages = maxOf(1, (total + safePageSize - 1) / safePageSize)
        val safePage = page.coerceIn(1, totalPages)
        val offset = (safePage - 1) * safePageSize

        val items = ArrayList<CatalogItem>(safePageSize)
        db.rawQuery(
            """
            SELECT v.id, v.javdb_id, v.code, v.title, v.cover_url, v.release_date,
                   v.duration, v.score, v.score_count, v.detail_url, v.download_links
            FROM videos v
            $whereClause
            ORDER BY ${sortOrder.orderBySql}
            LIMIT $safePageSize OFFSET $offset
            """.trimIndent(),
            argsArray
        ).use { c ->
            while (c.moveToNext()) {
                val rawLinks = c.getString(10).orEmpty()
                items.add(
                    CatalogItem(
                        id = c.getLong(0),
                        javdbId = c.getString(1).orEmpty(),
                        code = c.getString(2).orEmpty(),
                        title = c.getString(3).orEmpty(),
                        coverUrl = c.getString(4).orEmpty(),
                        releaseDate = c.getString(5).orEmpty(),
                        duration = c.getString(6).orEmpty(),
                        score = if (c.isNull(7)) null else c.getDouble(7),
                        scoreCount = if (c.isNull(8)) null else c.getInt(8),
                        detailUrl = c.getString(9).orEmpty(),
                        hasMagnet = rawLinks.contains("magnet:", ignoreCase = true),
                        hasEd2k = rawLinks.contains("ed2k://", ignoreCase = true)
                    )
                )
            }
        }

        CatalogPageResult(
            items = items,
            totalCount = total,
            page = safePage,
            totalPages = totalPages
        )
    }

    suspend fun getDetail(javdbId: String): CatalogDetail? = withContext(Dispatchers.IO) {
        val db = ensureDatabaseOpen()
        var item: CatalogItem? = null
        var rawLinks = ""
        db.rawQuery(
            """
            SELECT id, javdb_id, code, title, cover_url, release_date,
                   duration, score, score_count, detail_url, download_links
            FROM videos
            WHERE javdb_id = ?
            LIMIT 1
            """.trimIndent(),
            arrayOf(javdbId)
        ).use { c ->
            if (c.moveToFirst()) {
                rawLinks = c.getString(10).orEmpty()
                item = CatalogItem(
                    id = c.getLong(0),
                    javdbId = c.getString(1).orEmpty(),
                    code = c.getString(2).orEmpty(),
                    title = c.getString(3).orEmpty(),
                    coverUrl = c.getString(4).orEmpty(),
                    releaseDate = c.getString(5).orEmpty(),
                    duration = c.getString(6).orEmpty(),
                    score = if (c.isNull(7)) null else c.getDouble(7),
                    scoreCount = if (c.isNull(8)) null else c.getInt(8),
                    detailUrl = c.getString(9).orEmpty(),
                    hasMagnet = rawLinks.contains("magnet:", ignoreCase = true),
                    hasEd2k = rawLinks.contains("ed2k://", ignoreCase = true)
                )
            }
        }
        val resolvedItem = item ?: return@withContext null
        val vidArg = arrayOf(resolvedItem.id.toString())

        val categories = mutableListOf<String>()
        db.rawQuery(
            """
            SELECT c.name FROM categories c
            JOIN video_categories vc ON vc.category_id = c.id
            WHERE vc.video_id = ?
            ORDER BY c.name ASC
            """.trimIndent(),
            vidArg
        ).use { c ->
            while (c.moveToNext()) {
                categories.add(c.getString(0))
            }
        }

        val actors = mutableListOf<CatalogActorRef>()
        db.rawQuery(
            """
            SELECT a.name, a.gender FROM actors a
            JOIN video_actors va ON va.actor_id = a.id
            WHERE va.video_id = ?
            ORDER BY a.name ASC
            """.trimIndent(),
            vidArg
        ).use { c ->
            while (c.moveToNext()) {
                actors.add(
                    CatalogActorRef(
                        name = c.getString(0),
                        gender = c.getString(1)?.takeIf { it.isNotBlank() }
                    )
                )
            }
        }

        val lists = mutableListOf<CatalogListRef>()
        db.rawQuery(
            """
            SELECT l.id, l.name FROM lists l
            JOIN video_lists vl ON vl.list_id = l.id
            WHERE vl.video_id = ?
            ORDER BY l.name ASC
            """.trimIndent(),
            vidArg
        ).use { c ->
            while (c.moveToNext()) {
                lists.add(CatalogListRef(id = c.getString(0), name = c.getString(1)))
            }
        }

        val parsedLinks = parseDownloadLinks(rawLinks)
        CatalogDetail(
            item = resolvedItem,
            categories = categories,
            actors = actors,
            lists = lists,
            downloadLinks = parsedLinks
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
                        link.startsWith("magnet:", ignoreCase = true) -> 0
                        link.startsWith("ed2k://", ignoreCase = true) -> 1
                        else -> 2
                    }
                }
        }.getOrDefault(emptyList())
    }
}
