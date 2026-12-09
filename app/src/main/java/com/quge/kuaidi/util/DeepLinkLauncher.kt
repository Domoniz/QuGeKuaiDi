package com.quge.kuaidi.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.quge.kuaidi.model.AlternateApp
import com.quge.kuaidi.model.LaunchTarget

/**
 * 跳转降级链路：
 * 显式 Activity → 逐个深链 URI → 同类 App 的其他版本（如抖音极速版）→ （可选）拉起目标 App → 官方 App 渲染网页 → 系统浏览器。
 */
object DeepLinkLauncher {

    private const val TAG = "QuGeDeepLink"

    fun open(context: Context, target: LaunchTarget) {
        val explicitActivity = target.explicitActivity
        if (explicitActivity != null && tryStartActivity(context, target.packageName, explicitActivity)) {
            return
        }

        // 主 App 排在第一位、始终优先；其后才是同类 App 的其他版本。
        val mainApp = AlternateApp(
            packageName = target.packageName,
            appUris = target.appUris,
            openAppWhenDeepLinkUnavailable = target.openAppWhenDeepLinkUnavailable,
        )
        val apps = listOf(mainApp) + target.alternates
        for (app in apps) {
            for (uri in app.appUris) {
                if (tryOpenUri(context, uri, app.packageName)) {
                    return
                }
            }

            if (app.openAppWhenDeepLinkUnavailable && tryOpenInstalledApp(context, app.packageName)) {
                // 静默降级：直接拉起该 App，不弹任何提示
                return
            }
        }

        val webUri = target.webUri
        if (webUri != null) {
            // 部分官方 App 能直接渲染自家 HTTPS 页面，先于浏览器尝试。
            if (tryOpenUri(context, webUri, target.packageName)) {
                return
            }
            if (tryOpenUri(context, webUri, null)) {
                return
            }
        }

        // 所有链路都失败时静默返回，不打扰用户
        Log.w(TAG, "No route available for ${target.label} (${target.packageName})")
    }

    private fun tryStartActivity(context: Context, packageName: String, className: String): Boolean {
        return try {
            val intent = Intent().setComponent(ComponentName(packageName, className)).apply {
                addLaunchFlags(context)
            }
            context.startActivity(intent)
            Log.i(TAG, "Opened component $packageName/$className")
            true
        } catch (exception: ActivityNotFoundException) {
            Log.w(TAG, "Component not found: $packageName/$className", exception)
            false
        } catch (exception: SecurityException) {
            Log.w(TAG, "Component not exported: $packageName/$className", exception)
            false
        }
    }

    private fun tryOpenInstalledApp(context: Context, packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent == null) {
            Log.i(TAG, "No launch activity found for package $packageName")
            return false
        }
        launchIntent.apply { addLaunchFlags(context) }
        return try {
            context.startActivity(launchIntent)
            Log.i(TAG, "Opened installed app $packageName")
            true
        } catch (exception: ActivityNotFoundException) {
            Log.w(TAG, "Could not open installed app $packageName", exception)
            false
        } catch (exception: SecurityException) {
            Log.w(TAG, "Could not open installed app $packageName", exception)
            false
        }
    }

    private fun tryOpenUri(context: Context, uri: String, packageName: String?): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                if (packageName != null) {
                    setPackage(packageName)
                }
                addLaunchFlags(context)
            }
            val resolved = intent.resolveActivity(context.packageManager)
            if (resolved == null) {
                Log.i(TAG, "No activity resolved for $uri with package $packageName")
                return false
            }
            context.startActivity(intent)
            Log.i(TAG, "Opened $uri via ${resolved.flattenToShortString()}")
            true
        } catch (exception: ActivityNotFoundException) {
            Log.w(TAG, "Could not open $uri", exception)
            false
        } catch (exception: SecurityException) {
            Log.w(TAG, "Could not open $uri", exception)
            false
        }
    }

    private fun Intent.addLaunchFlags(context: Context) {
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
