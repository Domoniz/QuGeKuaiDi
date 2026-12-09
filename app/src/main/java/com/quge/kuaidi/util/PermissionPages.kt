package com.quge.kuaidi.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * 各品牌系统设置页的跳转。
 *
 * 自启动与省电策略没有统一的系统接口，只能跳到各品牌自己的设置页。
 * 小米的两个页面来自小米官方说明；其余品牌的页面是公开资料里常见的写法，未逐一验证。
 * 所有跳转都带降级：品牌页面打不开时，退到系统的电池优化申请弹窗，再退到应用详情页。
 */
object PermissionPages {

    private const val TAG = "QuGePerm"

    // ---------- 自启动 ----------

    fun openAutoStart(context: Context) {
        if (startComponents(context, autoStartPages())) return
        openAppDetails(context)
    }

    private fun autoStartPages(): List<Pair<String, String>> {
        val brand = brands()
        return when {
            brand.isOneOf("xiaomi", "redmi", "poco") -> listOf(
                "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            )
            brand.isOneOf("huawei") -> listOf(
                "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                "com.huawei.systemmanager" to "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
                "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            )
            brand.isOneOf("honor", "hihonor") -> listOf(
                "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            )
            brand.isOneOf("oppo", "realme") -> listOf(
                "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
                "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            )
            brand.isOneOf("oneplus") -> listOf(
                "com.oneplus.securitychain" to "com.oneplus.securitychain.chainlaunch.view.ChainLaunchListActivity",
                "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity",
            )
            brand.isOneOf("vivo", "iqoo") -> listOf(
                "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager",
                "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            )
            brand.isOneOf("meizu") -> listOf(
                "com.meizu.safe" to "com.meizu.safe.permission.SmartBGActivity",
            )
            else -> emptyList()
        }
    }

    // ---------- 省电策略（无限制） ----------

    fun openBatteryUnrestricted(context: Context) {
        val brand = brands()
        // 小米：直接打开本应用的省电策略页（智能限制 / 后台限制 / 无限制）
        if (brand.isOneOf("xiaomi", "redmi", "poco")) {
            val extras = Bundle().apply {
                putString("package_name", context.packageName)
                putString("package_label", appLabel(context))
            }
            if (startComponents(
                    context,
                    listOf("com.miui.powerkeeper" to "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
                    extras,
                )
            ) {
                return
            }
        }
        if (startComponents(context, batteryPages(brand))) return

        // 系统通用入口：弹出「允许应用始终在后台运行」的申请
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            )
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            Log.i(TAG, "Requested ignore battery optimizations")
            return
        } catch (exception: Exception) {
            Log.w(TAG, "Ignore battery optimizations dialog unavailable", exception)
        }
        openAppDetails(context)
    }

    private fun batteryPages(brand: List<String>): List<Pair<String, String>> = when {
        brand.isOneOf("huawei", "honor", "hihonor") -> listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.power.ui.HiddensAppPowerSaveActivity",
        )
        brand.isOneOf("samsung") -> listOf(
            "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity",
        )
        else -> emptyList()
    }

    // ---------- 应用详情 ----------

    fun openAppDetails(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}"),
            )
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (exception: Exception) {
            Log.w(TAG, "App details settings unavailable", exception)
        }
    }

    // ---------- 内部 ----------

    private fun brands() = listOf(Build.MANUFACTURER, Build.BRAND).map { it.lowercase() }

    private fun List<String>.isOneOf(vararg names: String): Boolean = any { it in names }

    private fun appLabel(context: Context): String =
        context.applicationInfo.loadLabel(context.packageManager).toString()

    /** 按顺序尝试打开各候选页面，第一个成功的即返回 true。 */
    private fun startComponents(
        context: Context,
        pages: List<Pair<String, String>>,
        extras: Bundle? = null,
    ): Boolean {
        for ((packageName, className) in pages) {
            try {
                val intent = Intent().setComponent(ComponentName(packageName, className)).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    extras?.let { putExtras(it) }
                }
                context.startActivity(intent)
                Log.i(TAG, "Opened $packageName/$className")
                return true
            } catch (exception: ActivityNotFoundException) {
                Log.i(TAG, "Page not found: $packageName/$className")
            } catch (exception: SecurityException) {
                Log.i(TAG, "Page not exported: $packageName/$className")
            }
        }
        return false
    }
}
