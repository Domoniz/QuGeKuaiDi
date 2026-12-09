package com.quge.kuaidi.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quge.kuaidi.storage.CodeStore
import com.quge.kuaidi.util.PermissionPages

/**
 * 首次打开时的权限引导：短信、通知、自启动、电池不限制。
 * 后两项系统没有可查询的状态，所以这里不做检测，只负责把用户带到对应的设置页。
 */
@Composable
fun PermissionGuideScreen(
    showSkip: Boolean,
    onFinish: () -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val status by CodeStore.status

    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        // 授权后立即补扫一次历史短信
        if (granted.values.all { it }) {
            CodeStore.scanSms(context) { CodeStore.refreshStatus(context) }
        }
        CodeStore.refreshStatus(context)
    }

    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "设置权限",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            if (showSkip) {
                Text(
                    text = "暂不设置，进入→",
                    fontSize = 14.sp,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onSkip)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "开启以下权限后，「取个快递」才能自动读到来件短信和通知，并把取件信息保存到「存码」页。",
            fontSize = 14.sp,
            lineHeight = 22.sp,
            color = TextSecondary,
        )

        Spacer(Modifier.height(20.dp))
        GuideItem(
            title = "读取短信",
            description = "识别取件短信，并读取收件箱里最近30天的取件短信。只在本机处理，不会上传。",
            actionLabel = if (status.smsGranted) "已开启" else "去开启",
            actionEnabled = !status.smsGranted,
            onAction = {
                smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
            },
        )
        Spacer(Modifier.height(12.dp))
        GuideItem(
            title = "读取通知",
            description = "识别收到菜鸟、淘宝、拼多多等App的到件提醒。",
            actionLabel = if (status.notificationGranted) "已开启" else "去开启",
            actionEnabled = !status.notificationGranted,
            onAction = { openNotificationListenerSettings(context) },
        )
        Spacer(Modifier.height(12.dp))
        GuideItem(
            title = "自启动",
            description = "允许手机重启后自动恢复识别，否则重启后要打开一次本应用才能使用。",
            actionLabel = "去设置",
            actionEnabled = true,
            onAction = { PermissionPages.openAutoStart(context) },
        )
        Spacer(Modifier.height(12.dp))
        GuideItem(
            title = "省电设置",
            description = "避免系统在后台清理本应用，否则可能漏掉通知。",
            actionLabel = "去设置",
            actionEnabled = true,
            onAction = { PermissionPages.openBatteryUnrestricted(context) },
        )

        Spacer(Modifier.height(28.dp))
        Text(
            text = "数据仅在本机处理，不会上传或共享。以后可以随时在「设置」页重新进入本页。",
            fontSize = 12.sp,
            lineHeight = 19.sp,
            color = TextSecondary,
        )

        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onFinish,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Primary,
                    contentColor = Color.White,
                ),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
            ) {
                Text(text = "完成", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 引导页里的一项：左侧标题，右侧操作按钮，下方说明。 */
@Composable
private fun GuideItem(
    title: String,
    description: String,
    actionLabel: String,
    actionEnabled: Boolean,
    onAction: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(150),
        label = "guideActionScale",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (actionEnabled) PrimaryContainer else Outline,
                    modifier = Modifier
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(
                            enabled = actionEnabled,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = onAction,
                        ),
                ) {
                    Text(
                        text = actionLabel,
                        fontSize = 13.sp,
                        color = if (actionEnabled) OnPrimaryContainer else TextSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = description,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = TextSecondary,
            )
        }
    }
}

/** 通知使用权没有运行时授权弹窗，只能跳到系统的通知访问设置页。 */
internal fun openNotificationListenerSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (exception: Exception) {
        // 极少数定制系统没有该设置页，退到应用详情页
        PermissionPages.openAppDetails(context)
    }
}
