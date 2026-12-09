package com.quge.kuaidi.widget

import android.app.Activity
import android.os.Bundle
import com.quge.kuaidi.model.Destinations
import com.quge.kuaidi.util.DeepLinkLauncher

/**
 * 小组件按钮的透明转发页：收到目标 key 后复用 app 内的完整降级链路
 * 打开对应入口，随后立刻结束自身（无 UI、不留在最近任务）。
 */
class WidgetLaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = intent?.getStringExtra(EXTRA_TARGET_KEY)
        val target = (Destinations.pickupCodes + Destinations.pendingList).firstOrNull { it.key == key }
        if (target != null) {
            DeepLinkLauncher.open(this, target)
        }
        finish()
    }

    companion object {
        const val EXTRA_TARGET_KEY = "target_key"
        const val KEY_CAINIAO_CODE = "cainiao_code"
        const val KEY_TAOBAO_PENDING = "taobao_pending"
        const val KEY_PDD_PENDING = "pdd_pending"
    }
}
