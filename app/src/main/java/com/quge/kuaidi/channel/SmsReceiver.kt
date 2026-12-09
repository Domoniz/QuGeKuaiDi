package com.quge.kuaidi.channel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.quge.kuaidi.core.CodeSource
import com.quge.kuaidi.core.IncomingText
import com.quge.kuaidi.storage.CodeStore

/** 短信通道的公共小工具。 */
object SmsChannels {

    /** 取短信开头的「【签名】」作为标题，没有则为空。 */
    fun signatureOf(body: String): String? {
        val match = Regex("^\\s*【([^【】]{1,20})】").find(body) ?: return null
        return match.groupValues[1]
    }
}

/**
 * 实时短信接收。
 * 静态注册在 Manifest：运行时注册在进程被杀后收不到广播。
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return

        // 长短信会被拆成多段：按发件人分组并按顺序拼接正文后再判定
        val bodies = LinkedHashMap<String, StringBuilder>()
        for (message in messages) {
            val address = message.displayOriginatingAddress ?: message.originatingAddress ?: continue
            val body = message.displayMessageBody ?: message.messageBody ?: ""
            bodies.getOrPut(address) { StringBuilder() }.append(body)
        }

        val receivedAt = System.currentTimeMillis()
        for ((address, body) in bodies) {
            val text = body.toString()
            // 不限发件号码，是否取件短信只由正文判定
            if (text.isBlank()) continue
            CodeStore.ingest(
                context,
                IncomingText(
                    rawText = text,
                    rawTitle = SmsChannels.signatureOf(text),
                    source = CodeSource.SMS,
                    sourceRef = "",
                    sender = address,
                    receivedAt = receivedAt,
                ),
            )
        }
    }
}
