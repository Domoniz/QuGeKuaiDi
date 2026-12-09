package com.quge.kuaidi.core

import kotlin.math.abs

/**
 * 存储层抽象。实现须保证 [insert] 对 dedupeKey 原子去重，
 * 所有方法只在单一后台线程上调用。
 */
interface CodeStorage {

    fun hasTombstone(dedupeKey: String): Boolean

    fun findByDedupeKey(dedupeKey: String): CodeRecord?

    /** 实时短信通道写入的、尚未对应到系统短信 _id 的记录。 */
    fun findLiveSmsByBodyHash(bodyHash: String): CodeRecord?

    /** 返回 false 表示 dedupeKey 已存在、未写入。 */
    fun insert(record: CodeRecord): Boolean

    /** 实时短信记录被补扫认领：补上 smsId 对应的 key 与发件人。 */
    fun updateDedupeKey(recordId: Long, dedupeKey: String, sourceRef: String, sender: String)
}

/**
 * 四个入口共用的唯一入库逻辑：
 * 查墓碑 → 判定 → 按 dedupeKey 去重 → 写入。入库阶段不做任何码提取，
 * 也不会因为抽不到码而丢弃记录。
 */
class Ingestor(private val storage: CodeStorage) {

    fun ingest(incoming: IncomingText): IngestResult {
        val normalized = TextNormalizer.normalize(incoming.rawText)
        if (normalized.isEmpty()) return IngestResult.REJECTED_EMPTY

        val bodyHash = Hashing.sha256(normalized)
        val keys = dedupeKeys(incoming, bodyHash)

        // 墓碑优先：用户删除过的内容不再进入列表
        if (keys.any { storage.hasTombstone(it) }) return IngestResult.REJECTED_TOMBSTONE

        // 手动录入与用户在弹窗里确认保存的剪贴板内容是用户的明确意图，跳过自动判定
        // （单独一个取件码如 `3-2-3055` 通不过自动判定，但用户已确认要保存）
        if (incoming.source != CodeSource.MANUAL && incoming.source != CodeSource.CLIPBOARD &&
            !PickupClassifier.isPickupRelated(normalized)
        ) {
            return IngestResult.REJECTED_NOT_RELATED
        }

        val primaryKey = keys.first()
        if (storage.findByDedupeKey(primaryKey) != null) return IngestResult.DUPLICATE

        // 实时广播先入库的短信，在补扫时认领系统短信 _id，避免同一短信存成两条
        if (incoming.source == CodeSource.SMS && incoming.sourceRef.isNotEmpty()) {
            val live = storage.findLiveSmsByBodyHash(bodyHash)
            if (live != null && abs(live.receivedAt - incoming.receivedAt) <= SMS_MERGE_WINDOW_MS) {
                storage.updateDedupeKey(live.id, primaryKey, incoming.sourceRef, incoming.sender)
                return IngestResult.DUPLICATE_MERGED
            }
        }

        val record = CodeRecord(
            id = 0,
            rawText = incoming.rawText,
            rawTitle = incoming.rawTitle,
            source = incoming.source,
            sourceRef = incoming.sourceRef,
            dedupeKey = primaryKey,
            bodyHash = bodyHash,
            sender = incoming.sender,
            receivedAt = incoming.receivedAt,
            state = CodeState.ACTIVE,
            stateChangedAt = System.currentTimeMillis(),
            truncated = incoming.truncated,
        )
        return if (storage.insert(record)) IngestResult.INSERTED else IngestResult.DUPLICATE
    }

    companion object {

        /** 实时短信与补扫到的同文短信允许的时间差 */
        const val SMS_MERGE_WINDOW_MS: Long = 24L * 60 * 60 * 1000

        /**
         * dedupeKey 构成（必须稳定且包含正文哈希）：
         * - 短信补扫：sms:<smsId>:<hash>，同时核对实时通道写入的 sms:live:<hash>
         * - 短信实时：sms:live:<hash>（广播时系统库里还没有 _id）
         * - 通知：notif:<包名>|<通知 key>:<hash>（通知 key 会被系统复用，必须带正文哈希）
         * - 剪贴板：clip:<hash>
         * - 手动：manual:<hash>:<时间>（用户的明确操作，不与历史记录互相拦截）
         */
        fun dedupeKeys(incoming: IncomingText, bodyHash: String): List<String> = when (incoming.source) {
            CodeSource.SMS ->
                if (incoming.sourceRef.isEmpty()) {
                    listOf("sms:live:$bodyHash")
                } else {
                    listOf("sms:${incoming.sourceRef}:$bodyHash", "sms:live:$bodyHash")
                }

            CodeSource.NOTIFICATION -> listOf("notif:${incoming.sourceRef}:$bodyHash")
            CodeSource.CLIPBOARD -> listOf("clip:$bodyHash")
            CodeSource.MANUAL -> listOf("manual:$bodyHash:${incoming.receivedAt}")
        }
    }
}
