package com.quge.kuaidi.channel

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.quge.kuaidi.core.CodeSource
import com.quge.kuaidi.core.IncomingText
import com.quge.kuaidi.storage.CodeStore

/** 通知来源的显示名与白名单判断。 */
object NotificationSources {

    /** 已知快递相关应用的包名 → 名称 */
    private val knownPackages = mapOf(
        "com.cainiao.wireless" to "菜鸟",
        "com.taobao.taobao" to "淘宝",
        "com.ss.android.ugc.aweme" to "抖音",
        "com.xunmeng.pinduoduo" to "拼多多",
        "com.jingdong.app.mall" to "京东",
        "com.xingin.xhs" to "小红书",
        "com.sf.activity" to "顺丰速运",
    )

    /** 白名单品牌：应用名称里含这些词的推送默认展开显示 */
    private val brands = listOf(
        "菜鸟", "丰巢", "顺丰", "中通", "圆通", "申通", "韵达", "极兔", "京东", "抖音",
        "邮政", "EMS", "德邦", "丹鸟", "百世", "宅急送", "淘宝", "拼多多", "多多买菜",
    )

    private val labelCache = HashMap<String, String>()

    /** 应用的显示名称；取不到时退回包名。 */
    fun displayName(context: Context, packageName: String): String {
        knownPackages[packageName]?.let { return it }
        synchronized(labelCache) {
            labelCache[packageName]?.let { return it }
        }
        val label = try {
            val manager = context.packageManager
            manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0)).toString()
        } catch (exception: Exception) {
            ""
        }.ifBlank { packageName }
        synchronized(labelCache) {
            labelCache[packageName] = label
        }
        return label
    }

    /** 是否属于默认展开显示的白名单来源。 */
    fun isWhitelisted(context: Context, sender: String): Boolean {
        if (knownPackages.containsKey(sender)) return true
        val label = displayName(context, sender)
        return brands.any { label.contains(it, ignoreCase = true) }
    }
}

/**
 * 通知通道。
 * 回调在主线程：这里只做轻量的文本拼接，判定与落库交给后台线程。
 */
class PickupNotificationListenerService : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private var rebindAttempts = 0

    private val rebindRunnable = Runnable {
        rebindAttempts++
        try {
            NotificationListenerService.requestRebind(
                ComponentName(this@PickupNotificationListenerService, PickupNotificationListenerService::class.java),
            )
        } catch (exception: Exception) {
            Log.w(TAG, "requestRebind failed", exception)
        }
        scheduleRebind()
    }

    override fun onListenerConnected() {
        rebindAttempts = 0
        handler.removeCallbacks(rebindRunnable)
        CodeStore.setListenerConnected(true)
        // 刚授权 / 刚重连 / 进程刚被拉起：把通知栏里还挂着的通知补判定一遍
        activeNotifications?.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        CodeStore.setListenerConnected(false)
        rebindAttempts = 0
        scheduleRebind()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        // 组通知的汇总条目没有正文，跳过，只处理各条子通知
        if (sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = sbn.notification.extras ?: return

        val parts = mutableListOf<String>()
        fun append(value: CharSequence?) {
            val text = value?.toString()?.trim().orEmpty()
            // 标题与正文、正文与大文本经常完全相同，只保留一份
            if (text.isNotEmpty() && (parts.isEmpty() || parts.last() != text)) parts.add(text)
        }
        append(extras.getCharSequence(NotificationCompat.EXTRA_TITLE))
        append(extras.getCharSequence(NotificationCompat.EXTRA_TEXT))
        append(extras.getCharSequence(NotificationCompat.EXTRA_BIG_TEXT))
        append(extras.getCharSequence(NotificationCompat.EXTRA_SUB_TEXT))
        extras.getCharSequenceArray("android.textLines")?.forEach { append(it) }
        // MessagingStyle：逐条取出消息正文
        @Suppress("DEPRECATION")
        val messageBundles = extras.getParcelableArrayList<Bundle>(NotificationCompat.EXTRA_MESSAGES)
        messageBundles?.forEach { append(it.getCharSequence("text")) }
        if (parts.isEmpty()) return

        val fullText = parts.joinToString("\n")
        val truncated = fullText.length > MAX_RAW_LENGTH
        CodeStore.ingest(
            this,
            IncomingText(
                rawText = if (truncated) fullText.substring(0, MAX_RAW_LENGTH) else fullText,
                rawTitle = extras.getCharSequence(NotificationCompat.EXTRA_TITLE)?.toString()?.trim()?.ifEmpty { null },
                source = CodeSource.NOTIFICATION,
                sourceRef = "${sbn.packageName}|${sbn.key}",
                sender = NotificationSources.displayName(this, sbn.packageName),
                receivedAt = sbn.postTime,
                truncated = truncated,
            ),
        )
    }

    /** 断开后退避重连：1s → 5s → 15s → 60s 封顶，最多 5 次，不无限重试。 */
    private fun scheduleRebind() {
        if (rebindAttempts >= REBIND_BACKOFF.size) return
        handler.postDelayed(rebindRunnable, REBIND_BACKOFF[rebindAttempts])
    }

    override fun onDestroy() {
        handler.removeCallbacks(rebindRunnable)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "QuGeNotifications"
        const val MAX_RAW_LENGTH = 4000
        val REBIND_BACKOFF = longArrayOf(1_000L, 5_000L, 15_000L, 60_000L, 60_000L)
    }
}
