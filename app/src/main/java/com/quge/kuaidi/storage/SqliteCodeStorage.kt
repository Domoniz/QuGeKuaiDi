package com.quge.kuaidi.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.quge.kuaidi.core.CodeRecord
import com.quge.kuaidi.core.CodeSource
import com.quge.kuaidi.core.CodeState
import com.quge.kuaidi.core.CodeStorage
import com.quge.kuaidi.core.TombstoneReason

/**
 * 本地 SQLite 存储：records（原文）、tombstones（仅哈希）、meta（水位与状态）。
 * 所有方法只允许在 CodeStore 的单一后台线程上调用。
 */
class SqliteCodeStorage(context: Context) : CodeStorage {

    private val helper = Helper(context.applicationContext)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ---------- CodeStorage ----------

    override fun hasTombstone(dedupeKey: String): Boolean =
        db.rawQuery("SELECT 1 FROM tombstones WHERE dedupe_key = ? LIMIT 1", arrayOf(dedupeKey)).use { it.moveToFirst() }

    override fun findByDedupeKey(dedupeKey: String): CodeRecord? =
        db.rawQuery("SELECT * FROM records WHERE dedupe_key = ? LIMIT 1", arrayOf(dedupeKey)).use { cursor ->
            if (cursor.moveToFirst()) cursor.toRecord() else null
        }

    override fun findLiveSmsByBodyHash(bodyHash: String): CodeRecord? =
        db.rawQuery(
            "SELECT * FROM records WHERE source = ? AND source_ref = '' AND body_hash = ? AND state != ? LIMIT 1",
            arrayOf(CodeSource.SMS.name, bodyHash, CodeState.DELETED.name),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toRecord() else null }

    override fun insert(record: CodeRecord): Boolean {
        val values = ContentValues().apply {
            put("dedupe_key", record.dedupeKey)
            put("body_hash", record.bodyHash)
            put("raw_text", record.rawText)
            put("raw_title", record.rawTitle)
            put("source", record.source.name)
            put("source_ref", record.sourceRef)
            put("sender", record.sender)
            put("received_at", record.receivedAt)
            put("state", record.state.name)
            put("state_changed_at", record.stateChangedAt)
            put("truncated", if (record.truncated) 1 else 0)
        }
        val rowId = db.insertWithOnConflict("records", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        return rowId != -1L
    }

    override fun updateDedupeKey(recordId: Long, dedupeKey: String, sourceRef: String, sender: String) {
        val values = ContentValues().apply {
            put("dedupe_key", dedupeKey)
            put("source_ref", sourceRef)
            put("sender", sender)
        }
        db.update("records", values, "id = ?", arrayOf(recordId.toString()))
    }

    // ---------- 记录状态 ----------

    fun findById(id: Long): CodeRecord? =
        db.rawQuery("SELECT * FROM records WHERE id = ? LIMIT 1", arrayOf(id.toString())).use { cursor ->
            if (cursor.moveToFirst()) cursor.toRecord() else null
        }

    fun loadRecords(): List<CodeRecord> =
        db.rawQuery("SELECT * FROM records ORDER BY received_at DESC, id DESC", null).use { cursor ->
            val list = mutableListOf<CodeRecord>()
            while (cursor.moveToNext()) list.add(cursor.toRecord())
            list
        }

    fun setState(id: Long, state: CodeState) {
        val values = ContentValues().apply {
            put("state", state.name)
            put("state_changed_at", System.currentTimeMillis())
        }
        db.update("records", values, "id = ?", arrayOf(id.toString()))
    }

    fun deleteRecord(id: Long) {
        db.delete("records", "id = ?", arrayOf(id.toString()))
    }

    // ---------- 墓碑 ----------

    fun addTombstone(dedupeKey: String, reason: TombstoneReason) {
        val values = ContentValues().apply {
            put("dedupe_key", dedupeKey)
            put("deleted_at", System.currentTimeMillis())
            put("reason", reason.name)
        }
        db.insertWithOnConflict("tombstones", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        pruneTombstones()
    }

    fun removeTombstone(dedupeKey: String) {
        db.delete("tombstones", "dedupe_key = ?", arrayOf(dedupeKey))
    }

    fun tombstoneCount(): Int =
        db.rawQuery("SELECT COUNT(*) FROM tombstones", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    /** 墓碑上限：500 条或 90 天，超限淘汰最旧的。 */
    private fun pruneTombstones() {
        db.delete("tombstones", "deleted_at < ?", arrayOf((System.currentTimeMillis() - TOMBSTONE_TTL_MS).toString()))
        db.execSQL(
            "DELETE FROM tombstones WHERE dedupe_key IN (SELECT dedupe_key FROM tombstones ORDER BY deleted_at DESC, rowid DESC LIMIT -1 OFFSET ?)",
            arrayOf<Any>(TOMBSTONE_MAX_COUNT),
        )
    }

    /**
     * 清空全部记录。keepTombstones 为 true 时为每条记录写入墓碑，
     * 使补扫短信、补读通知时这些内容不再重新出现。
     */
    fun clearAllRecords(keepTombstones: Boolean) {
        db.beginTransaction()
        try {
            if (keepTombstones) {
                db.rawQuery("SELECT dedupe_key FROM records", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        val values = ContentValues().apply {
                            put("dedupe_key", cursor.getString(0))
                            put("deleted_at", System.currentTimeMillis())
                            put("reason", TombstoneReason.PICKED.name)
                        }
                        db.insertWithOnConflict("tombstones", null, values, SQLiteDatabase.CONFLICT_REPLACE)
                    }
                }
            }
            db.delete("records", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (keepTombstones) pruneTombstones()
    }

    // ---------- meta ----------

    fun getMeta(key: String): String? =
        db.rawQuery("SELECT value FROM meta WHERE key = ? LIMIT 1", arrayOf(key)).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    fun setMeta(key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        db.insertWithOnConflict("meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteMetaByPrefix(prefix: String) {
        db.delete("meta", "key LIKE ?", arrayOf("$prefix%"))
    }

    /** meta 表中指定前缀的全部条目（key to value），用于剪贴板「已询问」记录的过期清理。 */
    fun metaByPrefix(prefix: String): List<Pair<String, String>> =
        db.rawQuery("SELECT key, value FROM meta WHERE key LIKE ?", arrayOf("$prefix%")).use { cursor ->
            val list = mutableListOf<Pair<String, String>>()
            while (cursor.moveToNext()) list.add(cursor.getString(0) to cursor.getString(1))
            list
        }

    /** 是否已有任意来源的记录包含同样的正文（用于剪贴板重复询问的判断）。 */
    fun existsByBodyHash(bodyHash: String): Boolean =
        db.rawQuery("SELECT 1 FROM records WHERE body_hash = ? AND state != ? LIMIT 1", arrayOf(bodyHash, CodeState.DELETED.name))
            .use { it.moveToFirst() }

    private fun android.database.Cursor.toRecord(): CodeRecord = CodeRecord(
        id = getLong(getColumnIndexOrThrow("id")),
        rawText = getString(getColumnIndexOrThrow("raw_text")),
        rawTitle = getColumnIndexOrThrow("raw_title").let { if (isNull(it)) null else getString(it) },
        source = CodeSource.valueOf(getString(getColumnIndexOrThrow("source"))),
        sourceRef = getString(getColumnIndexOrThrow("source_ref")) ?: "",
        dedupeKey = getString(getColumnIndexOrThrow("dedupe_key")),
        bodyHash = getString(getColumnIndexOrThrow("body_hash")),
        sender = getString(getColumnIndexOrThrow("sender")) ?: "",
        receivedAt = getLong(getColumnIndexOrThrow("received_at")),
        state = CodeState.valueOf(getString(getColumnIndexOrThrow("state"))),
        stateChangedAt = getLong(getColumnIndexOrThrow("state_changed_at")),
        truncated = getInt(getColumnIndexOrThrow("truncated")) == 1,
    )

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE records (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "dedupe_key TEXT NOT NULL UNIQUE, " +
                    "body_hash TEXT NOT NULL, " +
                    "raw_text TEXT NOT NULL, " +
                    "raw_title TEXT, " +
                    "source TEXT NOT NULL, " +
                    "source_ref TEXT NOT NULL DEFAULT '', " +
                    "sender TEXT NOT NULL DEFAULT '', " +
                    "received_at INTEGER NOT NULL, " +
                    "state TEXT NOT NULL, " +
                    "state_changed_at INTEGER NOT NULL, " +
                    "truncated INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL("CREATE INDEX idx_records_body_hash ON records(body_hash)")
            db.execSQL(
                "CREATE TABLE tombstones (" +
                    "dedupe_key TEXT PRIMARY KEY, " +
                    "deleted_at INTEGER NOT NULL, " +
                    "reason TEXT NOT NULL)",
            )
            db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private companion object {
        const val DB_NAME = "quge_codes.db"
        const val DB_VERSION = 1
        const val TOMBSTONE_MAX_COUNT = 500
        const val TOMBSTONE_TTL_MS: Long = 90L * 24 * 60 * 60 * 1000
    }
}
