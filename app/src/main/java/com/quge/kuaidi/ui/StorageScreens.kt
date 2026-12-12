package com.quge.kuaidi.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quge.kuaidi.channel.NotificationSources
import com.quge.kuaidi.core.CodeRecord
import com.quge.kuaidi.core.CodeSource
import com.quge.kuaidi.core.CodeState
import com.quge.kuaidi.core.IngestResult
import com.quge.kuaidi.core.PickupClassifier
import com.quge.kuaidi.storage.CodeStore
import com.quge.kuaidi.storage.StorageStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

// ---------- 路由 ----------

sealed interface StorageRoute {
    data class Detail(val recordId: Long) : StorageRoute
    data object Completed : StorageRoute
    data object Status : StorageRoute
    data object Guide : StorageRoute
}

/** 破坏性操作用色，仅用于删除 */
private val Danger = Color(0xFFE5695E)

/** 左滑动作。其余动作沿用蓝。 */
enum class SwipeActionKind(val label: String, val color: Color) {
    DONE("已取件", Primary),
    RESTORE("待取", Primary),
    DELETE("删除", Danger),
}

data class UndoState(val token: Int, val message: String, val onUndo: () -> Unit)

// ---------- 存码 Tab：待取列表 ----------

@Composable
fun StorageTabContent(
    notice: String?,
    onOpenDetail: (Long) -> Unit,
    onOpenCompleted: () -> Unit,
    onManualAdd: () -> Unit,
    onAction: (SwipeActionKind, CodeRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val status by CodeStore.status
    val records by CodeStore.records
    val active = records.filter { it.state == CodeState.ACTIVE }

    Column(modifier.padding(horizontal = 20.dp)) {
        if (!status.smsGranted || !status.notificationGranted) {
            PermissionHintCard(status)
            Spacer(Modifier.height(12.dp))
        }

        SectionHeader(
            text = "待取",
            modifier = Modifier.padding(top = 6.dp),
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 手动录入入口与「已取件」入口样式一致：浅蓝底的胶囊按钮
                    HeaderPillButton(label = "手动添加", onClick = onManualAdd)
                    Spacer(Modifier.width(12.dp))
                    HeaderPillButton(label = "已取件", onClick = onOpenCompleted)
                }
            },
        )

        notice?.let {
            Spacer(Modifier.height(6.dp))
            Text(text = it, fontSize = 12.sp, color = Primary)
        }

        Spacer(Modifier.height(12.dp))

        if (active.isEmpty()) {
            StorageEmptyState()
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 所有消息直接列出，不按来源折叠
                active.forEach { record ->
                    SwipeRecordItem(
                        record = record,
                        actions = listOf(SwipeActionKind.DONE, SwipeActionKind.DELETE),
                        onAction = onAction,
                        onClick = { onOpenDetail(record.id) },
                    )
                }
            }
        }
    }
}

// ---------- 已取件列表 ----------

@Composable
fun StorageCompletedScreen(
    onBack: () -> Unit,
    onAction: (SwipeActionKind, CodeRecord) -> Unit,
) {
    val context = LocalContext.current
    val records by CodeStore.records
    val done = records.filter { it.state == CodeState.DONE }

    SubScreenHeader(title = "已取件", onBack = onBack)
    Column(Modifier.padding(horizontal = 20.dp)) {
        if (done.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "还没有已取件的记录", fontSize = 13.sp, color = TextSecondary)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                done.forEach { record ->
                    SwipeRecordItem(
                        record = record,
                        actions = listOf(SwipeActionKind.RESTORE, SwipeActionKind.DELETE),
                        onAction = onAction,
                        onClick = { },
                    )
                }
            }
        }
    }
}

// ---------- 详情 ----------

@Composable
fun StorageDetailScreen(
    recordId: Long,
    onBack: () -> Unit,
    onAction: (SwipeActionKind, CodeRecord) -> Unit,
) {
    val context = LocalContext.current
    val records by CodeStore.records
    val record = records.firstOrNull { it.id == recordId }
    var copiedLabel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(copiedLabel) {
        if (copiedLabel != null) {
            delay(1500)
            copiedLabel = null
        }
    }

    SubScreenHeader(title = "详情", onBack = onBack)

    if (record == null) {
        Text(
            text = "这条记录已不存在",
            fontSize = 13.sp,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 48.dp),
        )
        return
    }

    val hint = PickupClassifier.extractHintCode(record.rawText)
    val clipboard = remember(context) {
        context.applicationContext.getSystemService(ClipboardManager::class.java)
    }
    val copy: (String, String) -> Unit = { text, label ->
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        copiedLabel = label
    }

    Column(Modifier.padding(horizontal = 20.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
        ) {
            Column(Modifier.padding(16.dp)) {
                record.rawTitle?.let {
                    Text(text = it, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Primary)
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceBadge(record.source)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${record.sender} · ${formatTime(record.receivedAt)}",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = record.rawText,
                    fontSize = 15.sp,
                    lineHeight = 25.sp,
                    color = TextPrimary,
                )
                if (record.truncated) {
                    Spacer(Modifier.height(10.dp))
                    Text(text = "内容过长，已截断", fontSize = 12.sp, color = TextSecondary)
                }
                if (hint != null) {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(text = "参考取件码", fontSize = 12.sp, color = TextSecondary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = hint,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        if (hint != null) {
            OutlinedActionButton(text = "复制取件码（参考）") { copy(hint, "取件码") }
            Spacer(Modifier.height(10.dp))
        }
        OutlinedActionButton(text = "复制全文") { copy(record.rawText, "全文") }
        copiedLabel?.let {
            Spacer(Modifier.height(8.dp))
            Text(text = "已复制$it", fontSize = 12.sp, color = Primary, modifier = Modifier.padding(start = 4.dp))
        }

        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    if (record.state == CodeState.DONE) {
                        onAction(SwipeActionKind.RESTORE, record)
                    } else {
                        onAction(SwipeActionKind.DONE, record)
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Primary,
                    contentColor = Color.White,
                ),
            ) {
                Text(
                    text = if (record.state == CodeState.DONE) "恢复为待取" else "标记已取件",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            OutlinedButton(
                onClick = { onAction(SwipeActionKind.DELETE, record) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Danger),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
            ) {
                Text(text = "删除", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

// ---------- 状态页 ----------

@Composable
fun StorageStatusScreen(
    onBack: () -> Unit,
    onOpenGuide: () -> Unit,
    onCleared: () -> Unit,
) {
    val context = LocalContext.current
    val status by CodeStore.status
    val records by CodeStore.records
    var askKeepTombstones by remember { mutableStateOf(false) }

    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.all { it }) {
            CodeStore.scanSms(context) { CodeStore.refreshStatus(context) }
        }
        CodeStore.refreshStatus(context)
    }

    SubScreenHeader(title = "设置", onBack = onBack)

    Column(Modifier.padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(6.dp))
        StatusCard {
            StatusRow(
                title = "权限引导",
                value = "重新设置短信、通知、自启动和电池策略",
                actionLabel = "重新引导",
                onAction = onOpenGuide,
            )
        }

        Spacer(Modifier.height(24.dp))
        SectionHeader(text = "识别状态")
        Spacer(Modifier.height(12.dp))
        StatusCard {
            StatusRow(
                title = "短信",
                value = if (status.smsGranted) {
                    "已开启 · ${describeTime(status.lastRecognized[CodeSource.SMS])}识别\n" +
                        "${describeTime(status.lastSmsScanAt)}扫描历史短信"
                } else {
                    "未开启。开启后可扫描历史短信"
                },
                actionLabel = if (status.smsGranted) "立即补扫" else "去开启",
                onAction = {
                    if (status.smsGranted) {
                        CodeStore.scanSms(context) { CodeStore.refreshStatus(context) }
                    } else {
                        smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
                    }
                },
            )
            StatusDivider()
            StatusRow(
                title = "通知",
                value = if (status.notificationGranted) {
                    val alive = if (status.listenerConnected) "状态正常" else "权限未授予"
                    "$alive · ${describeTime(status.lastRecognized[CodeSource.NOTIFICATION])}识别\n" +
                        "关闭期间划掉的通知无法读取"
                } else {
                    "未开启。开启后可识别通知中的快递信息"
                },
                actionLabel = if (status.notificationGranted) {
                    if (status.listenerConnected) null else "重新连接"
                } else {
                    "去开启"
                },
                onAction = {
                    if (status.notificationGranted) {
                        CodeStore.requestListenerRebind(context)
                    } else {
                        openNotificationListenerSettings(context)
                    }
                },
            )
            StatusDivider()
            StatusRow(
                title = "剪贴板",
                value = "回到应用时识别剪贴板有相关内容时会询问是否保存\n" +
                    "${describeTime(status.lastRecognized[CodeSource.CLIPBOARD])}保存",
            )
        }

        Spacer(Modifier.height(24.dp))
        SectionHeader(text = "数据")
        Spacer(Modifier.height(12.dp))
        StatusCard {
            val activeCount = records.count { it.state == CodeState.ACTIVE }
            val doneCount = records.count { it.state == CodeState.DONE }
            Text(
                text = "待取 $activeCount 个 · 已取件 $doneCount 个",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "删除的记录只保留一个用于屏蔽重复内容的标记（最多 500 条或 90 天），" +
                    "不保存正文，删除后无法找回。",
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = TextSecondary,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = { askKeepTombstones = true },
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, Danger),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger),
            ) {
                Text(text = "清空全部", fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            text = "短信权限仅用于识别取件短信。本应用不联网，不上传任何内容。" +
                "该权限属于系统受限权限，本应用仅限个人安装使用。",
            fontSize = 12.sp,
            lineHeight = 19.sp,
            color = TextSecondary,
        )
    }

    if (askKeepTombstones) {
        AlertDialog(
            onDismissRequest = { askKeepTombstones = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = CardSurface,
            title = { Text(text = "清空全部", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = TextPrimary) },
            text = {
                Text(
                    text = "是否保留删除标记？保留后，这批内容再次被识别到时不会重新出现在列表里（默认保留）。",
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = TextSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askKeepTombstones = false
                    CodeStore.clearAll(context, keepTombstones = true) { onCleared() }
                }) {
                    Text(text = "保留", fontSize = 14.sp, color = Primary)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    askKeepTombstones = false
                    CodeStore.clearAll(context, keepTombstones = false) { onCleared() }
                }) {
                    Text(text = "不保留", fontSize = 14.sp, color = TextSecondary)
                }
            },
        )
    }
}

// ---------- 通用组件 ----------

@Composable
private fun SubScreenHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            ChevronIcon(modifier = Modifier.rotate(180f))
        }
        Spacer(Modifier.width(6.dp))
        Text(text = title, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
    }
    Spacer(Modifier.height(12.dp))
}

/** 左滑出现动作的列表项；点按进入详情。 */
@Composable
fun SwipeRecordItem(
    record: CodeRecord,
    actions: List<SwipeActionKind>,
    onAction: (SwipeActionKind, CodeRecord) -> Unit,
    onClick: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val actionWidth = (72 * actions.size).dp
    val openWidth = with(LocalDensity.current) { actionWidth.toPx() }
    val offsetX = remember(record.id) { Animatable(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier.matchParentSize(),
            horizontalArrangement = Arrangement.End,
        ) {
            actions.forEach { action ->
                Box(
                    modifier = Modifier
                        .width(72.dp)
                        .fillMaxHeight()
                        .background(action.color)
                        .clickable {
                            scope.launch { offsetX.animateTo(0f, tween(150)) }
                            onAction(action, record)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = action.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                    )
                }
            }
        }

        val interactionSource = remember(record.id) { MutableInteractionSource() }
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (pressed) 0.985f else 1f,
            animationSpec = tween(150),
            label = "recordScale",
        )
        Surface(
            modifier = Modifier
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .pointerInput(record.id) {
                    // 卡片操作优先：向左滑，或卡片已经滑开时的任意方向滑动，都由卡片接管；
                    // 卡片合拢时向右滑不拦截，交给外层分页切换回「取件」页
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val slopChange = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                            if (overSlop < 0f || offsetX.value < 0f) change.consume()
                        } ?: return@awaitEachGesture
                        horizontalDrag(slopChange.id) { change ->
                            val delta = change.positionChange().x
                            change.consume()
                            scope.launch { offsetX.snapTo((offsetX.value + delta).coerceIn(-openWidth, 0f)) }
                        }
                        val open = offsetX.value < -openWidth / 2
                        scope.launch { offsetX.animateTo(if (open) -openWidth else 0f, tween(200)) }
                    }
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                ),
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
        ) {
            RecordCardContent(record)
        }
    }
}

@Composable
private fun RecordCardContent(record: CodeRecord) {
    // 摘要只按原文计算一次，卡片重建时直接复用
    val summary = remember(record.rawText) { PickupClassifier.buildSummary(record.rawText) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                // 摘要有多少行就显示多少行，不截断
                text = summary,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Text(text = formatTime(record.receivedAt), fontSize = 12.sp, color = TextSecondary)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SourceBadge(record.source)
            Spacer(Modifier.width(8.dp))
            Text(
                text = senderLabel(record),
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (record.truncated) {
                Spacer(Modifier.width(8.dp))
                Text(text = "已截断", fontSize = 11.sp, color = TextSecondary)
            }
        }
    }
}

@Composable
private fun SourceBadge(source: CodeSource) {
    Surface(
        shape = CircleShape,
        color = PrimaryContainer,
    ) {
        Text(
            text = source.label,
            fontSize = 11.sp,
            color = OnPrimaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun StatusCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun StatusDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .height(1.dp)
            .background(Outline),
    )
}

@Composable
private fun StatusRow(
    title: String,
    value: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(text = value, fontSize = 12.sp, lineHeight = 19.sp, color = TextSecondary)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(12.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = PrimaryContainer,
                modifier = Modifier.clickable(onClick = onAction),
            ) {
                Text(
                    text = actionLabel,
                    fontSize = 13.sp,
                    color = OnPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun OutlinedActionButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, Outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Primary),
    ) {
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** 列表上方的权限引导卡片：只在有通道未开启时出现。 */
@Composable
private fun PermissionHintCard(status: StorageStatus) {
    val context = LocalContext.current
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { CodeStore.refreshStatus(context) }

    val missing = buildList {
        if (!status.smsGranted) add("短信")
        if (!status.notificationGranted) add("通知")
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardSurface,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(text = "开启自动识别取件码", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "开启${missing.joinToString("和")}权限后，到件信息会自动出现在这里。",
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = TextSecondary,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!status.smsGranted) {
                    Button(
                        onClick = { smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)) },
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Primary,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Text(text = "开启短信权限", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (!status.notificationGranted) {
                    OutlinedButton(
                        onClick = { openNotificationListenerSettings(context) },
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, Outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Primary),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Text(text = "开启通知使用权", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

/** 「待取」标题行右侧的胶囊按钮：浅蓝底、深蓝字。 */
@Composable
private fun HeaderPillButton(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = PrimaryContainer,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = OnPrimaryContainer,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** 没有任何待取记录时的空态，只显示一行提示。 */
@Composable
private fun StorageEmptyState() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 64.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "还没有待取的快递", fontSize = 13.sp, color = TextSecondary)
    }
}

/** 删除 / 已取件后的撤销条，5 秒内可撤销。 */
@Composable
fun UndoPill(message: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = TextPrimary,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 20.dp, top = 4.dp, end = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = message, fontSize = 13.sp, color = Color.White)
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onUndo) {
                Text(text = "撤销", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Primary)
            }
        }
    }
}

/** 手动录入：粘贴或输入原文，保存后原样入库。 */
@Composable
fun ManualAddDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = CardSurface,
        title = { Text(text = "添加取件码", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = TextPrimary) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp),
                placeholder = { Text(text = "粘贴或输入短信、通知的原文", fontSize = 14.sp, color = TextSecondary) },
                textStyle = LocalTextStyle.current.copy(fontSize = 14.sp, color = TextPrimary),
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Primary,
                    unfocusedBorderColor = Outline,
                    cursorColor = Primary,
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = text.isNotBlank()) {
                Text(
                    text = "保存",
                    fontSize = 14.sp,
                    color = if (text.isNotBlank()) Primary else TextSecondary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", fontSize = 14.sp, color = TextSecondary)
            }
        },
    )
}

/** 剪贴板里发现取件相关内容时的确认弹窗。 */
@Composable
fun ClipboardConfirmDialog(text: String, onSave: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = CardSurface,
        title = { Text(text = "要保存为取件信息吗？", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = TextPrimary) },
        text = {
            Text(
                text = text,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = TextSecondary,
            )
        },
        confirmButton = {
            TextButton(onClick = onSave) {
                Text(text = "保存", fontSize = 14.sp, color = Primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "不保存", fontSize = 14.sp, color = TextSecondary)
            }
        },
    )
}

// ---------- 工具 ----------

/** 列表里显示的来源名称：优先用消息自带的标题（如「抖音」「菜鸟驿站」），其次才是应用名或号码。 */
private fun senderLabel(record: CodeRecord): String = record.rawTitle?.takeIf { it.isNotBlank() } ?: record.sender

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun formatTime(timestamp: Long): String {
    val zone = ZoneId.systemDefault()
    val time = Instant.ofEpochMilli(timestamp).atZone(zone)
    val date = time.toLocalDate()
    val today = Instant.now().atZone(zone).toLocalDate()
    val clock = time.format(clockFormat)
    return when (date) {
        today -> clock
        today.minusDays(1) -> "昨天 $clock"
        else -> time.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    }
}

private fun describeTime(timestamp: Long?): String =
    if (timestamp == null || timestamp == 0L) "尚未" else "${formatTime(timestamp)} "

/** 设置图标：三条滑杆，沿用线性描边风格 */
@Composable
internal fun SettingsIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val stroke = 1.5.dp.toPx()
        val w = size.width
        val h = size.height
        val rows = listOf(0.22f to 0.64f, 0.5f to 0.36f, 0.78f to 0.6f)
        for ((y, knobX) in rows) {
            drawLine(TextSecondary, Offset(0f, h * y), Offset(w, h * y), stroke, StrokeCap.Round)
            drawCircle(CardSurface, radius = stroke * 2f, center = Offset(w * knobX, h * y))
            drawCircle(TextSecondary, radius = stroke * 2f, center = Offset(w * knobX, h * y), style = Stroke(stroke))
        }
    }
}