package com.quge.kuaidi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import com.quge.kuaidi.MainActivity
import com.quge.kuaidi.R

/**
 * 快捷取件小组件基类：四个纯图标按钮，
 * 「全部」直接打开应用主页。
 */
abstract class QuickAccessWidgetProvider : AppWidgetProvider() {

    /** 子类返回各自布局，两个布局使用同一组按钮 id。 */
    protected abstract val layoutRes: Int

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val cainiao = trampolinePendingIntent(context, WidgetLaunchActivity.KEY_CAINIAO_CODE)
        val taobao = trampolinePendingIntent(context, WidgetLaunchActivity.KEY_TAOBAO_PENDING)
        val pdd = trampolinePendingIntent(context, WidgetLaunchActivity.KEY_PDD_PENDING)
        val app = PendingIntent.getActivity(
            context,
            REQUEST_APP,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            pendingIntentFlags(),
        )

        for (appWidgetId in appWidgetIds) {
            val views = android.widget.RemoteViews(context.packageName, layoutRes)
            views.setOnClickPendingIntent(R.id.btn_cainiao, cainiao)
            views.setOnClickPendingIntent(R.id.btn_taobao, taobao)
            views.setOnClickPendingIntent(R.id.btn_pdd, pdd)
            views.setOnClickPendingIntent(R.id.btn_all, app)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun trampolinePendingIntent(context: Context, targetKey: String): PendingIntent {
        val intent = Intent(context, WidgetLaunchActivity::class.java)
            .putExtra(WidgetLaunchActivity.EXTRA_TARGET_KEY, targetKey)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, targetKey.hashCode(), intent, pendingIntentFlags())
    }

    private fun pendingIntentFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }

    private companion object {
        const val REQUEST_APP = 4
    }
}

/** 4×1 横排四按钮。 */
class Widget4x1Provider : QuickAccessWidgetProvider() {
    override val layoutRes: Int = R.layout.widget_4x1
}

/** 2×2 两行两列四按钮。 */
class Widget2x2Provider : QuickAccessWidgetProvider() {
    override val layoutRes: Int = R.layout.widget_2x2
}
