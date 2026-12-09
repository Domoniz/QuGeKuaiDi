package com.quge.kuaidi.storage

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.quge.kuaidi.core.CodeRecord
import com.quge.kuaidi.core.CodeSource
import com.quge.kuaidi.core.CodeState
import com.quge.kuaidi.core.CodeStorage
import com.quge.kuaidi.core.Hashing
import com.quge.kuaidi.core.IncomingText
import com.quge.kuaidi.core.IngestResult
import com.quge.kuaidi.core.Ingestor
import com.quge.kuaidi.core.PickupClassifier
import com.quge.kuaidi.core.TextNormalizer
import com.quge.kuaidi.core.TombstoneReason
import com.quge.kuaidi.channel.PickupNotificationListenerService
import com.quge.kuaidi.channel.SmsChannels
import java.util.concurrent.Executors

/** 通道状态 */
data class StorageStatus(
    val smsGranted: Boolean = false,
    val notificationGranted: Boolean = false,
    val listenerConnected: Boolean = false,
    val lastSmsScanAt: Long = 0,
    val lastRecognized: Map<CodeSource, Long> = emptyMap(),
)

/**
 * 存码功能的唯一入口：短信、通知、剪贴板、手动录入都经由 [ingest]，
 * 共用同一个判定函数与同一个存储层。数据库读写全部在单一后台线程执行。
 */
object CodeStore {

    private const val TAG = "QuGeStore"
    private const val UNDO_WINDOW_MS = 5_000L
    private const val SMS_FIRST_SCAN_WINDOW_MS: Long = 30L * 24 * 60 * 60 * 1000

    private const val META_LAST_SMS_ID = "lastScannedSmsId"
    private const val META_LAST_SMS_SCAN_AT = "lastSmsScanAt"
    private const val META_SMS_SCAN_RULE = "smsScanRuleVersion"

    /** 短信判定规则版本：规则变化后历史短信需要按新规则重扫一次 */
    private const val SMS_SCAN_RULE_VERSION = 2
    private const val META_LISTENER_CONNECTED = "listenerConnected"
    private const val META_LAST_RECOGNIZED = "lastRecognized:"
    private const val META_CLIPBOARD_PROMPTED = "clipboardPrompted:"
    private const val CLIPBOARD_PROMPT_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var storage: SqliteCodeStorage? = null

    private val ingestor = Ingestor(StorageProxy())

    private val recordsState = mutableStateOf<List<CodeRecord>>(emptyList())
    val records: State<List<CodeRecord>> = recordsState

    private val statusState = mutableStateOf(StorageStatus())
    val status: State<StorageStatus> = statusState

    /** 等待撤销的删除操作，仅在主线程读写 */
    private val pendingDeletes = HashMap<Long, Runnable>()

    // ---------- 初始化 ----------

    @Synchronized
    fun init(context: Context) {
        if (storage == null) {
            storage = SqliteCodeStorage(context.applicationContext ?: context)
        }
    }

    private fun storageOrThrow(): SqliteCodeStorage =
        storage ?: throw IllegalStateException("CodeStore 未初始化")

    /** 存储层的委托，保证 ingest 只在后台线程访问真实实现。 */
    private class StorageProxy : CodeStorage {
        override fun hasTombstone(dedupeKey: String) = CodeStore.storageOrThrow().hasTombstone(dedupeKey)
        override fun findByDedupeKey(dedupeKey: String) = CodeStore.storageOrThrow().findByDedupeKey(dedupeKey)
        override fun findLiveSmsByBodyHash(bodyHash: String) = CodeStore.storageOrThrow().findLiveSmsByBodyHash(bodyHash)
        override fun insert(record: CodeRecord) = CodeStore.storageOrThrow().insert(record)
        override fun updateDedupeKey(recordId: Long, dedupeKey: String, sourceRef: String, sender: String) =
            CodeStore.storageOrThrow().updateDedupeKey(recordId, dedupeKey, sourceRef, sender)
    }

    /** App 冷启动时调用。 */
    fun onAppStart(context: Context) {
        init(context)
        reload()
        val appContext = context.applicationContext ?: context
        refreshStatus(appContext)
        if (isSmsGranted(appContext)) {
            scanSms(appContext, null)
        }
    }

    // ---------- 统一入库 ----------

    /** 短信 / 通知通道使用：先判定，再按墓碑与 dedupeKey 去重。 */
    fun ingest(context: Context, incoming: IncomingText) {
        init(context)
        executor.execute {
            try {
                val result = ingestor.ingest(incoming)
                if (result == IngestResult.INSERTED) {
                    storageOrThrow().setMeta(META_LAST_RECOGNIZED + incoming.source.name, System.currentTimeMillis().toString())
                    reload()
                }
                Log.i(TAG, "Ingest ${incoming.source} -> $result")
            } catch (exception: Exception) {
                Log.w(TAG, "Ingest failed", exception)
            }
        }
    }

    /** 手动录入：不经过自动判定。 */
    fun addManual(context: Context, text: String, onDone: (IngestResult) -> Unit) {
        ingestVerified(context, CodeSource.MANUAL, text, onDone)
    }

    /** 剪贴板：用户在确认弹窗点了「保存」后调用。 */
    fun addClipboard(context: Context, text: String, onDone: (IngestResult) -> Unit) {
        ingestVerified(context, CodeSource.CLIPBOARD, text, onDone)
    }

    private fun ingestVerified(context: Context, source: CodeSource, text: String, onDone: (IngestResult) -> Unit) {
        init(context)
        val incoming = IncomingText(rawText = text, source = source, receivedAt = System.currentTimeMillis())
        executor.execute {
            val result = try {
                val value = ingestor.ingest(incoming)
                if (value == IngestResult.INSERTED) {
                    storageOrThrow().setMeta(META_LAST_RECOGNIZED + source.name, System.currentTimeMillis().toString())
                    reload()
                }
                value
            } catch (exception: Exception) {
                Log.w(TAG, "Ingest failed", exception)
                IngestResult.REJECTED_EMPTY
            }
            mainHandler.post { onDone(result) }
        }
    }

    /**
     * 剪贴板检查：仅在内容为「裸取件码」或通过判定、且此前未保存/未询问过时，
     * 把原文回调给 UI 弹确认；否则回调 null。
     */
    fun clipboardCandidate(context: Context, text: String?, onResult: (String?) -> Unit) {
        init(context)
        val trimmed = text?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            onResult(null)
            return
        }
        executor.execute {
            val candidate = try {
                clipboardCandidateInBackground(trimmed)
            } catch (exception: Exception) {
                Log.w(TAG, "Clipboard check failed", exception)
                null
            }
            mainHandler.post { onResult(candidate) }
        }
    }

    private fun clipboardCandidateInBackground(text: String): String? {
        val store = storageOrThrow()
        val normalized = TextNormalizer.normalize(text)
        if (normalized.isEmpty()) return null
        val related = PickupClassifier.isPickupRelated(normalized) || PickupClassifier.isBareCode(normalized)
        if (!related) return null
        val hash = Hashing.sha256(normalized)
        if (store.hasTombstone("clip:$hash")) return null
        // 已经由短信/通知等通道保存过的同样内容，不再询问
        if (store.existsByBodyHash(hash)) return null
        val promptedKey = META_CLIPBOARD_PROMPTED + hash
        if (store.getMeta(promptedKey) != null) return null
        // 记录「已询问过」，同一内容只问一次；过期的询问记录顺带清理
        val now = System.currentTimeMillis()
        for ((key, value) in store.metaByPrefix(META_CLIPBOARD_PROMPTED)) {
            val askedAt = value.toLongOrNull() ?: 0L
            if (now - askedAt > CLIPBOARD_PROMPT_TTL_MS) store.deleteMetaByPrefix(key)
        }
        store.setMeta(promptedKey, now.toString())
        return text
    }

    // ---------- 列表操作 ----------

    fun markDone(context: Context, id: Long) = runInBackground(context) {
        storageOrThrow().setState(id, CodeState.DONE)
    }

    fun restore(context: Context, id: Long) = runInBackground(context) {
        storageOrThrow().setState(id, CodeState.ACTIVE)
    }

    /** 删除：写入墓碑并把记录标记为 DELETED；撤销期过后彻底移除正文。 */
    fun delete(context: Context, id: Long) {
        init(context)
        scheduleFinalize(id)
        executor.execute {
            try {
                val store = storageOrThrow()
                val record = store.findById(id) ?: return@execute
                store.setState(id, CodeState.DELETED)
                store.addTombstone(record.dedupeKey, TombstoneReason.NOT_PICKUP)
                // 实时通道写入的短信另有 live key，补扫时同样需要被墓碑拦截
                if (record.source == CodeSource.SMS && record.sourceRef.isNotEmpty()) {
                    store.addTombstone("sms:live:${record.bodyHash}", TombstoneReason.NOT_PICKUP)
                }
                reload()
            } catch (exception: Exception) {
                Log.w(TAG, "Delete failed", exception)
            }
        }
    }

    /** 撤销删除：移除墓碑并恢复为删除前的状态。 */
    fun undoDelete(context: Context, id: Long) {
        val runnable = pendingDeletes.remove(id)
        if (runnable != null) {
            mainHandler.removeCallbacks(runnable)
        }
        executor.execute {
            try {
                val store = storageOrThrow()
                val record = store.findById(id) ?: return@execute
                store.removeTombstone(record.dedupeKey)
                if (record.source == CodeSource.SMS && record.sourceRef.isNotEmpty()) {
                    store.removeTombstone("sms:live:${record.bodyHash}")
                }
                store.setState(id, CodeState.ACTIVE)
                reload()
            } catch (exception: Exception) {
                Log.w(TAG, "Undo failed", exception)
            }
        }
    }

    /** 清空全部；keepTombstones 为 true 时保留墓碑以继续屏蔽这些内容。 */
    fun clearAll(context: Context, keepTombstones: Boolean, onDone: () -> Unit) {
        init(context)
        executor.execute {
            try {
                storageOrThrow().clearAllRecords(keepTombstones)
                reload()
            } catch (exception: Exception) {
                Log.w(TAG, "Clear failed", exception)
            }
            mainHandler.post { onDone() }
        }
    }

    // ---------- 短信补扫 ----------

    /** 扫描系统短信收件箱里晚于水位的新短信。 */
    fun scanSms(context: Context, onDone: (() -> Unit)? = null) {
        init(context)
        val appContext = context.applicationContext ?: context
        if (!isSmsGranted(appContext)) {
            onDone?.invoke()
            return
        }
        executor.execute {
            try {
                val store = storageOrThrow()
                var lastId = store.getMeta(META_LAST_SMS_ID)?.toLongOrNull() ?: 0L
                // 判定规则变更（如取消发件号码限制）后，清一次水位，让最近 30 天的短信按新规则重扫；
                // 已入库的靠 dedupeKey 去重，已删除的仍被墓碑拦截
                if (store.getMeta(META_SMS_SCAN_RULE) != SMS_SCAN_RULE_VERSION.toString()) {
                    lastId = 0L
                    store.setMeta(META_SMS_SCAN_RULE, SMS_SCAN_RULE_VERSION.toString())
                }
                // 首次只扫最近 30 天，之后只扫晚于水位的短信
                val since = if (lastId == 0L) System.currentTimeMillis() - SMS_FIRST_SCAN_WINDOW_MS else 0L
                var maxId = lastId
                var scanned = 0
                appContext.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                    "${Telephony.Sms._ID} > ? AND ${Telephony.Sms.DATE} >= ?",
                    arrayOf(lastId.toString(), since.toString()),
                    "${Telephony.Sms._ID} ASC",
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
                    val addressColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                    val bodyColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
                    val dateColumn = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
                    while (cursor.moveToNext()) {
                        val smsId = cursor.getLong(idColumn)
                        if (smsId > maxId) maxId = smsId
                        val address = cursor.getString(addressColumn).orEmpty()
                        val body = cursor.getString(bodyColumn).orEmpty()
                        // 不限发件号码，是否取件短信只由正文判定
                        if (body.isBlank()) continue
                        scanned++
                        ingestor.ingest(
                            IncomingText(
                                rawText = body,
                                rawTitle = SmsChannels.signatureOf(body),
                                source = CodeSource.SMS,
                                sourceRef = smsId.toString(),
                                sender = address,
                                receivedAt = cursor.getLong(dateColumn),
                            ),
                        )
                    }
                }
                store.setMeta(META_LAST_SMS_ID, maxId.toString())
                store.setMeta(META_LAST_SMS_SCAN_AT, System.currentTimeMillis().toString())
                Log.i(TAG, "SMS scan done, checked $scanned messages, watermark=$maxId")
                reload()
            } catch (exception: Exception) {
                Log.w(TAG, "SMS scan failed", exception)
            }
            mainHandler.post { onDone?.invoke() }
        }
    }

    // ---------- 状态 ----------

    fun refreshStatus(context: Context) {
        init(context)
        val appContext = context.applicationContext ?: context
        val smsGranted = isSmsGranted(appContext)
        val notificationGranted = NotificationManagerCompat.getEnabledListenerPackages(appContext)
            .contains(appContext.packageName)
        executor.execute {
            try {
                val store = storageOrThrow()
                val recognized = linkedMapOf<CodeSource, Long>()
                for (source in CodeSource.entries) {
                    store.getMeta(META_LAST_RECOGNIZED + source.name)?.toLongOrNull()?.let { recognized[source] = it }
                }
                val next = StorageStatus(
                    smsGranted = smsGranted,
                    notificationGranted = notificationGranted,
                    listenerConnected = store.getMeta(META_LISTENER_CONNECTED) == "true",
                    lastSmsScanAt = store.getMeta(META_LAST_SMS_SCAN_AT)?.toLongOrNull() ?: 0L,
                    lastRecognized = recognized,
                )
                mainHandler.post { statusState.value = next }
            } catch (exception: Exception) {
                Log.w(TAG, "Status refresh failed", exception)
            }
        }
    }

    /** 通知使用权已授予但监听未连接时，请求系统重新绑定。 */
    fun requestListenerRebind(context: Context) {
        try {
            NotificationListenerService.requestRebind(
                ComponentName(context.applicationContext ?: context, PickupNotificationListenerService::class.java),
            )
        } catch (exception: Exception) {
            Log.w(TAG, "requestRebind failed", exception)
        }
    }

    fun setListenerConnected(connected: Boolean) {
        executor.execute {
            try {
                storageOrThrow().setMeta(META_LISTENER_CONNECTED, connected.toString())
            } catch (exception: Exception) {
                Log.w(TAG, "Listener state save failed", exception)
            }
        }
        val current = statusState.value
        statusState.value = current.copy(listenerConnected = connected)
    }

    fun isSmsGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    // ---------- 内部 ----------

    private fun scheduleFinalize(id: Long) {
        pendingDeletes.remove(id)?.let(mainHandler::removeCallbacks)
        val runnable = Runnable {
            pendingDeletes.remove(id)
            executor.execute {
                try {
                    storageOrThrow().deleteRecord(id)
                    reload()
                } catch (exception: Exception) {
                    Log.w(TAG, "Finalize delete failed", exception)
                }
            }
        }
        pendingDeletes[id] = runnable
        mainHandler.postDelayed(runnable, UNDO_WINDOW_MS)
    }

    private fun runInBackground(context: Context, block: () -> Unit) {
        init(context)
        executor.execute {
            try {
                block()
                reload()
            } catch (exception: Exception) {
                Log.w(TAG, "Operation failed", exception)
            }
        }
    }

    /** 重新加载列表并发布到界面；可从任意线程调用。 */
    private fun reload() {
        executor.execute {
            val list = try {
                storageOrThrow().loadRecords()
            } catch (exception: Exception) {
                Log.w(TAG, "Reload failed", exception)
                emptyList()
            }
            mainHandler.post { recordsState.value = list }
        }
    }
}
