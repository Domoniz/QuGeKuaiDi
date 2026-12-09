package com.quge.kuaidi.core

/** 取件信息来源 */
enum class CodeSource(val label: String) {
    SMS("短信"),
    NOTIFICATION("通知"),
    CLIPBOARD("剪贴板"),
    MANUAL("手动"),
}

/** 记录状态：待取 / 已取件 / 用户删除（软删除，撤销期过后清掉正文） */
enum class CodeState {
    ACTIVE,
    DONE,
    DELETED,
}

/** 墓碑原因 */
enum class TombstoneReason {
    /** 已取件后清空等场景 */
    PICKED,

    /** 用户判定其不是取件信息 */
    NOT_PICKUP,
}

/** 待入库的原始文本（四个通道共用的入口数据） */
data class IncomingText(
    val rawText: String,
    val rawTitle: String? = null,
    val source: CodeSource,
    /** 短信为系统短信 _id，通知为 "<包名>|<通知 key>"，其余为空 */
    val sourceRef: String = "",
    val sender: String = "",
    val receivedAt: Long,
    val truncated: Boolean = false,
)

/** 一条取件记录。rawText 为主字段，任何时候不得被改写。 */
data class CodeRecord(
    val id: Long,
    val rawText: String,
    val rawTitle: String?,
    val source: CodeSource,
    val sourceRef: String,
    val dedupeKey: String,
    val bodyHash: String,
    val sender: String,
    val receivedAt: Long,
    val state: CodeState,
    val stateChangedAt: Long,
    val truncated: Boolean,
)

/** 入库结果 */
enum class IngestResult {
    INSERTED,
    DUPLICATE,
    DUPLICATE_MERGED,
    REJECTED_NOT_RELATED,
    REJECTED_TOMBSTONE,
    REJECTED_EMPTY,
}
