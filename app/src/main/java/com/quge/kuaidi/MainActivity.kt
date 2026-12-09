package com.quge.kuaidi

import android.content.ClipboardManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import com.quge.kuaidi.storage.CodeStore
import com.quge.kuaidi.ui.HomeScreen
import com.quge.kuaidi.ui.QuGeTheme

class MainActivity : ComponentActivity() {

    /** 剪贴板里等待用户确认的取件信息 */
    private var clipboardPrompt by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 冷启动：刷新状态、补扫水位之后的短信、必要时请求重新绑定通知监听
        CodeStore.onAppStart(this)
        setContent {
            QuGeTheme {
                HomeScreen(
                    clipboardPrompt = clipboardPrompt,
                    onClipboardResult = { save ->
                        val text = clipboardPrompt
                        clipboardPrompt = null
                        if (save && text != null) {
                            CodeStore.addClipboard(this, text) { CodeStore.refreshStatus(this) }
                        }
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        CodeStore.refreshStatus(this)
    }

    /**
     * Android 10+ 只在应用窗口拿到焦点后才允许读剪贴板。
     * onResume 时窗口还没有焦点，那时去读只会得到空内容，所以改在拿到焦点时读取。
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            checkClipboard()
        }
    }

    private fun checkClipboard() {
        val text = try {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(applicationContext)?.toString()
        } catch (exception: Exception) {
            Log.w(TAG, "Clipboard read failed", exception)
            null
        }
        Log.i(TAG, "Clipboard check: ${if (text.isNullOrBlank()) "empty or unreadable" else "${text.length} chars"}")
        CodeStore.clipboardCandidate(this, text) { candidate ->
            if (candidate != null) clipboardPrompt = candidate
        }
    }

    private companion object {
        const val TAG = "QuGeMain"
    }
}
