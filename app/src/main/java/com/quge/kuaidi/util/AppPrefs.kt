package com.quge.kuaidi.util

import android.content.Context

/** 与存码数据无关的少量应用级偏好。 */
object AppPrefs {

    private const val FILE_NAME = "app_prefs"
    private const val PERMISSION_GUIDE_DONE = "permission_guide_done"

    /** 首次打开时的权限引导是否已经走完（点过「完成」或「跳过」）。 */
    fun isPermissionGuideDone(context: Context): Boolean =
        prefs(context).getBoolean(PERMISSION_GUIDE_DONE, false)

    fun markPermissionGuideDone(context: Context) {
        prefs(context).edit().putBoolean(PERMISSION_GUIDE_DONE, true).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
}
