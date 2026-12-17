package com.mxodk.weibosaver.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.mxodk.weibosaver.model.ProbePost
import com.mxodk.weibosaver.weibo.LinkResolver
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.Executors

data class HistoryMedia(val uri: String, val albumPath: String, val treeUri: String?, val isVideo: Boolean)

data class HistoryEntry(
    val id: String, val author: String, val text: String, val originalLink: String,
    val parsedAt: Long, val media: List<HistoryMedia> = emptyList(),
)

class HistoryStore private constructor(context: Context) : SQLiteOpenHelper(context, "parse-history.db", null, 2) {
    companion object {
        @Volatile private var instance: HistoryStore? = null
        fun get(context: Context): HistoryStore = instance ?: synchronized(this) {
            instance ?: HistoryStore(context.applicationContext).also { instance = it }
        }
    }

    // 解析入库、发布回执和删除共用顺序队列，下载完成后不能恢复已删除的历史。
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "parse-history") }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val updates = MutableStateFlow(0L)
    val revision = updates.asStateFlow()
    private val errors = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val notices = errors.asSharedFlow()

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE history (
            id TEXT PRIMARY KEY NOT NULL, post_id TEXT NOT NULL, author TEXT NOT NULL,
            body TEXT NOT NULL, original_link TEXT NOT NULL, parsed_at INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE history_media (
            seq INTEGER PRIMARY KEY, record_id TEXT NOT NULL REFERENCES history(id) ON DELETE CASCADE,
            media_id TEXT NOT NULL, uri TEXT NOT NULL, album_path TEXT NOT NULL, tree_uri TEXT,
            is_video INTEGER NOT NULL DEFAULT 0,
            UNIQUE(record_id, uri))""")
        db.execSQL("CREATE INDEX history_time ON history(parsed_at DESC)")
        db.execSQL("CREATE INDEX history_media_record ON history_media(record_id, seq)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion == 1 && newVersion == 2) { "Unsupported history schema migration: $oldVersion to $newVersion" }
        // 首版只保存过图片关联，迁移后保留原记录及文件 URI。
        db.execSQL("ALTER TABLE history_image RENAME TO history_media")
        db.execSQL("ALTER TABLE history_media ADD COLUMN is_video INTEGER NOT NULL DEFAULT 0")
        db.execSQL("DROP INDEX history_image_record")
        db.execSQL("CREATE INDEX history_media_record ON history_media(record_id, seq)")
    }

    fun record(input: String, post: ProbePost): String {
        val id = UUID.randomUUID().toString()
        val values = ContentValues().apply {
            put("id", id)
            put("post_id", post.id)
            put("author", post.author?.name.orEmpty())
            put("body", post.text)
            put("original_link", LinkResolver.originalLink(input))
            put("parsed_at", System.currentTimeMillis())
        }
        executor.execute {
            runCatching { writableDatabase.insertOrThrow("history", null, values) }
                .onSuccess { updates.update { it + 1 } }
                .onFailure { errors.tryEmit("本次解析未能写入历史") }
        }
        return id
    }

    fun recordMedia(recordId: String, mediaId: String, media: HistoryMedia) {
        executor.execute {
            runCatching {
                writableDatabase.compileStatement("""INSERT OR IGNORE INTO history_media
                    (record_id, media_id, uri, album_path, tree_uri, is_video)
                    SELECT id, ?, ?, ?, ?, ? FROM history WHERE id = ?""").use { insert ->
                    insert.bindString(1, mediaId)
                    insert.bindString(2, media.uri)
                    insert.bindString(3, media.albumPath)
                    media.treeUri?.let { insert.bindString(4, it) } ?: insert.bindNull(4)
                    insert.bindLong(5, if (media.isVideo) 1L else 0L)
                    insert.bindString(6, recordId)
                    insert.executeInsert()
                }
            }.onSuccess { if (it != -1L) updates.update { version -> version + 1 } }
                .onFailure { errors.tryEmit("媒体已保存，历史记录更新失败") }
        }
    }

    suspend fun list(): List<HistoryEntry> = read(null)
    suspend fun entry(id: String): HistoryEntry? = read(id).singleOrNull()

    private suspend fun read(id: String?): List<HistoryEntry> = withContext(dispatcher) {
        // 列表只读正文摘要和首排媒体，完整正文和媒体仅在打开详情时读取。
        val body = if (id == null) "substr(h.body, 1, 180)" else "h.body"
        val filter = if (id == null) "AND m.seq IN (SELECT seq FROM history_media WHERE record_id = h.id ORDER BY seq LIMIT 3)" else "WHERE h.id = ?"
        val sql = """SELECT h.id, h.author, $body, h.original_link, h.parsed_at, m.uri, m.album_path, m.tree_uri, m.is_video
            FROM history h LEFT JOIN history_media m ON m.record_id = h.id $filter
            ORDER BY h.parsed_at DESC, h.rowid DESC, m.seq"""
        val entries = linkedMapOf<String, Pair<HistoryEntry, MutableList<HistoryMedia>>>()
        readableDatabase.rawQuery(sql, id?.let { arrayOf(it) }).use { rows ->
            while (rows.moveToNext()) {
                val recordId = rows.getString(0)
                val item = entries.getOrPut(recordId) {
                    HistoryEntry(recordId, rows.getString(1), rows.getString(2), rows.getString(3), rows.getLong(4)) to mutableListOf()
                }
                if (!rows.isNull(5)) item.second.add(HistoryMedia(rows.getString(5), rows.getString(6), rows.getString(7), rows.getInt(8) != 0))
            }
        }
        entries.values.map { (entry, media) -> entry.copy(media = media) }
    }

    suspend fun delete(id: String?) = withContext(dispatcher) {
        if (writableDatabase.delete("history", id?.let { "id = ?" }, id?.let { arrayOf(it) }) > 0) {
            updates.update { it + 1 }
        }
    }

    suspend fun folderUris(): Set<String> = withContext(dispatcher) {
        readableDatabase.rawQuery("SELECT DISTINCT tree_uri FROM history_media WHERE tree_uri IS NOT NULL", null)
            .use { rows -> buildSet { while (rows.moveToNext()) add(rows.getString(0)) } }
    }
}

// 每次打开时验证实际来源，文件移走或旧目录授权失效时保留占位。
fun HistoryMedia.readableUri(context: Context): Uri? = runCatching {
    val target = Uri.parse(uri)
    val resolver = context.contentResolver
    if (target.scheme != "content") return@runCatching null
    if (treeUri == null) {
        if (target.authority != MediaStore.AUTHORITY) return@runCatching null
        val columns = arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.IS_PENDING)
        val original = resolver.query(target, columns, null, null, null)?.use { rows ->
            rows.moveToFirst() && rows.getString(0) == albumPath && rows.getInt(1) == 0
        } == true
        if (!original) return@runCatching null
    } else {
        val tree = Uri.parse(treeUri)
        if (target.authority != tree.authority || DocumentsContract.getTreeDocumentId(target) != DocumentsContract.getTreeDocumentId(tree)) return@runCatching null
        // 本地文件夹提供者的文档 ID 含卷名和路径，目录间移动会改变该 ID。
        val id = DocumentsContract.getDocumentId(target)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val original = resolver.query(target, columns, null, null, null)?.use { rows ->
            rows.moveToFirst() && rows.getString(0) == id
        } == true
        if (!original) return@runCatching null
    }
    resolver.openFileDescriptor(target, "r")?.use { target }
}.getOrNull()
