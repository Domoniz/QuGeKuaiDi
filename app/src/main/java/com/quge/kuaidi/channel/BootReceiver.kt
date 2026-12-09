package com.quge.kuaidi.channel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.quge.kuaidi.storage.CodeStore

/** 开机后补扫短信：进程在关机期间收不到实时广播，靠补扫找回。 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val appContext = context.applicationContext ?: context
        CodeStore.onAppStart(appContext)
    }
}
